package nams

import (
	"bytes"
	"context"
	"encoding/json"
	"regexp"
	"slices"
	"strings"
	"time"
)

// Transport is the wire-protocol abstraction used by the Client.
//
// Two implementations ship in-box:
//
//   - bridgeTransport speaks the TCK bridge protocol
//     (POST {endpoint}/{snake_case_method}, snake_case JSON).
//   - restTransport speaks the hosted REST API at
//     https://memory.neo4jlabs.com/v1, with the fields of each route mapped
//     by name.
//
// Users may also supply a custom Transport via WithTransport for testing or
// for adapting to a different backend.
type Transport interface {
	Call(ctx context.Context, method string, params map[string]any, result any) error
	Connect(ctx context.Context) error
	Close(ctx context.Context) error
}

// TokenProvider returns a fresh bearer token. Used for OAuth refresh flows.
type TokenProvider func(ctx context.Context) (string, error)

// TransportMode picks between bridge / rest. Default is "auto", which picks
// REST when the endpoint contains a /v1 path component.
type TransportMode string

// The transport modes.
const (
	TransportAuto   TransportMode = "auto"
	TransportBridge TransportMode = "bridge"
	TransportREST   TransportMode = "rest"
)

func newTransport(cfg config) Transport {
	timeout := cfg.timeout
	if timeout == 0 {
		timeout = 30 * time.Second
	}
	mode := cfg.transportMode
	if mode == "" || mode == TransportAuto {
		if isRestEndpoint(cfg.endpoint) {
			mode = TransportREST
		} else {
			mode = TransportBridge
		}
	}
	switch mode {
	case TransportREST:
		return newRestTransport(cfg, timeout)
	default:
		return newBridgeTransport(cfg, timeout)
	}
}

// versionSegment is a path segment that names an API version, such as v1.
var versionSegment = regexp.MustCompile(`^v[0-9]+$`)

func isRestEndpoint(endpoint string) bool {
	return slices.ContainsFunc(strings.Split(endpoint, "/"), versionSegment.MatchString)
}

// decodePage decodes the result of a list method: the REST route answers with
// the page object, the bridge transport with the list alone, which is decoded
// into items.
func decodePage(raw json.RawMessage, items, page any) error {
	trimmed := bytes.TrimSpace(raw)
	if len(trimmed) == 0 {
		return nil
	}
	if trimmed[0] == '[' {
		return json.Unmarshal(trimmed, items)
	}
	return json.Unmarshal(trimmed, page)
}
