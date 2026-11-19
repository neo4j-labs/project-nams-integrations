package nams_test

import (
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"slices"
	"sync"
	"testing"
	"time"

	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

// reply is one answer of a restStub.
type reply struct {
	status  int
	body    string
	headers map[string]string
	// drop closes the connection without a response.
	drop bool
	// delay holds the response back, until the client gives up at the latest.
	delay time.Duration
}

// received is a request that a restStub read.
type received struct {
	method   string
	path     string
	rawQuery string
	header   http.Header
	body     []byte
}

// restStub stands in for NAMS: it answers successive requests with its
// replies in order, repeating the last one, and keeps each request.
type restStub struct {
	mu       sync.Mutex
	replies  []reply
	requests []received
}

func (s *restStub) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	body, err := io.ReadAll(r.Body)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	s.mu.Lock()
	rep := s.replies[min(len(s.requests), len(s.replies)-1)]
	s.requests = append(s.requests, received{
		method:   r.Method,
		path:     r.URL.Path,
		rawQuery: r.URL.RawQuery,
		header:   r.Header.Clone(),
		body:     body,
	})
	s.mu.Unlock()

	if rep.delay > 0 {
		select {
		case <-time.After(rep.delay):
		case <-r.Context().Done():
			return
		}
	}
	if rep.drop {
		hijacker, ok := w.(http.Hijacker)
		if !ok {
			http.Error(w, "the connection cannot be dropped", http.StatusInternalServerError)
			return
		}
		if conn, _, err := hijacker.Hijack(); err == nil {
			// The client sees a dropped connection whether or not Close fails.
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
	if rep.body != "" && w.Header().Get("Content-Type") == "" {
		w.Header().Set("Content-Type", "application/json")
	}
	w.WriteHeader(rep.status)
	// A failed write reaches the client as an error, which the test sees.
	_, _ = io.WriteString(w, rep.body)
}

func (s *restStub) received() []received {
	s.mu.Lock()
	defer s.mu.Unlock()
	return slices.Clone(s.requests)
}

func (s *restStub) count() int {
	s.mu.Lock()
	defer s.mu.Unlock()
	return len(s.requests)
}

// last returns the latest request, and fails the test when there is none.
func (s *restStub) last(t *testing.T) received {
	t.Helper()
	requests := s.received()
	require.NotEmpty(t, requests, "the stub received no request")
	return requests[len(requests)-1]
}

// newRESTClient starts a restStub with replies and returns a REST client of
// it, with opts after the endpoint and API key.
func newRESTClient(t *testing.T, opts []nams.Option, replies ...reply) (*nams.Client, *restStub) {
	t.Helper()
	stub := &restStub{replies: replies}
	srv := httptest.NewServer(stub)
	t.Cleanup(srv.Close)
	c, err := nams.New(append([]nams.Option{
		nams.WithEndpoint(srv.URL + "/v1"),
		nams.WithAPIKey("nams_test_key"),
	}, opts...)...)
	require.NoError(t, err)
	return c, stub
}

// as returns v as a T, and fails the test when it is not one.
func as[T any](t *testing.T, v any) T {
	t.Helper()
	got, ok := v.(T)
	require.Truef(t, ok, "got %T, want %T", v, got)
	return got
}

func listConversations(ctx context.Context, c *nams.Client) error {
	_, err := c.ShortTerm.ListConversations(ctx, 0)
	return err
}
