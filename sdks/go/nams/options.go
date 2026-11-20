package nams

import (
	"maps"
	"time"
)

// config holds what the options set for a Client.
type config struct {
	endpoint        string
	apiKey          string
	tokenProvider   TokenProvider
	transportMode   TransportMode
	headers         map[string]string
	workspaceID     *string
	timeout         time.Duration
	maxRetries      int
	maxRetryWait    time.Duration
	customTransport Transport
}

// Option configures a Client.
type Option func(*config)

// WithEndpoint sets the base URL: a bridge endpoint, or `https://.../v1` for
// REST.
func WithEndpoint(u string) Option {
	return func(c *config) { c.endpoint = u }
}

// WithAPIKey sets the key sent as a Bearer token.
func WithAPIKey(key string) Option {
	return func(c *config) { c.apiKey = key }
}

// WithTokenProvider supplies a callback that returns a fresh access token for
// each request, for OAuth refresh-token flows. It overrides WithAPIKey.
func WithTokenProvider(p TokenProvider) Option {
	return func(c *config) { c.tokenProvider = p }
}

// WithTimeout sets the HTTP request timeout. The default is 30s.
func WithTimeout(d time.Duration) Option {
	return func(c *config) { c.timeout = d }
}

// WithMaxRetries bounds how many times the REST transport sends a request
// again after NAMS refuses it before acting (with Retry-After), or after a
// GET, PUT or DELETE times out or loses its connection. The default is 2, and
// 0 turns retry off.
func WithMaxRetries(n int) Option {
	return func(c *config) { c.maxRetries = n }
}

// WithMaxRetryWait sets the longest Retry-After the REST transport waits for
// before sending again. A refusal asking for longer fails at once, with its
// RetryAfter set. The default is 120s.
func WithMaxRetryWait(d time.Duration) Option {
	return func(c *config) { c.maxRetryWait = d }
}

// WithTransportMode picks the transport. The default, TransportAuto, picks it
// from the endpoint.
func WithTransportMode(m TransportMode) Option {
	return func(c *config) { c.transportMode = m }
}

// WithHeaders adds headers to every outgoing request. The client keeps a copy
// of h.
func WithHeaders(h map[string]string) Option {
	h = maps.Clone(h)
	return func(c *config) { c.headers = h }
}

// WithWorkspaceID names the workspace that an account-wide (admin) API key
// acts on. The REST transport sends it as the X-Workspace-Id header on every
// request but those that act on the account: those of Client.Auth, and the
// Client.Workspace methods that create, list, join or leave a workspace; the
// bridge transport sends none. A workspace key needs none, and NAMS refuses another
// workspace with 403. Without this option the client reads
// MEMORY_WORKSPACE_ID. An X-Workspace-Id set by WithHeaders wins.
func WithWorkspaceID(id string) Option {
	return func(c *config) { c.workspaceID = &id }
}

// WithTransport supplies a Transport that replaces the one the endpoint picks.
func WithTransport(t Transport) Option {
	return func(c *config) { c.customTransport = t }
}
