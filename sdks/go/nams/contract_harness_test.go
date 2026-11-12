package nams

import (
	"strings"
	"testing"
)

var harnessAuth = map[string]string{"Authorization": "Bearer nams_contract-test"}

func TestContractHarnessAcceptsARequestThatThePinnedSpecDeclares(t *testing.T) {
	c := loadContract(t)
	req := capturedRequest{
		Method:  "POST",
		Path:    "/v1/conversations/c-1/search",
		Headers: harnessAuth,
		Body:    map[string]interface{}{"query": "hotels", "limit": 5},
	}
	if got := c.operationOf(req); got != "POST /v1/conversations/{id}/search" {
		t.Fatalf("operationOf = %q", got)
	}
	if errs := c.validateRequest(req); len(errs) != 0 {
		t.Fatalf("validateRequest = %v", errs)
	}
}

func TestContractHarnessRejectsWhatThePinnedSpecDoesNotDeclare(t *testing.T) {
	c := loadContract(t)
	cases := []struct {
		name string
		req  capturedRequest
		want string
	}{
		{"an undeclared body field", capturedRequest{Method: "POST", Path: "/v1/conversations/c-1/search", Headers: harnessAuth,
			Body: map[string]interface{}{"query": "hotels", "threshold": 0.5}}, "threshold"},
		{"a query parameter of the wrong type", capturedRequest{Method: "GET", Path: "/v1/conversations/c-1/messages", Headers: harnessAuth,
			Query: map[string]string{"limit": "many"}}, "limit"},
		{"an undeclared query parameter", capturedRequest{Method: "GET", Path: "/v1/auth/api-keys", Headers: harnessAuth,
			Query: map[string]string{"workspace_id": "w-1"}}, "workspace_id"},
		{"a missing Authorization header", capturedRequest{Method: "GET", Path: "/v1/conversations/c-1/messages"}, "Authorization"},
		{"a path that no operation has", capturedRequest{Method: "GET", Path: "/v1/nowhere", Headers: harnessAuth}, "no operation of the pinned spec matches"},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			errs := c.validateRequest(tc.req)
			if !strings.Contains(strings.Join(errs, "\n"), tc.want) {
				t.Fatalf("validateRequest = %v, want an error naming %q", errs, tc.want)
			}
		})
	}
}

func TestContractHarnessChecksAResponseBodyAgainstTheSpec(t *testing.T) {
	c := loadContract(t)
	f := loadFixture(t, "POST /v1/conversations/{id}/search")
	if errs := c.validateResponse(f.Operation, f.Status, f.Body); len(errs) != 0 {
		t.Fatalf("the fixture does not match: %v", errs)
	}
	bad := []byte(`{"messages":[{"id":1}]}`)
	if errs := c.validateResponse(f.Operation, 200, bad); !strings.Contains(strings.Join(errs, "\n"), "id") {
		t.Fatalf("validateResponse = %v, want an error naming id", errs)
	}
}
