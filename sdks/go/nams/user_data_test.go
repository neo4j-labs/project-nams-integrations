package nams_test

import (
	"context"
	"encoding/json"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

// User data crosses the REST transport with its keys as written, in both
// directions: metadata, Cypher params and rows, and tool-call arguments and
// result, which REST sends as their JSON text.

var (
	userMetadata     = nams.Metadata{"source_app": "web", "traceId": "t-1"}
	userMetadataBody = map[string]any{"source_app": "web", "traceId": "t-1"}
)

func mustJSON(t *testing.T, v any) string {
	t.Helper()
	b, err := json.Marshal(v)
	require.NoError(t, err)
	return string(b)
}

func TestUserDataKeepsItsKeys(t *testing.T) {
	cypherParams := map[string]any{"user_id": "alice", "nested": map[string]any{"inner_key": float64(1)}}
	toolArguments := map[string]any{"city_name": "Zermatt", "maxResults": float64(3), "filter": "stars>=4"}
	toolResult := map[string]any{"hotel_count": float64(3)}
	cases := map[string]struct {
		reply reply
		call  func(context.Context, *nams.Client) (any, error)
		// sent holds fields of the request body, as the caller wrote them.
		sent map[string]any
		// read returns the user data of the result, which must equal want.
		read func(t *testing.T, result any) any
		want any
	}{
		"message metadata": {
			reply: reply{status: 201, body: mustJSON(t, map[string]any{
				"id": "m1", "conversationId": "c1", "role": "user", "content": "x", "metadata": userMetadata,
			})},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.AddMessage(ctx, "c1", nams.RoleUser, "x", nams.WithMetadata(userMetadata))
			},
			sent: map[string]any{"metadata": userMetadataBody},
			read: func(t *testing.T, r any) any { return as[*nams.Message](t, r).Metadata },
			want: userMetadata,
		},
		"metadata of a new conversation": {
			reply: reply{status: 201, body: mustJSON(t, map[string]any{
				"id": "c1", "userId": "alice", "workspaceId": "ws", "metadata": userMetadata,
			})},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.CreateConversation(ctx, nams.CreateConversationParams{UserID: "alice", Metadata: userMetadata})
			},
			sent: map[string]any{"metadata": userMetadataBody},
			read: func(t *testing.T, r any) any { return as[*nams.Conversation](t, r).Metadata },
			want: userMetadata,
		},
		"metadata of a listed conversation": {
			reply: reply{status: 200, body: mustJSON(t, map[string]any{
				"conversations": []any{map[string]any{"id": "c1", "userId": "alice", "metadata": userMetadata}},
			})},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.ListConversations(ctx, 10)
			},
			read: func(t *testing.T, r any) any {
				listed := as[*nams.ConversationPage](t, r).Conversations
				require.Len(t, listed, 1)
				return listed[0].Metadata
			},
			want: userMetadata,
		},
		"Cypher params and rows": {
			reply: reply{status: 200, body: `{"columns":["entityName","entity_type"],"rows":[{"entityName":"Alice","entity_type":"PERSON"}],"stats":{}}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.Query.Cypher(ctx, nams.CypherInput{
					Cypher: "MATCH (e {userId: $user_id}) RETURN e.name AS entityName",
					Params: cypherParams,
				})
			},
			sent: map[string]any{"params": cypherParams},
			read: func(t *testing.T, r any) any {
				res := as[*nams.CypherResult](t, r)
				return []any{res.Columns, res.Rows}
			},
			want: []any{
				[]string{"entityName", "entity_type"},
				[]map[string]any{{"entityName": "Alice", "entity_type": "PERSON"}},
			},
		},
		"tool-call arguments and result": {
			reply: reply{status: 201, body: `{"id":"t1","stepId":"s1","toolName":"search","status":"success"}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.Reasoning.RecordToolCall(ctx, "s1", "search", toolArguments, nams.WithResult(toolResult))
			},
			sent: map[string]any{"input": `{"city_name":"Zermatt","filter":"stars>=4","maxResults":3}`, "output": `{"hotel_count":3}`},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, nil, tc.reply)

			result, err := tc.call(context.Background(), c)

			require.NoError(t, err)
			if tc.sent != nil {
				var body map[string]any
				require.NoError(t, json.Unmarshal(stub.last(t).body, &body))
				for field, want := range tc.sent {
					assert.Equal(t, want, body[field], field)
				}
			}
			if tc.read != nil {
				assert.Equal(t, tc.want, tc.read(t, result))
			}
		})
	}
}
