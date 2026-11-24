package nams_test

import (
	"context"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

// The bridge protocol answers a list method with the list alone.
func TestBridgeListsReadTheBareList(t *testing.T) {
	tests := map[string]struct {
		reply string
		call  func(ctx context.Context, c *nams.Client) ([]string, error)
		want  []string
	}{
		"ListConversations": {
			reply: `[{"id":"c1","session_id":"c1","messages":[],"created_at":"2026-05-07T00:00:00Z"}]`,
			call: func(ctx context.Context, c *nams.Client) ([]string, error) {
				page, err := c.ShortTerm.ListConversations(ctx, 5)
				if err != nil {
					return nil, err
				}
				assert.Empty(t, page.NextCursor)
				return []string{page.Conversations[0].ID}, nil
			},
			want: []string{"c1"},
		},
		"ListEntities": {
			reply: `[{"id":"e1","name":"Alice","type":"PERSON","created_at":"2026-05-07T00:00:00Z"}]`,
			call: func(ctx context.Context, c *nams.Client) ([]string, error) {
				page, err := c.LongTerm.ListEntities(ctx, "", 5)
				if err != nil {
					return nil, err
				}
				assert.Empty(t, page.NextCursor)
				return []string{page.Entities[0].ID, page.Entities[0].Name}, nil
			},
			want: []string{"e1", "Alice"},
		},
		"ListTraces": {
			reply: `[{"id":"t1","session_id":"s1","task":"Find a hotel","steps":[],"started_at":"2026-05-07T00:00:00Z"}]`,
			call: func(ctx context.Context, c *nams.Client) ([]string, error) {
				page, err := c.Reasoning.ListTraces(ctx, nams.WithTracesLimit(5))
				if err != nil {
					return nil, err
				}
				assert.False(t, page.HasMore)
				return []string{page.Traces[0].ID, page.Traces[0].Task}, nil
			},
			want: []string{"t1", "Find a hotel"},
		},
		"GetRelatedEntities": {
			reply: `[{"id":"e2","name":"Acme","type":"ORGANIZATION","created_at":"2026-05-07T00:00:00Z"}]`,
			call: func(ctx context.Context, c *nams.Client) ([]string, error) {
				list, err := c.LongTerm.GetRelatedEntities(ctx, "e1")
				if err != nil {
					return nil, err
				}
				assert.False(t, list.Truncated)
				assert.Zero(t, list.Entities[0].Hops)
				return []string{list.Entities[0].ID, list.Entities[0].Name}, nil
			},
			want: []string{"e2", "Acme"},
		},
	}
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
				w.Header().Set("Content-Type", "application/json")
				_, err := w.Write([]byte(tt.reply))
				assert.NoError(t, err)
			}))
			t.Cleanup(srv.Close)
			c, err := nams.New(nams.WithEndpoint(srv.URL), nams.WithTransportMode(nams.TransportBridge))
			require.NoError(t, err)

			got, err := tt.call(context.Background(), c)

			require.NoError(t, err)
			assert.Equal(t, tt.want, got)
		})
	}
}
