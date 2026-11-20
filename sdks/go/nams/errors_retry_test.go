package nams_test

import (
	"context"
	"testing"
	"time"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

const (
	retryConversation = "11111111-1111-1111-1111-111111111111"
	retryMessageID    = "22222222-2222-2222-2222-222222222222"
	retryEntity       = "33333333-3333-3333-3333-333333333333"
)

var (
	created      = reply{status: 201, body: `{"id":"` + retryMessageID + `","conversationId":"` + retryConversation + `","role":"user","content":"Find hotels in Zermatt","createdAt":"2026-11-12T00:00:00Z"}`}
	noneListed   = reply{status: 200, body: `{"conversations":[]}`}
	droppedReply = reply{drop: true}
)

func refusal(status int, code, retryAfter string) reply {
	r := reply{status: status, body: `{"error":"` + code + `","message":"refused: ` + code + `"}`}
	if retryAfter != "" {
		r.headers = map[string]string{"Retry-After": retryAfter}
	}
	return r
}

func addMessage(ctx context.Context, c *nams.Client) error {
	_, err := c.ShortTerm.AddMessage(ctx, retryConversation, nams.RoleUser, "Find hotels in Zermatt")
	return err
}

func updateEntity(ctx context.Context, c *nams.Client) error {
	_, err := c.LongTerm.UpdateEntity(ctx, retryEntity, nams.UpdateEntityParams{Name: "Alice Smith"})
	return err
}

func deleteConversation(ctx context.Context, c *nams.Client) error {
	_, err := c.ShortTerm.DeleteConversation(ctx, retryConversation)
	return err
}

func connect(ctx context.Context, c *nams.Client) error {
	return c.Connect(ctx)
}

func TestAFailureNamesItsKindStatusAndText(t *testing.T) {
	cases := map[string]struct {
		reply reply
		// call defaults to ListConversations.
		call func(context.Context, *nams.Client) error
		// auth: the failure is an *AuthenticationError, not a *TransportError.
		auth    bool
		code    string
		message string
		kinds   []error
	}{
		"400 with an error and no code": {
			reply:   reply{status: 400, body: `{"error":"unknown field: threshold"}`},
			code:    "unknown field: threshold",
			message: "list_conversations failed: HTTP 400: unknown field: threshold",
			kinds:   []error{nams.ErrBadRequest},
		},
		"400 invalid_limit": {
			reply:   reply{status: 400, body: `{"error":"invalid_limit","message":"limit must be between 1 and 200","max":200}`},
			code:    "invalid_limit",
			message: "list_conversations failed: HTTP 400: invalid_limit: limit must be between 1 and 200",
			kinds:   []error{nams.ErrInvalidLimit, nams.ErrBadRequest},
		},
		"401": {
			reply:   reply{status: 401, body: `{"error":"unauthorized","message":"invalid API key"}`},
			auth:    true,
			message: "list_conversations failed: HTTP 401: unauthorized: invalid API key",
		},
		"403": {
			reply:   reply{status: 403, body: `{"error":"not a member of workspace"}`},
			auth:    true,
			message: "list_conversations failed: HTTP 403: not a member of workspace",
			kinds:   []error{nams.ErrForbidden},
		},
		"403 on Connect": {
			reply:   reply{status: 403, body: `{"error":"not a member of workspace"}`},
			call:    connect,
			auth:    true,
			message: "connect: auth failed: 403",
			kinds:   []error{nams.ErrForbidden},
		},
		"400 on Connect, as NAMS answers an admin key that names no workspace": {
			reply:   reply{status: 400, body: `{"error":"workspace_id required"}`},
			call:    connect,
			code:    "workspace_id required",
			message: "connect: connect failed: HTTP 400: workspace_id required",
			kinds:   []error{nams.ErrBadRequest},
		},
		"409 database_unavailable": {
			reply:   reply{status: 409, body: `{"error":"database_unavailable","message":"workspace database is unavailable","workspaceID":"ws"}`},
			code:    "database_unavailable",
			message: "list_conversations failed: HTTP 409: database_unavailable: workspace database is unavailable",
			kinds:   []error{nams.ErrConflict},
		},
		"409 with a code field": {
			reply:   reply{status: 409, body: `{"code":"database_busy","error":"the workspace database is busy"}`},
			code:    "database_busy",
			message: "list_conversations failed: HTTP 409: database_busy: the workspace database is busy",
			kinds:   []error{nams.ErrConflict},
		},
		"422 cross_user_merge": {
			reply:   reply{status: 422, body: `{"error":"cross_user_merge","message":"entities belong to different users"}`},
			code:    "cross_user_merge",
			message: "list_conversations failed: HTTP 422: cross_user_merge: entities belong to different users",
			kinds:   []error{nams.ErrUnprocessableEntity},
		},
		"422 schema_violation on AddEntity": {
			reply: reply{status: 422, body: `{"error":"schema_violation","message":"Type \"Spaceship\" is not declared in the active ontology (revision 2)","declared_types":["Person","Hotel"]}`},
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.AddEntity(ctx, "Enterprise", "Spaceship")
				return err
			},
			code:    "schema_violation",
			message: `add_entity failed: HTTP 422: schema_violation: Type "Spaceship" is not declared in the active ontology (revision 2)`,
			kinds:   []error{nams.ErrUnprocessableEntity},
		},
		"424 external_database_error": {
			reply:   reply{status: 424, body: `{"error":"external_database_error","message":"the workspace database refused the query","workspaceID":"ws"}`},
			code:    "external_database_error",
			message: "list_conversations failed: HTTP 424: external_database_error: the workspace database refused the query",
			kinds:   []error{nams.ErrExternalDatabase},
		},
		"429 rate_limited": {
			reply:   reply{status: 429, body: `{"error":"rate_limited","message":"too many requests"}`},
			code:    "rate_limited",
			message: "list_conversations failed: HTTP 429: rate_limited: too many requests",
			kinds:   []error{nams.ErrRateLimited},
		},
		"500 with a body that says nothing": {
			reply:   reply{status: 500, body: `upstream broke`},
			message: "list_conversations failed: HTTP 500",
		},
		"500 on a POST": {
			reply: reply{status: 500, body: `{"error":"boom"}`},
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.ShortTerm.CreateConversation(ctx, nams.CreateConversationParams{UserID: "x"})
				return err
			},
			code:    "boom",
			message: "create_conversation failed: HTTP 500: boom",
		},
		"503 user_partition_not_ready": {
			reply:   reply{status: 503, body: `{"error":"user_partition_not_ready","message":"the user's memory is being prepared","workspaceId":"ws"}`},
			code:    "user_partition_not_ready",
			message: "list_conversations failed: HTTP 503: user_partition_not_ready: the user's memory is being prepared",
			kinds:   []error{nams.ErrServiceUnavailable},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, _ := newRESTClient(t, nil, tc.reply)
			call := tc.call
			if call == nil {
				call = listConversations
			}

			err := call(context.Background(), c)

			require.EqualError(t, err, tc.message)
			for _, kind := range tc.kinds {
				require.ErrorIs(t, err, kind)
			}
			if tc.auth {
				var ae *nams.AuthenticationError
				require.ErrorAs(t, err, &ae)
				assert.Equal(t, tc.reply.status, ae.StatusCode)
				return
			}
			var te *nams.TransportError
			require.ErrorAs(t, err, &te)
			assert.Equal(t, tc.reply.status, te.StatusCode)
			assert.Equal(t, tc.code, te.Code)
		})
	}
}

func TestAFailureCarriesWhatTheServiceSent(t *testing.T) {
	notAMember := map[string]any{"error": "not a member of workspace"}
	cases := map[string]struct {
		reply reply
		check func(t *testing.T, err error)
	}{
		"the largest limit, from invalid_limit": {
			reply: reply{status: 400, body: `{"error":"invalid_limit","message":"limit must be between 1 and 200","max":200}`},
			check: func(t *testing.T, err error) {
				var te *nams.TransportError
				require.ErrorAs(t, err, &te)
				assert.Equal(t, 200, te.Max)
			},
		},
		"Retry-After in seconds": {
			reply: refusal(429, "rate_limited", "3600"),
			check: func(t *testing.T, err error) {
				var te *nams.TransportError
				require.ErrorAs(t, err, &te)
				require.NotNil(t, te.RetryAfter)
				assert.Equal(t, time.Hour, *te.RetryAfter)
			},
		},
		"a Retry-After longer than the longest wait": {
			reply: refusal(503, "writes_paused", "121"),
			check: func(t *testing.T, err error) {
				var te *nams.TransportError
				require.ErrorAs(t, err, &te)
				require.NotNil(t, te.RetryAfter)
				assert.Equal(t, 121*time.Second, *te.RetryAfter)
			},
		},
		"the parsed body of a 403": {
			reply: reply{status: 403, body: `{"error":"not a member of workspace"}`},
			check: func(t *testing.T, err error) {
				var ae *nams.AuthenticationError
				require.ErrorAs(t, err, &ae)
				assert.Equal(t, notAMember, ae.Body)
			},
		},
		"the parsed body of a 409": {
			reply: reply{status: 409, body: `{"error":"not a member of workspace"}`},
			check: func(t *testing.T, err error) {
				var te *nams.TransportError
				require.ErrorAs(t, err, &te)
				assert.Equal(t, notAMember, te.Body)
			},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, _ := newRESTClient(t, nil, tc.reply)

			tc.check(t, listConversations(context.Background(), c))
		})
	}
}

func TestSendsAgainAfterARefusalWithRetryAfter(t *testing.T) {
	cases := map[string]reply{
		"503 writes_paused": refusal(503, "writes_paused", "0"),
		"429 rate_limited":  refusal(429, "rate_limited", "0"),
	}
	for name, refused := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, nil, refused, created)

			msg, err := c.ShortTerm.AddMessage(context.Background(), retryConversation, nams.RoleUser, "Find hotels in Zermatt")

			require.NoError(t, err)
			assert.Equal(t, retryMessageID, msg.ID)
			assert.Equal(t, 2, stub.count())
		})
	}
}

func TestSendsAgainAfterAnUnknownOutcome(t *testing.T) {
	cases := map[string]struct {
		opts    []nams.Option
		replies []reply
		call    func(context.Context, *nams.Client) error
	}{
		"a GET whose connection dropped": {
			replies: []reply{droppedReply, noneListed},
			call:    listConversations,
		},
		"a PUT whose connection dropped": {
			replies: []reply{droppedReply, {status: 200, body: `{"id":"` + retryEntity + `","name":"Alice Smith","type":"person"}`}},
			call:    updateEntity,
		},
		"a DELETE whose connection dropped": {
			replies: []reply{droppedReply, {status: 204}},
			call:    deleteConversation,
		},
		"a GET that timed out": {
			opts:    []nams.Option{nams.WithTimeout(100 * time.Millisecond)},
			replies: []reply{{status: 200, body: `{"conversations":[]}`, delay: time.Second}, noneListed},
			call:    listConversations,
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, tc.opts, tc.replies...)
			started := time.Now()

			err := tc.call(context.Background(), c)

			require.NoError(t, err)
			assert.GreaterOrEqual(t, stub.count(), 2)
			assert.GreaterOrEqual(t, time.Since(started), 450*time.Millisecond, "the first retry waits 0.5s")
		})
	}
}

func TestDoesNotSendAgain(t *testing.T) {
	busy := refusal(409, "database_busy", "0")
	cases := map[string]struct {
		opts    []nams.Option
		replies []reply
		call    func(context.Context, *nams.Client) error
		// sent is how many requests reach the service.
		sent int
		// status is the StatusCode of the *TransportError; 0 is a *ConnectionError.
		status int
	}{
		"after two retries, by default": {
			replies: []reply{busy, busy, busy, created},
			call:    addMessage,
			sent:    3,
			status:  409,
		},
		"with MaxRetries 0": {
			opts:    []nams.Option{nams.WithMaxRetries(0)},
			replies: []reply{refusal(503, "writes_paused", "0"), created},
			call:    addMessage,
			sent:    1,
			status:  503,
		},
		"when Retry-After is longer than 120s": {
			replies: []reply{refusal(503, "writes_paused", "121"), created},
			call:    addMessage,
			sent:    1,
			status:  503,
		},
		"when Retry-After is longer than MaxRetryWait": {
			opts:    []nams.Option{nams.WithMaxRetryWait(5 * time.Second)},
			replies: []reply{refusal(409, "database_busy", "6"), created},
			call:    addMessage,
			sent:    1,
			status:  409,
		},
		"a listed code without Retry-After": {
			replies: []reply{refusal(409, "database_busy", ""), created},
			call:    addMessage,
			sent:    1,
			status:  409,
		},
		"Retry-After on an unlisted code": {
			replies: []reply{refusal(503, "db_unreachable", "0"), created},
			call:    addMessage,
			sent:    1,
			status:  503,
		},
		"a 429 with another code and Retry-After": {
			replies: []reply{refusal(429, "too_many_attempts", "0"), created},
			call:    addMessage,
			sent:    1,
			status:  429,
		},
		"a 429 without Retry-After": {
			replies: []reply{refusal(429, "too_many_attempts", ""), created},
			call:    addMessage,
			sent:    1,
			status:  429,
		},
		"Retry-After as an HTTP date": {
			replies: []reply{refusal(503, "writes_paused", "Wed, 21 Oct 2026 07:28:00 GMT"), created},
			call:    addMessage,
			sent:    1,
			status:  503,
		},
		"a 502 on a GET": {
			replies: []reply{refusal(502, "bad_gateway", ""), created},
			call:    listConversations,
			sent:    1,
			status:  502,
		},
		"a 503 with an unlisted code and Retry-After on a DELETE": {
			replies: []reply{refusal(503, "db_unreachable", "0"), created},
			call:    deleteConversation,
			sent:    1,
			status:  503,
		},
		"a 502 on a POST": {
			replies: []reply{refusal(502, "bad_gateway", ""), created},
			call:    addMessage,
			sent:    1,
			status:  502,
		},
		"a POST whose connection dropped": {
			replies: []reply{droppedReply, created},
			call:    addMessage,
			sent:    1,
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, tc.opts, tc.replies...)
			// A wait the rule does not allow would outlast this.
			ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
			t.Cleanup(cancel)

			err := tc.call(ctx, c)

			if tc.status == 0 {
				var ce *nams.ConnectionError
				require.ErrorAs(t, err, &ce)
			} else {
				var te *nams.TransportError
				require.ErrorAs(t, err, &te)
				assert.Equal(t, tc.status, te.StatusCode)
			}
			assert.Equal(t, tc.sent, stub.count())
		})
	}
}

func TestCancellingTheContextStopsTheCall(t *testing.T) {
	cases := map[string]struct {
		replies []reply
		call    func(context.Context, *nams.Client) error
	}{
		"in the wait before a retry": {
			replies: []reply{refusal(503, "writes_paused", "60"), created},
			call:    addMessage,
		},
		"with a request in flight, without sending it again": {
			replies: []reply{{status: 200, body: `{"conversations":[]}`, delay: time.Second}},
			call:    listConversations,
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, nil, tc.replies...)
			ctx, cancel := context.WithCancel(context.Background())
			t.Cleanup(cancel)
			done := make(chan error, 1)
			go func() { done <- tc.call(ctx, c) }()
			require.Eventually(t, func() bool { return stub.count() == 1 }, 2*time.Second, 10*time.Millisecond)

			cancel()

			select {
			case err := <-done:
				require.ErrorIs(t, err, context.Canceled)
			case <-time.After(500 * time.Millisecond):
				require.Fail(t, "the call kept going after the context was cancelled")
			}
			assert.Equal(t, 1, stub.count())
		})
	}
}
