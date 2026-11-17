package nams_test

import (
	"context"
	"fmt"
	"net/http"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

// The REST transport against a local stub: the request each method sends,
// and how it reads the reply.

func TestEachMethodSendsItsRESTRequestAndReadsTheReply(t *testing.T) {
	cases := map[string]struct {
		reply  reply
		call   func(context.Context, *nams.Client) (any, error)
		method string
		path   string
		query  string
		// body is the JSON the request carries; "" is none.
		body  string
		check func(t *testing.T, result any)
	}{
		"CreateConversation": {
			reply: reply{status: 200, body: `{"id":"conv-1","userId":"alice","workspaceId":"ws","createdAt":"2026-05-07T00:00:00Z"}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.CreateConversation(ctx, nams.CreateConversationParams{
					UserID:   "alice",
					Metadata: map[string]any{"source": "test"},
				})
			},
			method: http.MethodPost,
			path:   "/v1/conversations",
			body:   `{"userId":"alice","metadata":{"source":"test"}}`,
			check: func(t *testing.T, result any) {
				assert.Equal(t, "conv-1", as[*nams.Conversation](t, result).ID)
			},
		},
		"GetContext puts the id in the path": {
			reply: reply{status: 200, body: `{"reflections":[{"id":"r","conversationId":"conv-42","content":"x","createdAt":"2026-05-07T00:00:00Z"}],"observations":[],"recentMessages":[]}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.GetContext(ctx, "conv-42")
			},
			method: http.MethodGet,
			path:   "/v1/conversations/conv-42/context",
			check: func(t *testing.T, result any) {
				assert.Len(t, as[*nams.ConversationContext](t, result).Reflections, 1)
			},
		},
		"ListConversations reads the list from its envelope": {
			reply: reply{status: 200, body: `{"conversations":[{"id":"c1","userId":"a","createdAt":"2026-05-07T00:00:00Z"},{"id":"c2","userId":"b","createdAt":"2026-05-07T00:00:00Z"}]}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.ListConversations(ctx, 10)
			},
			method: http.MethodGet,
			path:   "/v1/conversations",
			query:  "limit=10",
			check: func(t *testing.T, result any) {
				conversations := as[[]nams.Conversation](t, result)
				require.Len(t, conversations, 2)
				assert.Equal(t, "c1", conversations[0].ID)
			},
		},
		"GetConversation lists the messages in insertion order": {
			reply: reply{status: 200, body: `{"messages":[{"id":"m2","role":"assistant","content":"second"},{"id":"m1","role":"user","content":"first"}]}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.GetConversation(ctx, "conv-1")
			},
			method: http.MethodGet,
			path:   "/v1/conversations/conv-1/messages",
			check: func(t *testing.T, result any) {
				messages := as[*nams.Conversation](t, result).Messages
				require.Len(t, messages, 2)
				assert.Equal(t, []string{"first", "second"}, []string{messages[0].Content, messages[1].Content})
			},
		},
		"SearchMessages leaves out a threshold it was not given": {
			reply: reply{status: 200, body: `{"messages":[]}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.SearchMessages(ctx, "nobel", nams.WithSessionID("conv-1"))
			},
			method: http.MethodPost,
			path:   "/v1/conversations/conv-1/search",
			body:   `{"query":"nobel","limit":10}`,
		},
		"SetEntityFeedback": {
			reply: reply{status: 200, body: `{"id":"e1","updated":true}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.LongTerm.SetEntityFeedback(ctx, "e1", 0.95, true)
			},
			method: http.MethodPut,
			path:   "/v1/entities/e1/feedback",
			body:   `{"userScore":0.95,"confirmed":true}`,
			check: func(t *testing.T, result any) {
				assert.True(t, as[*nams.EntityFeedbackResult](t, result).Updated)
			},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, nil, tc.reply)

			result, err := tc.call(context.Background(), c)

			require.NoError(t, err)
			sent := stub.last(t)
			assert.Equal(t, tc.method, sent.method)
			assert.Equal(t, tc.path, sent.path)
			assert.Equal(t, tc.query, sent.rawQuery)
			assert.Equal(t, "Bearer nams_test_key", sent.header.Get("Authorization"))
			if tc.body == "" {
				assert.Empty(t, sent.body)
			} else {
				assert.JSONEq(t, tc.body, string(sent.body))
			}
			if tc.check != nil {
				tc.check(t, result)
			}
		})
	}
}

func TestAMethodWithNoRESTRouteIsNotSupported(t *testing.T) {
	c, err := nams.New(nams.WithEndpoint("https://example.com/v1"), nams.WithAPIKey("k"))
	require.NoError(t, err)

	_, err = c.LongTerm.AddPreference(context.Background(), "style", "concise")

	var nse *nams.NotSupportedError
	require.ErrorAs(t, err, &nse)
	assert.EqualError(t, err, `method "add_preference" has no equivalent in the hosted REST API`)
}

func TestATokenProviderIsAskedForEachRequest(t *testing.T) {
	calls := 0
	provider := func(context.Context) (string, error) {
		calls++
		return fmt.Sprintf("token-%d", calls), nil
	}
	c, stub := newRESTClient(t, []nams.Option{nams.WithTokenProvider(provider)}, noneListed)

	for range 2 {
		require.NoError(t, listConversations(context.Background(), c))
	}

	assert.Equal(t, 2, calls)
	var sent []string
	for _, r := range stub.received() {
		sent = append(sent, r.header.Get("Authorization"))
	}
	assert.Equal(t, []string{"Bearer token-1", "Bearer token-2"}, sent)
}
