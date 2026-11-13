package nams_test

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"net/http/httptest"
	"reflect"
	"sync"
	"testing"
	"time"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

type reply struct {
	status  int
	body    string
	headers map[string]string
	// drop closes the connection without a response.
	drop bool
	// delay holds the response back, until the client gives up at the latest.
	delay time.Duration
}

// replyServer answers successive requests with its replies in order, repeating
// the last one, and records each request's method.
type replyServer struct {
	mu      sync.Mutex
	replies []reply
	methods []string
}

func (s *replyServer) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	s.mu.Lock()
	rep := s.replies[min(len(s.methods), len(s.replies)-1)]
	s.methods = append(s.methods, r.Method)
	s.mu.Unlock()
	if rep.delay > 0 {
		select {
		case <-time.After(rep.delay):
		case <-r.Context().Done():
			return
		}
	}
	if rep.drop {
		conn, _, err := w.(http.Hijacker).Hijack()
		if err == nil {
			_ = conn.Close()
		}
		return
	}
	// net/http resends a GET on a reused connection the server closed, which
	// would add requests the SDK never sent.
	w.Header().Set("Connection", "close")
	for k, v := range rep.headers {
		w.Header().Set(k, v)
	}
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(rep.status)
	_, _ = w.Write([]byte(rep.body))
}

func (s *replyServer) count() int {
	s.mu.Lock()
	defer s.mu.Unlock()
	return len(s.methods)
}

func newReplyClient(t *testing.T, opts []nams.Option, replies ...reply) (*nams.Client, *replyServer) {
	t.Helper()
	stub := &replyServer{replies: replies}
	srv := httptest.NewServer(stub)
	t.Cleanup(srv.Close)
	c, err := nams.New(append([]nams.Option{
		nams.WithEndpoint(srv.URL + "/v1"),
		nams.WithAPIKey("nams_test_key"),
	}, opts...)...)
	if err != nil {
		t.Fatalf("nams.New: %v", err)
	}
	return c, stub
}

func TestForbiddenIsAnAuthenticationErrorOfItsOwnKind(t *testing.T) {
	c, _ := newReplyClient(t, nil, reply{status: 403, body: `{"error":"not a member of workspace"}`})

	_, err := c.ShortTerm.ListConversations(context.Background(), 0)

	var ae *nams.AuthenticationError
	if !errors.As(err, &ae) {
		t.Fatalf("want *AuthenticationError, got %T: %v", err, err)
	}
	if ae.StatusCode != 403 {
		t.Errorf("StatusCode = %d, want 403", ae.StatusCode)
	}
	if !errors.Is(err, nams.ErrForbidden) {
		t.Errorf("errors.Is(err, ErrForbidden) = false for %v", err)
	}
	if want := "list_conversations failed: HTTP 403: not a member of workspace"; err.Error() != want {
		t.Errorf("message = %q, want %q", err.Error(), want)
	}
}

func TestA401NamesTheMethodStatusCodeAndText(t *testing.T) {
	c, _ := newReplyClient(t, nil, reply{status: 401, body: `{"error":"unauthorized","message":"invalid API key"}`})

	_, err := c.ShortTerm.ListConversations(context.Background(), 0)

	if want := "list_conversations failed: HTTP 401: unauthorized: invalid API key"; err == nil || err.Error() != want {
		t.Errorf("message = %v, want %q", err, want)
	}
}

func TestABodyThatSaysNothingNamesOnlyTheMethodAndStatus(t *testing.T) {
	c, _ := newReplyClient(t, nil, reply{status: 500, body: `upstream broke`})

	_, err := c.ShortTerm.ListConversations(context.Background(), 0)

	if want := "list_conversations failed: HTTP 500"; err == nil || err.Error() != want {
		t.Errorf("message = %v, want %q", err, want)
	}
}

func TestConnectForbiddenIsErrForbidden(t *testing.T) {
	c, _ := newReplyClient(t, nil, reply{status: 403, body: `{"error":"not a member of workspace"}`})

	err := c.Connect(context.Background())

	var ae *nams.AuthenticationError
	if !errors.As(err, &ae) || ae.StatusCode != 403 {
		t.Fatalf("want *AuthenticationError with StatusCode 403, got %T: %v", err, err)
	}
	if !errors.Is(err, nams.ErrForbidden) {
		t.Errorf("errors.Is(err, ErrForbidden) = false for %v", err)
	}
}

func TestEachStatusMatchesItsKind(t *testing.T) {
	cases := []struct {
		status int
		body   string
		kind   error
		code   string
		detail string
	}{
		{400, `{"error":"unknown field: threshold"}`, nams.ErrBadRequest, "unknown field: threshold", "unknown field: threshold"},
		{409, `{"error":"database_unavailable","message":"workspace database is unavailable","workspaceID":"ws"}`, nams.ErrConflict, "database_unavailable", "database_unavailable: workspace database is unavailable"},
		{409, `{"code":"database_busy","error":"the workspace database is busy"}`, nams.ErrConflict, "database_busy", "database_busy: the workspace database is busy"},
		{422, `{"error":"cross_user_merge","message":"entities belong to different users"}`, nams.ErrUnprocessableEntity, "cross_user_merge", "cross_user_merge: entities belong to different users"},
		{424, `{"error":"external_database_error","message":"the workspace database refused the query","workspaceID":"ws"}`, nams.ErrExternalDatabase, "external_database_error", "external_database_error: the workspace database refused the query"},
		{429, `{"error":"rate_limited","message":"too many requests"}`, nams.ErrRateLimited, "rate_limited", "rate_limited: too many requests"},
		{503, `{"error":"user_partition_not_ready","message":"the user's memory is being prepared","workspaceId":"ws"}`, nams.ErrServiceUnavailable, "user_partition_not_ready", "user_partition_not_ready: the user's memory is being prepared"},
	}
	for _, tc := range cases {
		t.Run(tc.code, func(t *testing.T) {
			c, _ := newReplyClient(t, nil, reply{status: tc.status, body: tc.body})

			_, err := c.ShortTerm.ListConversations(context.Background(), 0)

			var te *nams.TransportError
			if !errors.As(err, &te) || te.StatusCode != tc.status {
				t.Fatalf("want *TransportError with StatusCode %d, got %T: %v", tc.status, err, err)
			}
			if !errors.Is(err, tc.kind) {
				t.Errorf("errors.Is(err, %v) = false for %v", tc.kind, err)
			}
			if te.Code != tc.code {
				t.Errorf("Code = %q, want %q", te.Code, tc.code)
			}
			if want := fmt.Sprintf("list_conversations failed: HTTP %d: %s", tc.status, tc.detail); err.Error() != want {
				t.Errorf("message = %q, want %q", err.Error(), want)
			}
		})
	}
}

func TestInvalidLimitCarriesTheServicesMax(t *testing.T) {
	c, _ := newReplyClient(t, nil, reply{status: 400, body: `{"error":"invalid_limit","message":"limit must be between 1 and 200","max":200}`})

	_, err := c.ShortTerm.ListConversations(context.Background(), 0)

	var te *nams.TransportError
	if !errors.As(err, &te) {
		t.Fatalf("want *TransportError, got %T: %v", err, err)
	}
	if !errors.Is(err, nams.ErrInvalidLimit) || !errors.Is(err, nams.ErrBadRequest) {
		t.Errorf("want ErrInvalidLimit and ErrBadRequest to match %v", err)
	}
	if te.Max != 200 {
		t.Errorf("Max = %d, want 200", te.Max)
	}
}

func TestRetryAfterIsReadInSeconds(t *testing.T) {
	c, _ := newReplyClient(t, nil, reply{
		status:  429,
		body:    `{"error":"rate_limited","message":"too many feedback requests"}`,
		headers: map[string]string{"Retry-After": "3600"},
	})

	_, err := c.ShortTerm.ListConversations(context.Background(), 0)

	var te *nams.TransportError
	if !errors.As(err, &te) {
		t.Fatalf("want *TransportError, got %T: %v", err, err)
	}
	if te.RetryAfter == nil || *te.RetryAfter != time.Hour {
		t.Errorf("RetryAfter = %v, want 1h", te.RetryAfter)
	}
}

func TestFailuresCarryTheParsedBody(t *testing.T) {
	want := map[string]any{"error": "not a member of workspace"}

	c, _ := newReplyClient(t, nil, reply{status: 403, body: `{"error":"not a member of workspace"}`})
	_, err := c.ShortTerm.ListConversations(context.Background(), 0)
	var ae *nams.AuthenticationError
	if !errors.As(err, &ae) || !reflect.DeepEqual(ae.Body, want) {
		t.Errorf("403: want *AuthenticationError with Body %v, got %T: %v", want, err, err)
	}

	c, _ = newReplyClient(t, nil, reply{status: 409, body: `{"error":"not a member of workspace"}`})
	_, err = c.ShortTerm.ListConversations(context.Background(), 0)
	var te *nams.TransportError
	if !errors.As(err, &te) || !reflect.DeepEqual(te.Body, want) {
		t.Errorf("409: want *TransportError with Body %v, got %T: %v", want, err, err)
	}
}

const (
	retryConversation = "11111111-1111-1111-1111-111111111111"
	retryMessage      = `{"id":"22222222-2222-2222-2222-222222222222","conversationId":"11111111-1111-1111-1111-111111111111","role":"user","content":"Find hotels in Zermatt","createdAt":"2026-11-12T00:00:00Z"}`
)

func refusal(status int, code, retryAfter string) reply {
	r := reply{status: status, body: `{"error":"` + code + `","message":"refused: ` + code + `"}`}
	if retryAfter != "" {
		r.headers = map[string]string{"Retry-After": retryAfter}
	}
	return r
}

func addMessage(c *nams.Client) error {
	_, err := c.ShortTerm.AddMessage(context.Background(), retryConversation, nams.RoleUser, "Find hotels in Zermatt")
	return err
}

func TestSendsAPostAgainAfterARefusalMadeBeforeActing(t *testing.T) {
	c, stub := newReplyClient(t, nil, refusal(503, "writes_paused", "0"), reply{status: 201, body: retryMessage})

	msg, err := c.ShortTerm.AddMessage(context.Background(), retryConversation, nams.RoleUser, "Find hotels in Zermatt")

	if err != nil {
		t.Fatalf("AddMessage: %v", err)
	}
	if msg.ID != "22222222-2222-2222-2222-222222222222" {
		t.Errorf("ID = %q", msg.ID)
	}
	if got := stub.count(); got != 2 {
		t.Errorf("requests = %d, want 2", got)
	}
}

func TestGivesUpAfterTwoRetriesByDefault(t *testing.T) {
	busy := refusal(409, "database_busy", "0")
	c, stub := newReplyClient(t, nil, busy, busy, busy, reply{status: 201, body: retryMessage})

	err := addMessage(c)

	if !errors.Is(err, nams.ErrConflict) {
		t.Fatalf("want ErrConflict, got %v", err)
	}
	if got := stub.count(); got != 3 {
		t.Errorf("requests = %d, want 3", got)
	}
}

func TestFailsAtOnceWhenRetryAfterIsLongerThan120Seconds(t *testing.T) {
	c, stub := newReplyClient(t, nil, refusal(503, "writes_paused", "121"), reply{status: 201, body: retryMessage})
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()

	_, err := c.ShortTerm.AddMessage(ctx, retryConversation, nams.RoleUser, "Find hotels in Zermatt")

	var te *nams.TransportError
	if !errors.As(err, &te) || !errors.Is(err, nams.ErrServiceUnavailable) {
		t.Fatalf("want ErrServiceUnavailable, got %T: %v", err, err)
	}
	if te.RetryAfter == nil || *te.RetryAfter != 121*time.Second {
		t.Errorf("RetryAfter = %v, want 121s", te.RetryAfter)
	}
	if got := stub.count(); got != 1 {
		t.Errorf("requests = %d, want 1", got)
	}
}

func TestSendsAPostAgainAfterA429RateLimitedWithRetryAfter(t *testing.T) {
	c, stub := newReplyClient(t, nil, refusal(429, "rate_limited", "0"), reply{status: 201, body: retryMessage})

	if err := addMessage(c); err != nil {
		t.Fatalf("AddMessage: %v", err)
	}
	if got := stub.count(); got != 2 {
		t.Errorf("requests = %d, want 2", got)
	}
}

func TestDoesNotSendAgainOutsideTheRule(t *testing.T) {
	list := func(c *nams.Client) error {
		_, err := c.ShortTerm.ListConversations(context.Background(), 0)
		return err
	}
	remove := func(c *nams.Client) error {
		return c.ShortTerm.DeleteConversation(context.Background(), retryConversation)
	}
	cases := []struct {
		name  string
		reply reply
		call  func(*nams.Client) error
	}{
		{"a listed code without Retry-After", refusal(409, "database_busy", ""), addMessage},
		{"Retry-After on an unlisted code", refusal(503, "db_unreachable", "0"), addMessage},
		{"a 429 with another code and Retry-After", refusal(429, "too_many_attempts", "0"), addMessage},
		{"a 429 without Retry-After", refusal(429, "too_many_attempts", ""), addMessage},
		{"Retry-After as an HTTP date", refusal(503, "writes_paused", "Wed, 21 Oct 2026 07:28:00 GMT"), addMessage},
		{"a 502 on a GET", refusal(502, "bad_gateway", ""), list},
		{"a 503 with an unlisted code and Retry-After on a DELETE", refusal(503, "db_unreachable", "0"), remove},
		{"a 502 on a POST", refusal(502, "bad_gateway", ""), addMessage},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			c, stub := newReplyClient(t, nil, tc.reply, reply{status: 201, body: retryMessage})

			err := tc.call(c)

			var te *nams.TransportError
			if !errors.As(err, &te) {
				t.Fatalf("want *TransportError, got %T: %v", err, err)
			}
			if got := stub.count(); got != 1 {
				t.Errorf("requests = %d, want 1", got)
			}
		})
	}
}

func TestSendsAGetAgainAfterADroppedConnection(t *testing.T) {
	c, _ := newReplyClient(t, nil, reply{drop: true}, reply{status: 200, body: `{"conversations":[]}`})

	started := time.Now()
	conversations, err := c.ShortTerm.ListConversations(context.Background(), 0)

	if err != nil {
		t.Fatalf("ListConversations: %v", err)
	}
	if len(conversations) != 0 {
		t.Errorf("conversations = %v, want none", conversations)
	}
	if waited := time.Since(started); waited < 450*time.Millisecond {
		t.Errorf("waited %v, want at least 0.5s", waited)
	}
}

func TestSendsAPutOrDeleteAgainAfterADroppedConnection(t *testing.T) {
	const entity = "33333333-3333-3333-3333-333333333333"
	cases := []struct {
		verb    string
		success reply
		call    func(*nams.Client) error
	}{
		{"PUT", reply{status: 200, body: `{"id":"` + entity + `","name":"Alice Smith","type":"person"}`}, func(c *nams.Client) error {
			_, err := c.LongTerm.UpdateEntity(context.Background(), entity, nams.UpdateEntityParams{Name: "Alice Smith"})
			return err
		}},
		{"DELETE", reply{status: 204}, func(c *nams.Client) error {
			return c.ShortTerm.DeleteConversation(context.Background(), retryConversation)
		}},
	}
	for _, tc := range cases {
		t.Run(tc.verb, func(t *testing.T) {
			c, stub := newReplyClient(t, nil, reply{drop: true}, tc.success)

			if err := tc.call(c); err != nil {
				t.Fatalf("%s: %v", tc.verb, err)
			}
			if got := stub.count(); got < 2 {
				t.Errorf("requests = %d, want at least 2", got)
			}
		})
	}
}

func TestDoesNotSendAPostAgainAfterADroppedConnection(t *testing.T) {
	c, stub := newReplyClient(t, nil, reply{drop: true}, reply{status: 201, body: retryMessage})

	err := addMessage(c)

	var ce *nams.ConnectionError
	if !errors.As(err, &ce) {
		t.Fatalf("want *ConnectionError, got %T: %v", err, err)
	}
	if got := stub.count(); got != 1 {
		t.Errorf("requests = %d, want 1", got)
	}
}

func TestSendsAGetAgainAfterItTimesOut(t *testing.T) {
	c, _ := newReplyClient(t, []nams.Option{nams.WithTimeout(100 * time.Millisecond)},
		reply{status: 200, body: `{"conversations":[]}`, delay: time.Second},
		reply{status: 200, body: `{"conversations":[]}`})

	if _, err := c.ShortTerm.ListConversations(context.Background(), 0); err != nil {
		t.Fatalf("ListConversations: %v", err)
	}
}

func TestSendsOnceWithMaxRetriesZero(t *testing.T) {
	c, stub := newReplyClient(t, []nams.Option{nams.WithMaxRetries(0)},
		refusal(503, "writes_paused", "0"), reply{status: 201, body: retryMessage})

	err := addMessage(c)

	if !errors.Is(err, nams.ErrServiceUnavailable) {
		t.Fatalf("want ErrServiceUnavailable, got %v", err)
	}
	if got := stub.count(); got != 1 {
		t.Errorf("requests = %d, want 1", got)
	}
}

func TestFailsAtOnceWhenRetryAfterIsLongerThanMaxRetryWait(t *testing.T) {
	c, stub := newReplyClient(t, []nams.Option{nams.WithMaxRetryWait(5 * time.Second)},
		refusal(409, "database_busy", "6"), reply{status: 201, body: retryMessage})
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()

	_, err := c.ShortTerm.AddMessage(ctx, retryConversation, nams.RoleUser, "Find hotels in Zermatt")

	if !errors.Is(err, nams.ErrConflict) {
		t.Fatalf("want ErrConflict, got %v", err)
	}
	if got := stub.count(); got != 1 {
		t.Errorf("requests = %d, want 1", got)
	}
}

func TestCancellingTheContextStopsTheWaitBeforeARetry(t *testing.T) {
	c, stub := newReplyClient(t, nil, refusal(503, "writes_paused", "60"), reply{status: 201, body: retryMessage})
	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan error, 1)

	go func() {
		_, err := c.ShortTerm.AddMessage(ctx, retryConversation, nams.RoleUser, "Find hotels in Zermatt")
		done <- err
	}()
	time.Sleep(100 * time.Millisecond)
	cancel()

	select {
	case err := <-done:
		if !errors.Is(err, context.Canceled) {
			t.Errorf("want context.Canceled, got %v", err)
		}
	case <-time.After(2 * time.Second):
		t.Fatal("the call kept waiting after the context was cancelled")
	}
	if got := stub.count(); got != 1 {
		t.Errorf("requests = %d, want 1", got)
	}
}

func TestCancellingTheContextStopsARequestInFlightWithoutSendingItAgain(t *testing.T) {
	c, stub := newReplyClient(t, nil, reply{status: 200, body: `{"conversations":[]}`, delay: time.Second})
	ctx, cancel := context.WithCancel(context.Background())
	time.AfterFunc(100*time.Millisecond, cancel)

	started := time.Now()
	_, err := c.ShortTerm.ListConversations(ctx, 0)

	if !errors.Is(err, context.Canceled) {
		t.Errorf("want context.Canceled, got %v", err)
	}
	if waited := time.Since(started); waited > 500*time.Millisecond {
		t.Errorf("returned after %v, want soon after the cancel", waited)
	}
	if got := stub.count(); got != 1 {
		t.Errorf("requests = %d, want 1", got)
	}
}
