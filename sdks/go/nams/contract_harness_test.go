package nams

import (
	"strings"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

var harnessAuth = map[string]string{"Authorization": "Bearer nams_contract-test"}

func TestContractHarnessValidatesARequestAgainstThePinnedSpec(t *testing.T) {
	c := loadContract(t)
	cases := map[string]struct {
		req       capturedRequest
		operation string
		// want is text that an error names; "" means the request is valid.
		want string
	}{
		"a request that the spec declares": {
			req:       capturedRequest{Method: "POST", Path: "/v1/conversations/c-1/search", Headers: harnessAuth, Body: map[string]any{"query": "hotels", "limit": 5}},
			operation: "POST /v1/conversations/{id}/search",
		},
		"an undeclared body field": {
			req:       capturedRequest{Method: "POST", Path: "/v1/conversations/c-1/search", Headers: harnessAuth, Body: map[string]any{"query": "hotels", "threshold": 0.5}},
			operation: "POST /v1/conversations/{id}/search",
			want:      "threshold",
		},
		"a query parameter of the wrong type": {
			req:       capturedRequest{Method: "GET", Path: "/v1/conversations/c-1/messages", Headers: harnessAuth, Query: map[string]string{"limit": "many"}},
			operation: "GET /v1/conversations/{id}/messages",
			want:      "limit",
		},
		"an undeclared query parameter": {
			req:       capturedRequest{Method: "GET", Path: "/v1/auth/api-keys", Headers: harnessAuth, Query: map[string]string{"workspace_id": "w-1"}},
			operation: "GET /v1/auth/api-keys",
			want:      "workspace_id",
		},
		"a missing Authorization header": {
			req:       capturedRequest{Method: "GET", Path: "/v1/conversations/c-1/messages"},
			operation: "GET /v1/conversations/{id}/messages",
			want:      "Authorization",
		},
		"a path that no operation has": {
			req:  capturedRequest{Method: "GET", Path: "/v1/nowhere", Headers: harnessAuth},
			want: "no operation of the pinned spec matches",
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			assert.Equal(t, tc.operation, c.operationOf(tc.req))

			errs := c.validateRequest(tc.req)

			if tc.want == "" {
				assert.Empty(t, errs)
			} else {
				assert.Contains(t, strings.Join(errs, "\n"), tc.want)
			}
		})
	}
}

func TestContractHarnessValidatesAResponseBodyAgainstThePinnedSpec(t *testing.T) {
	c := loadContract(t)
	f := loadFixture(t, "POST /v1/conversations/{id}/search")
	cases := map[string]struct {
		status int
		body   []byte
		// want is text that an error names; "" means the body is valid.
		want string
	}{
		"the operation's fixture": {status: f.Status, body: f.Body},
		"an id of the wrong type": {status: 200, body: []byte(`{"messages":[{"id":1}]}`), want: "id"},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			errs := c.validateResponse(f.Operation, tc.status, tc.body)

			if tc.want == "" {
				require.Empty(t, errs)
			} else {
				assert.Contains(t, strings.Join(errs, "\n"), tc.want)
			}
		})
	}
}
