package nams_test

import (
	"context"
	"net/http/httptest"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

// NAMS stores conversation and message metadata as strings only. The TCK
// reference bridge also sends other values, such as a search's similarity.

const typedMetadata = `{"text":"x","similarity":0.87,"active":true,"nested":{"a":1}}`

var metadataAsText = nams.Metadata{"text": "x", "similarity": "0.87", "active": "true", "nested": `{"a":1}`}

func newBridgeStubClient(t *testing.T, replies ...reply) *nams.Client {
	t.Helper()
	srv := httptest.NewServer(&restStub{replies: replies})
	t.Cleanup(srv.Close)
	c, err := nams.New(nams.WithEndpoint(srv.URL))
	require.NoError(t, err)
	return c
}

func TestMetadataThatIsNotAStringIsReadAsItsJSONText(t *testing.T) {
	cases := map[string]struct {
		body string
		read func(context.Context, *nams.Client) (nams.Metadata, error)
	}{
		"search results": {
			body: `[{"id":"m1","role":"user","content":"hi","metadata":` + typedMetadata + `}]`,
			read: func(ctx context.Context, c *nams.Client) (nams.Metadata, error) {
				found, err := c.ShortTerm.SearchMessages(ctx, "hi")
				if err != nil {
					return nil, err
				}
				require.Len(t, found, 1)
				return found[0].Metadata, nil
			},
		},
		"a conversation": {
			body: `{"id":"c1","session_id":"s1","messages":[],"metadata":` + typedMetadata + `}`,
			read: func(ctx context.Context, c *nams.Client) (nams.Metadata, error) {
				conv, err := c.ShortTerm.GetConversation(ctx, "s1")
				if err != nil {
					return nil, err
				}
				return conv.Metadata, nil
			},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c := newBridgeStubClient(t, reply{status: 200, body: tc.body})

			got, err := tc.read(context.Background(), c)

			require.NoError(t, err)
			assert.Equal(t, metadataAsText, got)
		})
	}
}
