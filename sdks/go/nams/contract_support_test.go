package nams

// Contract-test harness: validates captured REST requests, and response
// bodies, against the pinned spec (contract/nams-openapi.json).

import (
	"bytes"
	"cmp"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"sync"
	"testing"

	"github.com/getkin/kin-openapi/openapi3"
	"github.com/getkin/kin-openapi/openapi3filter"
	"github.com/getkin/kin-openapi/routers"
	"github.com/stretchr/testify/require"
)

var contractDir = filepath.Join("..", "..", "..", "contract")

var httpMethods = []string{"get", "put", "post", "delete", "options", "head", "patch", "trace"}

type capturedRequest struct {
	Method  string
	Path    string
	Query   map[string]string
	Headers map[string]string
	Body    any
}

type contractFixture struct {
	Operation string          `json:"operation"`
	Status    int             `json:"status"`
	Body      json.RawMessage `json:"body"`
}

type contractTemplate struct {
	path    string
	pattern *regexp.Regexp
}

type contract struct {
	raw       map[string]any
	doc       *openapi3.T
	templates []contractTemplate
}

var pinnedContract = sync.OnceValues(func() (*contract, error) {
	data, err := os.ReadFile(filepath.Join(contractDir, "nams-openapi.json"))
	if err != nil {
		return nil, err
	}
	return newContract(data)
})

// loadContract returns the pinned spec, loaded once per test binary.
func loadContract(t *testing.T) *contract {
	t.Helper()
	c, err := pinnedContract()
	require.NoError(t, err, "load the pinned spec")
	return c
}

func newContract(data []byte) (*contract, error) {
	var raw map[string]any
	if err := json.Unmarshal(data, &raw); err != nil {
		return nil, err
	}
	closed, err := json.Marshal(closeObjectSchemas(raw))
	if err != nil {
		return nil, err
	}
	doc, err := openapi3.NewLoader().LoadFromData(closed)
	if err != nil {
		return nil, err
	}
	specPaths, ok := raw["paths"].(map[string]any)
	if !ok {
		return nil, errors.New("the spec has no paths object")
	}
	paths := make([]string, 0, len(specPaths))
	for p := range specPaths {
		paths = append(paths, p)
	}
	// A literal segment wins over a parameter: /v1/entities/graph over /v1/entities/{id}.
	slices.SortFunc(paths, func(a, b string) int {
		return cmp.Or(cmp.Compare(strings.Count(a, "{"), strings.Count(b, "{")), cmp.Compare(a, b))
	})
	c := &contract{raw: raw, doc: doc, templates: make([]contractTemplate, 0, len(paths))}
	for _, p := range paths {
		c.templates = append(c.templates, contractTemplate{path: p, pattern: templatePattern(p)})
	}
	return c, nil
}

func templatePattern(template string) *regexp.Regexp {
	var b strings.Builder
	b.WriteString("^")
	for _, part := range regexp.MustCompile(`\{[^}]+\}|[^{]+`).FindAllString(template, -1) {
		if strings.HasPrefix(part, "{") {
			b.WriteString("[^/]+")
		} else {
			b.WriteString(regexp.QuoteMeta(part))
		}
	}
	b.WriteString("$")
	return regexp.MustCompile(b.String())
}

// closeObjectSchemas makes each object schema that lists properties, and sets
// no additionalProperties, closed: NAMS decodes request bodies strictly, and
// the spec cannot say so.
func closeObjectSchemas(spec map[string]any) map[string]any {
	var closeSchema func(any)
	closeSchema = func(node any) {
		s, ok := node.(map[string]any)
		if !ok {
			return
		}
		if props, ok := s["properties"].(map[string]any); ok {
			if _, set := s["additionalProperties"]; !set {
				s["additionalProperties"] = false
			}
			for _, child := range props {
				closeSchema(child)
			}
		}
		if additional, ok := s["additionalProperties"].(map[string]any); ok {
			closeSchema(additional)
		}
		closeSchema(s["items"])
		for _, key := range []string{"allOf", "oneOf", "anyOf"} {
			if parts, ok := s[key].([]any); ok {
				for _, part := range parts {
					closeSchema(part)
				}
			}
		}
	}
	if components, ok := spec["components"].(map[string]any); ok {
		if schemas, ok := components["schemas"].(map[string]any); ok {
			for _, schema := range schemas {
				closeSchema(schema)
			}
		}
	}
	// A spec without a paths object has none to close, and newContract rejects it.
	paths, _ := spec["paths"].(map[string]any)
	for _, entry := range paths {
		item, ok := entry.(map[string]any)
		if !ok {
			continue
		}
		for _, method := range httpMethods {
			op, ok := item[method].(map[string]any)
			if !ok {
				continue
			}
			if params, ok := op["parameters"].([]any); ok {
				for _, p := range params {
					if param, ok := p.(map[string]any); ok {
						closeSchema(param["schema"])
					}
				}
			}
			bodies := []any{op["requestBody"]}
			if responses, ok := op["responses"].(map[string]any); ok {
				for _, r := range responses {
					bodies = append(bodies, r)
				}
			}
			for _, body := range bodies {
				b, ok := body.(map[string]any)
				if !ok {
					continue
				}
				content, ok := b["content"].(map[string]any)
				if !ok {
					continue
				}
				for _, entry := range content {
					if media, ok := entry.(map[string]any); ok {
						closeSchema(media["schema"])
					}
				}
			}
		}
	}
	return spec
}

// operationOf names the operation ("METHOD /path") that a request matches, or "".
func (c *contract) operationOf(req capturedRequest) string {
	template, _ := c.match(req.Method, req.Path)
	if template == "" {
		return ""
	}
	return strings.ToUpper(req.Method) + " " + template
}

func (c *contract) match(method, path string) (string, map[string]string) {
	for _, tpl := range c.templates {
		if !tpl.pattern.MatchString(path) {
			continue
		}
		item := c.doc.Paths.Find(tpl.path)
		if item == nil || item.GetOperation(strings.ToUpper(method)) == nil {
			continue
		}
		params := map[string]string{}
		names := regexp.MustCompile(`\{([^}]+)\}`).FindAllStringSubmatch(tpl.path, -1)
		values := strings.Split(path, "/")
		segments := strings.Split(tpl.path, "/")
		for i, seg := range segments {
			for _, n := range names {
				if seg != "{"+n[1]+"}" {
					continue
				}
				value, err := url.PathUnescape(values[i])
				if err != nil {
					// A value that does not unescape is checked as it was sent.
					value = values[i]
				}
				params[n[1]] = value
			}
		}
		return tpl.path, params
	}
	return "", nil
}

func (c *contract) route(method, template string) *routers.Route {
	item := c.doc.Paths.Find(template)
	return &routers.Route{Spec: c.doc, Path: template, PathItem: item, Method: strings.ToUpper(method), Operation: item.GetOperation(strings.ToUpper(method))}
}

// validateRequest lists the ways a request breaks the spec: none when it matches.
func (c *contract) validateRequest(req capturedRequest) []string {
	template, pathParams := c.match(req.Method, req.Path)
	if template == "" {
		return []string{fmt.Sprintf("%s %s: no operation of the pinned spec matches", req.Method, req.Path)}
	}
	route := c.route(req.Method, template)
	var errs []string
	declared := map[string]bool{}
	for _, p := range route.Operation.Parameters {
		if p.Value.In == "query" {
			declared[p.Value.Name] = true
		}
	}
	for name := range req.Query {
		if !declared[name] {
			errs = append(errs, fmt.Sprintf("query parameter %s is not declared", name))
		}
	}
	if req.Body != nil && route.Operation.RequestBody == nil {
		errs = append(errs, route.Method+" "+template+" declares no request body")
	}

	httpReq, err := httpRequest(req)
	if err != nil {
		return append(errs, err.Error())
	}
	input := &openapi3filter.RequestValidationInput{
		Request:    httpReq,
		PathParams: pathParams,
		Route:      route,
		Options: &openapi3filter.Options{
			MultiError: true,
			AuthenticationFunc: func(_ context.Context, in *openapi3filter.AuthenticationInput) error {
				s := in.SecurityScheme
				if s.Type == "apiKey" && s.In == "header" && in.RequestValidationInput.Request.Header.Get(s.Name) == "" {
					return errors.New("the Authorization header that the operation's security requires is missing")
				}
				return nil
			},
		},
	}
	if err := openapi3filter.ValidateRequest(context.Background(), input); err != nil {
		errs = append(errs, flatten(err)...)
	}
	return errs
}

func httpRequest(req capturedRequest) (*http.Request, error) {
	u := url.URL{Scheme: "https", Host: "memory.neo4jlabs.com", Path: req.Path}
	q := url.Values{}
	for k, v := range req.Query {
		q.Set(k, v)
	}
	u.RawQuery = q.Encode()
	var body io.Reader = http.NoBody
	if req.Body != nil {
		data, err := json.Marshal(req.Body)
		if err != nil {
			return nil, err
		}
		body = bytes.NewReader(data)
	}
	httpReq, err := http.NewRequest(strings.ToUpper(req.Method), u.String(), body)
	if err != nil {
		return nil, err
	}
	for k, v := range req.Headers {
		httpReq.Header.Set(k, v)
	}
	if req.Body != nil {
		httpReq.Header.Set("Content-Type", "application/json")
	}
	return httpReq, nil
}

// validateResponse lists the ways a response body breaks the schema of one status of an operation.
func (c *contract) validateResponse(operation string, status int, body []byte) []string {
	method, template, _ := strings.Cut(operation, " ")
	item := c.doc.Paths.Find(template)
	if item == nil || item.GetOperation(method) == nil {
		return []string{"the pinned spec has no " + operation}
	}
	route := c.route(method, template)
	declared := route.Operation.Responses.Status(status)
	if declared == nil {
		return []string{fmt.Sprintf("%s declares no %d response", operation, status)}
	}
	if len(declared.Value.Content) == 0 {
		if len(body) == 0 || string(body) == "null" {
			return nil
		}
		return []string{fmt.Sprintf("%s %d declares no body", operation, status)}
	}
	if declared.Value.Content.Get("application/json") == nil {
		if len(body) == 0 || string(body) == "null" {
			return nil
		}
		return []string{fmt.Sprintf("%s %d declares no JSON body", operation, status)}
	}
	httpReq, err := http.NewRequest(method, "https://memory.neo4jlabs.com"+template, http.NoBody)
	if err != nil {
		return []string{err.Error()}
	}
	input := &openapi3filter.ResponseValidationInput{
		RequestValidationInput: &openapi3filter.RequestValidationInput{Request: httpReq, Route: route},
		Status:                 status,
		Header:                 http.Header{"Content-Type": {"application/json"}},
		Options:                &openapi3filter.Options{MultiError: true, IncludeResponseStatus: true},
	}
	input.SetBodyBytes(body)
	if err := openapi3filter.ValidateResponse(context.Background(), input); err != nil {
		return flatten(err)
	}
	return nil
}

func flatten(err error) []string {
	var multi openapi3.MultiError
	if errors.As(err, &multi) {
		out := make([]string, 0, len(multi))
		for _, e := range multi {
			out = append(out, flatten(e)...)
		}
		return out
	}
	return []string{err.Error()}
}

func fixtureName(operation string) string {
	method, path, _ := strings.Cut(operation, " ")
	path = strings.NewReplacer("{", "", "}", "", "/", "-").Replace(path)
	return strings.ToLower(method) + path + ".json"
}

func loadFixture(t *testing.T, operation string) contractFixture {
	t.Helper()
	f, err := readFixture(operation)
	require.NoErrorf(t, err, "fixture for %s", operation)
	return f
}

func readFixture(operation string) (contractFixture, error) {
	var f contractFixture
	data, err := os.ReadFile(filepath.Join(contractDir, "fixtures", fixtureName(operation)))
	if err != nil {
		return f, err
	}
	err = json.Unmarshal(data, &f)
	return f, err
}

// contractCoverage maps each method that coverage.json maps for a language to
// its operation. A method that sends two operations has one entry for each,
// named "method (OPERATION)".
func contractCoverage(t *testing.T, language string) map[string]string {
	t.Helper()
	data, err := os.ReadFile(filepath.Join(contractDir, "coverage.json"))
	require.NoError(t, err)
	var manifest map[string]map[string]string
	require.NoError(t, json.Unmarshal(data, &manifest))
	byMethod := map[string][]string{}
	for operation, entry := range manifest {
		if m, ok := entry[language]; ok && m != "pending" {
			byMethod[m] = append(byMethod[m], operation)
		}
	}
	tests := map[string]string{}
	for method, operations := range byMethod {
		for _, operation := range operations {
			if len(operations) == 1 {
				tests[method] = operation
			} else {
				tests[method+" ("+operation+")"] = operation
			}
		}
	}
	return tests
}

// contractStub is a local NAMS stand-in: it captures each request, and answers
// it with the fixture of the operation it matches (404 when there is none).
type contractStub struct {
	*httptest.Server
	mu       sync.Mutex
	requests []capturedRequest
}

func startContractStub(t testing.TB, c *contract) *contractStub {
	t.Helper()
	stub := &contractStub{}
	stub.Server = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		captured := capturedRequest{Method: r.Method, Path: r.URL.Path, Query: map[string]string{}, Headers: map[string]string{}}
		for k, v := range r.URL.Query() {
			captured.Query[k] = v[0]
		}
		for k, v := range r.Header {
			captured.Headers[k] = v[0]
		}
		data, err := io.ReadAll(r.Body)
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		if len(data) > 0 {
			var body any
			if err := json.Unmarshal(data, &body); err != nil {
				body = string(data)
			}
			captured.Body = body
		}
		stub.mu.Lock()
		stub.requests = append(stub.requests, captured)
		stub.mu.Unlock()

		f, err := readFixture(c.operationOf(captured))
		if err != nil {
			f = contractFixture{Status: http.StatusNotFound, Body: json.RawMessage(`{"error":"no fixture"}`)}
		}
		if string(f.Body) == "null" {
			w.WriteHeader(f.Status)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(f.Status)
		// A failed write reaches the client as an error, which the test sees.
		_, _ = w.Write(f.Body)
	}))
	t.Cleanup(stub.Close)
	return stub
}

func (s *contractStub) captured() []capturedRequest {
	s.mu.Lock()
	defer s.mu.Unlock()
	return slices.Clone(s.requests)
}
