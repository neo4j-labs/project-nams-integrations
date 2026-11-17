package nams

import (
	"context"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

func TestRestRouteTable(t *testing.T) {
	required := []string{
		"setup", "teardown", "clear_all_data",
		"add_message", "get_conversation", "search_messages", "list_sessions",
		"clear_session", "add_entity", "search_entities", "record_tool_call",

		// Volume 5 / Platinum
		"create_conversation", "list_conversations", "get_conversation_metadata",
		"delete_conversation", "get_context", "bulk_add_messages",
		"get_observations", "get_reflections",
		"list_entities", "get_entity", "update_entity", "delete_entity",
		"set_entity_feedback", "get_entity_history", "merge_entities", "get_entity_graph",
		"explain_step", "get_trace_by_conversation", "get_entity_provenance",
		"record_step", "list_steps", "cypher_query",
		"list_api_keys", "create_api_key", "revoke_api_key",
		"reveal_api_key", "refresh_access_token",
	}
	for _, m := range required {
		assert.Contains(t, restRoutes, m)
	}

	assert.Same(t, noopRoute, restRoutes["setup"])
	assert.Same(t, noopRoute, restRoutes["teardown"])

	for _, m := range []string{
		"add_preference", "add_fact", "search_preferences", "get_entity_by_name",
		"get_related_entities", "add_relationship", "merge_duplicate_entities",
		"start_trace", "add_step", "complete_trace", "get_trace_with_steps",
		"list_traces", "get_tool_stats", "get_similar_traces", "delete_message",
	} {
		assert.Samef(t, unsupportedRoute, restRoutes[m], "%s should be unsupportedRoute", m)
	}
}

func TestRestTransportRefusesAMethodItHasNoRouteFor(t *testing.T) {
	rt, ok := newRestTransport(Config{Endpoint: "https://example.com/v1", APIKey: "k"}, 0).(*restTransport)
	require.True(t, ok)

	err := rt.Call(context.Background(), "not_a_real_method", nil, nil)

	var nse *NotSupportedError
	require.ErrorAs(t, err, &nse)
	assert.EqualError(t, err, `method "not_a_real_method" is not supported by RestTransport`)
}

func TestNewTransportPicksTheTransport(t *testing.T) {
	cases := map[string]struct {
		cfg  Config
		want Transport
	}{
		"REST for an endpoint with /v1": {
			cfg:  Config{Endpoint: "https://memory.neo4jlabs.com/v1"},
			want: &restTransport{},
		},
		"the bridge for localhost": {
			cfg:  Config{Endpoint: "http://localhost:3001"},
			want: &bridgeTransport{},
		},
		"the bridge when the mode says so": {
			cfg:  Config{Endpoint: "https://memory.neo4jlabs.com/v1", TransportMode: TransportBridge},
			want: &bridgeTransport{},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			assert.IsType(t, tc.want, newTransport(tc.cfg))
		})
	}
}
