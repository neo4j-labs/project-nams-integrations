package nams

import (
	"bytes"
	"cmp"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"slices"
	"strconv"
	"strings"
	"time"
)

// restTransport speaks the hosted Neo4j Agent Memory REST API at
// https://memory.neo4jlabs.com/v1.
//
// It maps the bridge-style Call(method, params) calls to REST endpoints
// through the request and result mapping of each route (rest_routes.go).
// Methods that have no REST equivalent return *NotSupportedError.
type restTransport struct {
	// baseURL is the validated endpoint, parsed once at construction. Every
	// request URL is built by cloning this and only setting Path / RawQuery
	// on the clone — Scheme and Host are never derived from caller-supplied
	// data, only from the configured (and validated) endpoint. nil iff
	// invalidErr is set.
	baseURL       *url.URL
	apiKey        string
	tokenProvider TokenProvider
	headers       map[string]string
	workspaceID   string
	httpClient    *http.Client
	// invalidErr holds the validation error (if any) from
	// validateRestEndpoint so we can surface it on the first Call rather
	// than panicking at construction time.
	invalidErr   error
	maxRetries   int
	maxRetryWait time.Duration
}

// endpointString returns the configured endpoint for use in error messages.
// Safe when baseURL is nil (construction-time validation failed).
func (t *restTransport) endpointString() string {
	if t.baseURL == nil {
		return ""
	}
	return t.baseURL.String()
}

// validateRestEndpoint enforces that the configured endpoint is an absolute
// http(s) URL with no embedded user-info, query, or fragment. Returns the
// parsed *url.URL so callers can clone it for each request without ever
// re-parsing untrusted bytes. Path params supplied by the caller are escaped
// via url.PathEscape later; this gate ensures the request's Scheme + Host
// are always anchored to a known base.
func validateRestEndpoint(endpoint string) (*url.URL, error) {
	if endpoint == "" {
		return nil, errors.New("rest endpoint is empty")
	}
	u, err := url.Parse(endpoint)
	if err != nil {
		return nil, fmt.Errorf("rest endpoint is not a valid URL: %w", err)
	}
	if u.Scheme != "http" && u.Scheme != "https" {
		return nil, fmt.Errorf("rest endpoint must use http(s): got %q", u.Scheme)
	}
	if u.Host == "" {
		return nil, errors.New("rest endpoint must include a host")
	}
	if u.User != nil || u.RawQuery != "" || u.Fragment != "" {
		return nil, errors.New("rest endpoint must not include user-info, query, or fragment")
	}
	u.Path = strings.TrimRight(u.Path, "/")
	return u, nil
}

// resolveWorkspaceID returns the workspace of WithWorkspaceID, else of
// MEMORY_WORKSPACE_ID.
func resolveWorkspaceID(cfg config) string {
	if cfg.workspaceID != nil {
		return *cfg.workspaceID
	}
	return os.Getenv("MEMORY_WORKSPACE_ID")
}

func newRestTransport(cfg config, timeout time.Duration) *restTransport {
	// Validate at construction time. Errors here surface through the first
	// Call invocation as ConnectionError, matching the existing pattern.
	baseURL, err := validateRestEndpoint(cfg.endpoint)
	if err != nil {
		// Defer the error until first Call so New() stays infallible.
		return &restTransport{
			invalidErr: err,
			httpClient: &http.Client{Timeout: timeout},
		}
	}
	return &restTransport{
		baseURL:       baseURL,
		apiKey:        cfg.apiKey,
		tokenProvider: cfg.tokenProvider,
		headers:       cfg.headers,
		workspaceID:   resolveWorkspaceID(cfg),
		httpClient:    &http.Client{Timeout: timeout},
		maxRetries:    cfg.maxRetries,
		maxRetryWait:  cfg.maxRetryWait,
	}
}

func (t *restTransport) Connect(ctx context.Context) error {
	if t.invalidErr != nil {
		return &ConnectionError{MemoryError{Message: t.invalidErr.Error(), Cause: t.invalidErr}}
	}
	connectURL := *t.baseURL
	connectURL.Path = connectURL.Path + "/conversations"
	connectURL.RawQuery = "limit=1"
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, connectURL.String(), nil)
	if err != nil {
		return &ConnectionError{MemoryError{Message: "failed to create request", Cause: err}}
	}
	if err := t.applyHeaders(ctx, req, false); err != nil {
		return err
	}
	t.nameWorkspace(req)
	resp, err := t.httpClient.Do(req)
	if err != nil {
		return &ConnectionError{MemoryError{Message: fmt.Sprintf("connect to %s failed", t.endpointString()), Cause: err}}
	}
	defer resp.Body.Close()
	if resp.StatusCode == 401 || resp.StatusCode == 403 {
		return &AuthenticationError{
			MemoryError: MemoryError{Message: fmt.Sprintf("auth failed: %d", resp.StatusCode)},
			StatusCode:  resp.StatusCode,
		}
	}
	if resp.StatusCode == 400 {
		respBody, err := io.ReadAll(resp.Body)
		if err != nil {
			return &MemoryError{Message: "failed to read response", Cause: err}
		}
		return statusFailure("connect", resp, respBody)
	}
	if resp.StatusCode >= 500 {
		return &ConnectionError{MemoryError{Message: fmt.Sprintf("server error: %d", resp.StatusCode)}}
	}
	return nil
}

func (*restTransport) Close(context.Context) error { return nil }

func (t *restTransport) Call(ctx context.Context, method string, params map[string]any, result any) error {
	if t.invalidErr != nil {
		return &ConnectionError{MemoryError{Message: t.invalidErr.Error(), Cause: t.invalidErr}}
	}

	route, ok := restRoutes[method]
	if !ok {
		return &NotSupportedError{MemoryError{Message: fmt.Sprintf("method %q is not supported by RestTransport", method)}}
	}
	if route == noopRoute {
		return nil
	}
	if route == unsupportedRoute {
		return &NotSupportedError{MemoryError{Message: fmt.Sprintf("method %q has no equivalent in the hosted REST API", method)}}
	}
	if param, missing := route.scoped(params).missingParam(params); missing {
		return &ValidationError{MemoryError{Message: fmt.Sprintf("method %q needs %q on the REST transport: NAMS requires it", method, param)}}
	}
	if route.invalid != nil {
		if needs := route.invalid(params); needs != "" {
			return &ValidationError{MemoryError{Message: fmt.Sprintf("method %q needs %s on the REST transport: NAMS requires it", method, needs)}}
		}
	}
	if route.followedBy == nil {
		return t.send(ctx, method, route, params, result)
	}

	var first map[string]any
	if err := t.send(ctx, method, route, params, &first); err != nil {
		return err
	}
	next, nextParams, ok := route.followedBy(params, first)
	if ok {
		return t.Call(ctx, next, nextParams, result)
	}
	if result == nil {
		return nil
	}
	buf, err := json.Marshal(first)
	if err != nil {
		return &MemoryError{Message: "failed to re-marshal response", Cause: err}
	}
	if err := json.Unmarshal(buf, result); err != nil {
		return &MemoryError{Message: "failed to decode shaped response", Cause: err}
	}
	return nil
}

// send sends one request of route, with its retries, and decodes the reply
// into result.
func (t *restTransport) send(ctx context.Context, method string, route *restRoute, params map[string]any, result any) error {

	route = route.scoped(params)
	path := route.path
	for param := range route.pathParams {
		v, ok := params[param]
		if !ok || v == nil || v == "" {
			return &TransportError{
				MemoryError: MemoryError{Message: fmt.Sprintf("missing path param %q for method %q", param, method)},
				StatusCode:  400,
			}
		}
		placeholder, _ := route.pathParams.entry(param)
		path = strings.ReplaceAll(path, "{"+placeholder+"}", url.PathEscape(fmt.Sprintf("%v", v)))
	}

	q := url.Values{}
	for name, v := range send(params, route.query) {
		q.Set(name, fmt.Sprintf("%v", v))
	}

	var payload []byte
	if route.body != nil {
		buf, err := json.Marshal(send(params, route.body))
		if err != nil {
			return &MemoryError{Message: "failed to marshal body", Cause: err}
		}
		payload = buf
	}

	// Build the request URL by cloning the validated base URL and only
	// setting Path / RawQuery on the clone. Scheme + Host therefore always
	// come from the endpoint vetted by validateRestEndpoint at construction
	// — they are never reassembled from caller-supplied bytes. The path
	// comes from a static route table with path params escaped via
	// url.PathEscape above.
	reqURL := *t.baseURL
	reqURL.Path = reqURL.Path + path
	if len(q) > 0 {
		reqURL.RawQuery = q.Encode()
	}
	for retries := 0; ; retries++ {
		err := t.attempt(ctx, method, route, reqURL, payload, params, result)
		wait, again := retryWait(err, route.method, retries, t.maxRetries, t.maxRetryWait)
		if !again {
			if route.notFoundIsNil && isNotFound(err) {
				return nil
			}
			return err
		}
		timer := time.NewTimer(wait)
		select {
		case <-ctx.Done():
			timer.Stop()
			return ctx.Err()
		case <-timer.C:
		}
		// select picks at random when both are ready, as with a zero wait.
		if ctx.Err() != nil {
			return ctx.Err()
		}
	}
}

// attempt sends the request once and decodes the reply into result, or returns
// the typed failure.
func (t *restTransport) attempt(ctx context.Context, method string, route *restRoute, reqURL url.URL, payload []byte, params map[string]any, result any) error {
	var bodyReader io.Reader
	if payload != nil {
		bodyReader = bytes.NewReader(payload)
	}
	req, err := http.NewRequestWithContext(ctx, route.method, reqURL.String(), bodyReader)
	if err != nil {
		return &ConnectionError{MemoryError{Message: "failed to create request", Cause: err}}
	}
	if err := t.applyHeaders(ctx, req, route.body != nil); err != nil {
		return err
	}
	if !route.accountLevel {
		t.nameWorkspace(req)
	}

	resp, err := t.clientFor(route).Do(req)
	if err != nil {
		return &ConnectionError{MemoryError{Message: fmt.Sprintf("request to %s failed", reqURL.String()), Cause: err}}
	}
	defer resp.Body.Close()

	if resp.StatusCode == 204 {
		return nil
	}

	respBody, err := io.ReadAll(resp.Body)
	if err != nil {
		return &MemoryError{Message: "failed to read response", Cause: err}
	}

	if resp.StatusCode >= 400 {
		return statusFailure(method, resp, respBody)
	}

	if route.binary {
		bytesResult, ok := result.(*[]byte)
		if !ok {
			return &MemoryError{Message: fmt.Sprintf("method %q returns bytes, not %T", method, result)}
		}
		*bytesResult = respBody
		return nil
	}

	if result == nil || len(respBody) == 0 {
		return nil
	}

	var raw any
	if err := json.Unmarshal(respBody, &raw); err != nil {
		return &MemoryError{Message: "failed to decode response", Cause: err}
	}

	if route.result != nil {
		raw = route.result(raw, params)
	}

	// Re-marshal/unmarshal to convert into the typed struct the caller passed.
	buf, err := json.Marshal(raw)
	if err != nil {
		return &MemoryError{Message: "failed to re-marshal response", Cause: err}
	}
	if err := json.Unmarshal(buf, result); err != nil {
		return &MemoryError{Message: "failed to decode shaped response", Cause: err}
	}
	return nil
}

// statusFailure returns the typed error of a NAMS reply with a failure
// status.
func statusFailure(method string, resp *http.Response, respBody []byte) error {
	fields := readErrorBody(respBody)
	message := failedMessage(method, resp.StatusCode, fields.code, fields.said)
	if resp.StatusCode == 401 || resp.StatusCode == 403 {
		return &AuthenticationError{
			MemoryError: MemoryError{Message: message},
			StatusCode:  resp.StatusCode,
			Body:        parseBody(respBody),
		}
	}
	return &TransportError{
		MemoryError: MemoryError{Message: message},
		StatusCode:  resp.StatusCode,
		Code:        fields.code,
		Max:         wholeNumber(fields.max),
		RetryAfter:  retryAfterSeconds(resp.Header),
		Body:        parseBody(respBody),
	}
}

// clientFor returns the HTTP client for route: a copy with the route's
// minimum timeout when that is longer than the client timeout. A client
// timeout of zero or less is none.
func (t *restTransport) clientFor(route *restRoute) *http.Client {
	if t.httpClient.Timeout <= 0 || route.minTimeout <= t.httpClient.Timeout {
		return t.httpClient
	}
	longer := *t.httpClient
	longer.Timeout = route.minTimeout
	return &longer
}

// nameWorkspace sends the client's workspace with req, unless WithHeaders
// already names one.
func (t *restTransport) nameWorkspace(req *http.Request) {
	if t.workspaceID != "" && req.Header.Get("X-Workspace-Id") == "" {
		req.Header.Set("X-Workspace-Id", t.workspaceID)
	}
}

func (t *restTransport) applyHeaders(ctx context.Context, req *http.Request, hasBody bool) error {
	if hasBody {
		req.Header.Set("Content-Type", "application/json")
	}
	for k, v := range t.headers {
		req.Header.Set(k, v)
	}
	token := t.apiKey
	if t.tokenProvider != nil {
		fresh, err := t.tokenProvider(ctx)
		if err != nil {
			return &AuthenticationError{MemoryError: MemoryError{Message: "token provider failed", Cause: err}}
		}
		token = fresh
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	return nil
}

type errorBody struct {
	code, said string
	max        any
}

// readErrorBody reads the NAMS code and text of an error body: a code field
// wins over error, and message over error. A body that is not JSON, or names
// neither a code nor an error, has none.
func readErrorBody(body []byte) errorBody {
	var fields struct {
		Code    string `json:"code"`
		Error   string `json:"error"`
		Message string `json:"message"`
		Max     any    `json:"max"`
	}
	if json.Unmarshal(body, &fields) != nil || (fields.Code == "" && fields.Error == "") {
		return errorBody{}
	}
	return errorBody{
		code: cmp.Or(fields.Code, fields.Error),
		said: cmp.Or(fields.Message, fields.Error),
		max:  fields.Max,
	}
}

// failedMessage reads "<method> failed: HTTP <status>", then the code and the
// text where present, without repeating a text equal to the code.
func failedMessage(method string, status int, code, said string) string {
	message := fmt.Sprintf("%s failed: HTTP %d", method, status)
	if code != "" {
		message += ": " + code
	}
	if said != "" && said != code {
		message += ": " + said
	}
	return message
}

// wholeNumber returns v as an int when it is a JSON number, else 0.
func wholeNumber(v any) int {
	if f, ok := v.(float64); ok {
		return int(f)
	}
	return 0
}

// retryAfterSeconds reads a Retry-After header given in seconds. An HTTP date
// or a malformed value counts as no header.
func retryAfterSeconds(h http.Header) *time.Duration {
	value := strings.TrimSpace(h.Get("Retry-After"))
	if value == "" {
		return nil
	}
	seconds, err := strconv.ParseUint(value, 10, 32)
	if err != nil {
		return nil
	}
	wait := time.Duration(seconds) * time.Second
	return &wait
}

// parseBody returns a failure's body as parsed JSON, or as text when it is not JSON.
func parseBody(b []byte) any {
	var parsed any
	if json.Unmarshal(b, &parsed) == nil {
		return parsed
	}
	return string(b)
}

const (
	defaultMaxRetries   = 2
	defaultMaxRetryWait = 120 * time.Second
)

// refusals lists the codes NAMS refuses with before it acts, by status, so a
// request refused with one and a Retry-After is safe to send again.
var refusals = map[int][]string{
	409: {"database_busy"},
	429: {"rate_limited"},
	503: {"writes_paused", "user_partition_not_ready"},
}

// isNotFound reports whether err is NAMS's 404.
func isNotFound(err error) bool {
	var te *TransportError
	return errors.As(err, &te) && te.StatusCode == http.StatusNotFound
}

// retryWait returns how long to wait before sending again after err, and
// whether to send again at all. A refusal waits its Retry-After. A timeout or
// a dropped connection may have reached NAMS, so only a GET, PUT or DELETE is
// sent again, after 0.5s and then 1s.
func retryWait(err error, httpMethod string, retries, maxRetries int, maxRetryWait time.Duration) (time.Duration, bool) {
	if retries >= maxRetries {
		return 0, false
	}
	var ce *ConnectionError
	if errors.As(err, &ce) {
		return 500 * time.Millisecond << retries, httpMethod != http.MethodPost
	}
	var te *TransportError
	if !errors.As(err, &te) || te.RetryAfter == nil || !slices.Contains(refusals[te.StatusCode], te.Code) {
		return 0, false
	}
	if *te.RetryAfter > maxRetryWait {
		return 0, false
	}
	return *te.RetryAfter, true
}
