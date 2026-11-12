package nams

// Contract-test harness: validates captured REST requests, and response
// bodies, against the pinned spec (contract/nams-openapi.json).

import (
	"bytes"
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
	"sort"
	"strings"
	"sync"
	"testing"

	"github.com/getkin/kin-openapi/openapi3"
	"github.com/getkin/kin-openapi/openapi3filter"
	"github.com/getkin/kin-openapi/routers"
)

var contractDir = filepath.Join("..", "..", "..", "contract")

var httpMethods = []string{"get", "put", "post", "delete", "options", "head", "patch", "trace"}

type capturedRequest struct {
	Method  string
	Path    string
	Query   map[string]string
	Headers map[string]string
	Body    interface{}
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
	raw       map[string]interface{}
	doc       *openapi3.T
	templates []contractTemplate
}

var (
	pinnedOnce sync.Once
	pinned     *contract
	pinnedErr  error
)

// loadContract returns the pinned spec, loaded once per test binary.
func loadContract(t *testing.T) *contract {
	t.Helper()
	pinnedOnce.Do(func() {
		data, err := os.ReadFile(filepath.Join(contractDir, "nams-openapi.json"))
		if err != nil {
			pinnedErr = err
			return
		}
		pinned, pinnedErr = newContract(data)
	})
	if pinnedErr != nil {
		t.Fatalf("load the pinned spec: %v", pinnedErr)
	}
	return pinned
}

func newContract(data []byte) (*contract, error) {
	var raw map[string]interface{}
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
	paths := make([]string, 0)
	for p := range raw["paths"].(map[string]interface{}) {
		paths = append(paths, p)
	}
	// A literal segment wins over a parameter: /v1/entities/graph over /v1/entities/{id}.
	sort.Slice(paths, func(i, j int) bool {
		ci, cj := strings.Count(paths[i], "{"), strings.Count(paths[j], "{")
		if ci != cj {
			return ci < cj
		}
		return paths[i] < paths[j]
	})
	c := &contract{raw: raw, doc: doc}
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
func closeObjectSchemas(spec map[string]interface{}) map[string]interface{} {
	var closeSchema func(interface{})
	closeSchema = func(node interface{}) {
		s, ok := node.(map[string]interface{})
		if !ok {
			return
		}
		if props, ok := s["properties"].(map[string]interface{}); ok {
			if _, set := s["additionalProperties"]; !set {
				s["additionalProperties"] = false
			}
			for _, child := range props {
				closeSchema(child)
			}
		}
		if additional, ok := s["additionalProperties"].(map[string]interface{}); ok {
			closeSchema(additional)
		}
		closeSchema(s["items"])
		for _, key := range []string{"allOf", "oneOf", "anyOf"} {
			if parts, ok := s[key].([]interface{}); ok {
				for _, part := range parts {
					closeSchema(part)
				}
			}
		}
	}
	if components, ok := spec["components"].(map[string]interface{}); ok {
		if schemas, ok := components["schemas"].(map[string]interface{}); ok {
			for _, schema := range schemas {
				closeSchema(schema)
			}
		}
	}
	for _, item := range spec["paths"].(map[string]interface{}) {
		for _, method := range httpMethods {
			op, ok := item.(map[string]interface{})[method].(map[string]interface{})
			if !ok {
				continue
			}
			if params, ok := op["parameters"].([]interface{}); ok {
				for _, p := range params {
					closeSchema(p.(map[string]interface{})["schema"])
				}
			}
			bodies := []interface{}{op["requestBody"]}
			if responses, ok := op["responses"].(map[string]interface{}); ok {
				for _, r := range responses {
					bodies = append(bodies, r)
				}
			}
			for _, body := range bodies {
				b, _ := body.(map[string]interface{})
				content, _ := b["content"].(map[string]interface{})
				for _, media := range content {
					closeSchema(media.(map[string]interface{})["schema"])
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
				if seg == "{"+n[1]+"}" {
					params[n[1]], _ = url.PathUnescape(values[i])
				}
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

	httpReq, err := c.httpRequest(req)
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

func (c *contract) httpRequest(req capturedRequest) (*http.Request, error) {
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
	httpReq, _ := http.NewRequest(method, "https://memory.neo4jlabs.com"+template, http.NoBody)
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
		var out []string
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
	if err != nil {
		t.Fatalf("fixture for %s: %v", operation, err)
	}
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
	if err != nil {
		t.Fatal(err)
	}
	var manifest map[string]map[string]string
	if err := json.Unmarshal(data, &manifest); err != nil {
		t.Fatal(err)
	}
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
		if data, _ := io.ReadAll(r.Body); len(data) > 0 {
			var body interface{}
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
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusNotFound)
			_, _ = w.Write([]byte(`{"error":"no fixture"}`))
			return
		}
		if string(f.Body) == "null" {
			w.WriteHeader(f.Status)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(f.Status)
		_, _ = w.Write(f.Body)
	}))
	t.Cleanup(stub.Close)
	return stub
}

func (s *contractStub) captured() []capturedRequest {
	s.mu.Lock()
	defer s.mu.Unlock()
	return append([]capturedRequest(nil), s.requests...)
}
