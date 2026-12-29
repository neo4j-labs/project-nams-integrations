package nams_test

import (
	"context"
	"fmt"
	"math"
	"net/http"
	"net/url"
	"testing"
	"time"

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
					Metadata: nams.Metadata{"source": "test"},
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
				conversations := as[*nams.ConversationPage](t, result).Conversations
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
		"SearchMessages keeps the results at or above the threshold, and those without a score": {
			reply: reply{status: 200, body: `{"messages":[{"id":"m1","score":0.9},{"id":"m2","score":0.2},{"id":"m3","score":0.5},{"id":"m4"}]}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.SearchMessages(ctx, "nobel", nams.WithSessionID("conv-1"), nams.WithThreshold(0.5))
			},
			method: http.MethodPost,
			path:   "/v1/conversations/conv-1/search",
			body:   `{"query":"nobel","limit":10}`,
			check: func(t *testing.T, result any) {
				messages := as[[]nams.Message](t, result)
				ids := make([]string, 0, len(messages))
				for _, m := range messages {
					ids = append(ids, m.ID)
				}
				assert.Equal(t, []string{"m1", "m3", "m4"}, ids)
			},
		},
		"GetEntityByName returns the best of the matches": {
			reply: reply{status: 200, body: `{"entities":[{"id":"e1","name":"Acme Corp","type":"organization","matchKind":"name"},{"id":"e2","name":"ACME","type":"organization","matchKind":"alias"}]}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.LongTerm.GetEntityByName(ctx, "Acme Corporation")
			},
			method: http.MethodGet,
			path:   "/v1/entities/by-name",
			query:  "name=Acme+Corporation",
			check: func(t *testing.T, result any) {
				assert.Equal(t, "e1", as[*nams.BaseEntity](t, result).ID)
			},
		},
		"GetEntityByName returns nil when nothing matches": {
			reply: reply{status: 200, body: `{"entities":[]}`},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.LongTerm.GetEntityByName(ctx, "Nobody")
			},
			method: http.MethodGet,
			path:   "/v1/entities/by-name",
			query:  "name=Nobody",
			check: func(t *testing.T, result any) {
				assert.Nil(t, as[*nams.BaseEntity](t, result))
			},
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
		"Download returns the zip's bytes of the served version when none is given": {
			reply: reply{status: 200, body: "PK\x05\x06" + string(make([]byte, 18)) + "\xff", headers: map[string]string{"Content-Type": "application/zip"}},
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.Skills.Download(ctx, "sk-1")
			},
			method: http.MethodGet,
			path:   "/v1/skills/sk-1/download",
			check: func(t *testing.T, result any) {
				assert.Equal(t, append(append([]byte("PK\x05\x06"), make([]byte, 18)...), 0xff), as[[]byte](t, result))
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

func TestClearAllDataDeletesTheWorkspacesMemory(t *testing.T) {
	incomplete := reply{status: 200, body: `{"status":"incomplete","deleted":{"conversations":1}}`}
	deleted := reply{status: 200, body: `{"status":"deleted","deleted":{"conversations":0}}`}
	slowlyDeleted := deleted
	slowlyDeleted.delay = 300 * time.Millisecond
	cases := map[string]struct {
		opts    []nams.Option
		replies []reply
		sent    int
	}{
		"again while NAMS answers incomplete": {
			replies: []reply{incomplete, incomplete, deleted},
			sent:    3,
		},
		"waiting longer than the client timeout": {
			opts:    []nams.Option{nams.WithTimeout(100 * time.Millisecond), nams.WithMaxRetries(0)},
			replies: []reply{slowlyDeleted},
			sent:    1,
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, tc.opts, tc.replies...)

			require.NoError(t, c.ClearAllData(context.Background()))

			requests := stub.received()
			require.Len(t, requests, tc.sent)
			for _, sent := range requests {
				assert.Equal(t, http.MethodDelete+" /v1/memory/all", sent.method+" "+sent.path)
				assert.Empty(t, sent.body)
			}
		})
	}
}

func TestAddEntityReportsHowNAMSResolvedTheName(t *testing.T) {
	confidence := 0.93
	merged := reply{status: 200, body: `{"id":"e1","resolution":"merged","merged_into":"e1","confidence":0.93}`}
	cases := map[string]struct {
		replies []reply
		// paths are the requests that AddEntity sends.
		paths []string
		want  nams.BaseEntity
	}{
		"a merged answer returns the existing entity": {
			replies: []reply{merged, {status: 200, body: `{"id":"e1","name":"Alice","type":"person","description":"A traveller"}`}},
			paths:   []string{"POST /v1/entities", "GET /v1/entities/e1"},
			want: nams.BaseEntity{ID: "e1", Name: "Alice", Type: "person", Description: "A traveller",
				Resolution: &nams.EntityResolution{Outcome: "merged", MergedInto: "e1", Confidence: &confidence}},
		},
		"a merged answer whose entity is gone returns what was sent": {
			replies: []reply{merged, {status: 404, body: `{"error":"entity not found"}`}},
			paths:   []string{"POST /v1/entities", "GET /v1/entities/e1"},
			want: nams.BaseEntity{ID: "e1", Name: "Alice Smith", Type: "PERSON",
				Resolution: &nams.EntityResolution{Outcome: "merged", MergedInto: "e1", Confidence: &confidence}},
		},
		"a created answer has no resolution": {
			replies: []reply{{status: 201, body: `{"id":"e2","name":"Alice Smith","type":"PERSON","resolution":"review_pending","duplicate_of":"e1"}`}},
			paths:   []string{"POST /v1/entities"},
			want:    nams.BaseEntity{ID: "e2", Name: "Alice Smith", Type: "PERSON"},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, nil, tc.replies...)

			e, err := c.LongTerm.AddEntity(context.Background(), "Alice Smith", "PERSON")

			require.NoError(t, err)
			assert.Equal(t, tc.want, *e)
			sent := make([]string, 0, len(tc.paths))
			for _, r := range stub.received() {
				sent = append(sent, r.method+" "+r.path)
			}
			assert.Equal(t, tc.paths, sent)
		})
	}
}

func TestAddEntityFailsWhenTheMergedEntityCannotBeRead(t *testing.T) {
	c, _ := newRESTClient(t, []nams.Option{nams.WithMaxRetries(0)},
		reply{status: 200, body: `{"id":"e1","resolution":"merged","merged_into":"e1"}`},
		reply{status: 500, body: `{"error":"internal"}`})

	_, err := c.LongTerm.AddEntity(context.Background(), "Alice Smith", "PERSON")

	var te *nams.TransportError
	require.ErrorAs(t, err, &te)
	assert.Equal(t, 500, te.StatusCode)
}

func TestGetTraceWithStepsReadsATraceNAMSDoesNotFindAsNil(t *testing.T) {
	cases := map[string]struct {
		reply   reply
		wantErr error
	}{
		"a 404 is no trace": {
			reply: reply{status: 404, body: `{"error":"trace not found"}`},
		},
		"any other failure fails": {
			reply:   reply{status: 424, body: `{"error":"external_database_error"}`},
			wantErr: nams.ErrExternalDatabase,
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, _ := newRESTClient(t, nil, tc.reply)

			trace, err := c.Reasoning.GetTraceWithSteps(context.Background(), "trace-1")

			assert.Nil(t, trace)
			if tc.wantErr == nil {
				require.NoError(t, err)
			} else {
				require.ErrorIs(t, err, tc.wantErr)
			}
		})
	}
}

func TestMergeDuplicateEntitiesFailsWithThePUTsErrorAndUndoesNothing(t *testing.T) {
	c, stub := newRESTClient(t, []nams.Option{nams.WithMaxRetries(0)},
		reply{status: 200, body: `{"status":"merged","sourceId":"e2","targetId":"e1","entity":{"id":"e1","name":"Alice","type":"PERSON"}}`},
		reply{status: 424, body: `{"error":"external_db_error"}`})

	_, err := c.LongTerm.MergeDuplicateEntities(context.Background(), "e2", "e1", nams.WithCanonicalName("Alice Smith"))

	require.ErrorIs(t, err, nams.ErrExternalDatabase)
	var te *nams.TransportError
	require.ErrorAs(t, err, &te)
	assert.Equal(t, "external_db_error", te.Code)
	sent := make([]string, 0, 2)
	for _, r := range stub.received() {
		sent = append(sent, r.method+" "+r.path)
	}
	assert.Equal(t, []string{"POST /v1/entities/e2/merge", "PUT /v1/entities/e1"}, sent)
}

func TestMergeDuplicateEntitiesSendsTheCanonicalNameOnTheBridge(t *testing.T) {
	c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(nams.TransportBridge)},
		reply{status: 200, body: `{"id":"e1","name":"Alice Smith","type":"PERSON"}`})

	e, err := c.LongTerm.MergeDuplicateEntities(context.Background(), "e2", "e1", nams.WithCanonicalName("Alice Smith"))

	require.NoError(t, err)
	assert.Equal(t, "Alice Smith", e.Name)
	sent := stub.received()
	require.Len(t, sent, 1)
	assert.Equal(t, "/v1/merge_duplicate_entities", sent[0].path)
	assert.JSONEq(t, `{"source_id":"e2","target_id":"e1","canonical_name":"Alice Smith"}`, string(sent[0].body))
}

func TestGetRelatedEntitiesRefusesADepthThatNAMSDoesNotWalk(t *testing.T) {
	for _, depth := range []int{0, 4, -1} {
		t.Run(fmt.Sprint(depth), func(t *testing.T) {
			c, stub := newRESTClient(t, nil, reply{status: 200, body: `{"entities":[]}`})

			_, err := c.LongTerm.GetRelatedEntities(context.Background(), "e1", nams.WithDepth(depth))

			var invalid *nams.ValidationError
			require.ErrorAs(t, err, &invalid)
			require.EqualError(t, err, `method "get_related_entities" needs "depth" from 1 to 3 on the REST transport: NAMS requires it`)
			assert.Zero(t, stub.count())
		})
	}
}

func TestExpandGraphRefusesADepthThatNAMSDoesNotWalk(t *testing.T) {
	for _, depth := range []int{0, 4, -1} {
		t.Run(fmt.Sprint(depth), func(t *testing.T) {
			c, stub := newRESTClient(t, nil, reply{status: 200, body: `{"nodes":[],"edges":[]}`})

			_, err := c.LongTerm.ExpandGraph(context.Background(), "n1", nil, nams.WithDepth(depth))

			var invalid *nams.ValidationError
			require.ErrorAs(t, err, &invalid)
			require.EqualError(t, err, `method "expand_graph" needs "depth" from 1 to 3 on the REST transport: NAMS requires it`)
			assert.Zero(t, stub.count())
		})
	}
}

func TestExpandGraphSendsNoDepthWhenNoneIsGiven(t *testing.T) {
	c, stub := newRESTClient(t, nil, reply{status: 200, body: `{"nodes":[],"edges":[],"truncated":{"nodeId":"n1","shown":0,"total":0}}`})

	graph, err := c.LongTerm.ExpandGraph(context.Background(), "n1", nil)

	require.NoError(t, err)
	assert.JSONEq(t, `{"nodeId":"n1","loadedIds":[]}`, string(stub.last(t).body))
	assert.Equal(t, &nams.ExpandedGraph{Nodes: []nams.ExpandedNode{}, Edges: []nams.ExpandedEdge{}}, graph)
}

func TestGetRelatedEntitiesFailsWithTheNotFoundOfNAMS(t *testing.T) {
	c, _ := newRESTClient(t, nil, reply{status: 404, body: `{"error":"entity not found"}`})

	_, err := c.LongTerm.GetRelatedEntities(context.Background(), "e1", nams.WithUserID("alice"))

	var transport *nams.TransportError
	require.ErrorAs(t, err, &transport)
	assert.Equal(t, []any{404, "entity not found"}, []any{transport.StatusCode, transport.Code})
}

func TestGetRelatedEntitiesSendsTheDepthAsItIsOnTheBridge(t *testing.T) {
	c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(nams.TransportBridge)}, reply{status: 200, body: `[]`})

	_, err := c.LongTerm.GetRelatedEntities(context.Background(), "e1", nams.WithRelType("WORKS_AT"), nams.WithDepth(5))

	require.NoError(t, err)
	sent := stub.last(t)
	assert.Equal(t, "/v1/get_related_entities", sent.path)
	assert.JSONEq(t, `{"entity_id":"e1","relationship_type":"WORKS_AT","depth":5}`, string(sent.body))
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
	received := stub.received()
	sent := make([]string, 0, len(received))
	for _, r := range received {
		sent = append(sent, r.header.Get("Authorization"))
	}
	assert.Equal(t, []string{"Bearer token-1", "Bearer token-2"}, sent)
}

func TestTimestampsAreTimes(t *testing.T) {
	updated := time.Date(2026, 8, 26, 9, 16, 0, 0, time.UTC)
	onlyKey := func(t *testing.T, r any) nams.APIKey {
		keys := as[[]nams.APIKey](t, r)
		require.Len(t, keys, 1)
		return keys[0]
	}
	when := func(ft *nams.FlexTime) time.Time {
		if ft == nil {
			return time.Time{}
		}
		return ft.Time
	}
	cases := map[string]struct {
		mode  nams.TransportMode
		reply string
		call  func(context.Context, *nams.Client) (any, error)
		read  func(t *testing.T, result any) time.Time
	}{
		"the update time of a conversation": {
			reply: `{"id":"c1","createdAt":"2026-08-26T09:15:30Z","updatedAt":"2026-08-26T09:16:00Z"}`,
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.GetConversationMetadata(ctx, "c1")
			},
			read: func(t *testing.T, r any) time.Time { return when(as[*nams.Conversation](t, r).UpdatedAt) },
		},
		"the update time of a session": {
			reply: `{"conversations":[{"id":"c1","createdAt":"2026-08-26T09:15:30Z","updatedAt":"2026-08-26T09:16:00Z"}]}`,
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.ListSessions(ctx)
			},
			read: func(t *testing.T, r any) time.Time {
				sessions := as[[]nams.SessionInfo](t, r)
				require.Len(t, sessions, 1)
				return when(sessions[0].UpdatedAt)
			},
		},
		"the update time of an entity": {
			reply: `{"id":"e1","name":"Alice","type":"PERSON","createdAt":"2026-08-26T09:15:30Z","updatedAt":"2026-08-26T09:16:00Z"}`,
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.LongTerm.GetEntity(ctx, "e1")
			},
			read: func(t *testing.T, r any) time.Time { return when(as[*nams.BaseEntity](t, r).UpdatedAt) },
		},
		"the creation time of an API key": {
			reply: `{"keys":[{"id":"k1","label":"ci","workspaceId":"ws","createdAt":"2026-08-26T09:16:00Z"}]}`,
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.Auth.ListAPIKeys(ctx)
			},
			read: func(t *testing.T, r any) time.Time { return onlyKey(t, r).CreatedAt.Time },
		},
		"the expiry of an API key": {
			reply: `{"keys":[{"id":"k1","label":"ci","workspaceId":"ws","createdAt":"2026-08-26T09:15:30Z","expiresAt":"2026-08-26T09:16:00Z"}]}`,
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.Auth.ListAPIKeys(ctx)
			},
			read: func(t *testing.T, r any) time.Time { return when(onlyKey(t, r).ExpiresAt) },
		},
		"the window of an observation, on the bridge": {
			mode:  nams.TransportBridge,
			reply: `[{"id":"o1","conversation_id":"c1","content":"x","window_start":"2026-08-26T09:16:00Z","window_end":"2026-08-26T09:16:00Z"}]`,
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.ShortTerm.GetObservations(ctx, "c1", 0)
			},
			read: func(t *testing.T, r any) time.Time {
				obs := as[[]nams.Observation](t, r)
				require.Len(t, obs, 1)
				require.Equal(t, when(obs[0].WindowStart), when(obs[0].WindowEnd))
				return when(obs[0].WindowStart)
			},
		},
		"the time of a mention, on the bridge": {
			mode:  nams.TransportBridge,
			reply: `{"entity_id":"e1","mentions":[{"conversation_id":"c1","content":"x","timestamp":"2026-08-26T09:16:00Z"}]}`,
			call: func(ctx context.Context, c *nams.Client) (any, error) {
				return c.LongTerm.GetEntityHistory(ctx, "e1")
			},
			read: func(t *testing.T, r any) time.Time {
				mentions := as[*nams.EntityHistory](t, r).Mentions
				require.Len(t, mentions, 1)
				return mentions[0].Timestamp.Time
			},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			var opts []nams.Option
			if tc.mode != "" {
				opts = append(opts, nams.WithTransportMode(tc.mode))
			}
			c, _ := newRESTClient(t, opts, reply{status: 200, body: tc.reply})

			result, err := tc.call(context.Background(), c)

			require.NoError(t, err)
			assert.True(t, updated.Equal(tc.read(t, result)), "got %v, want %v", tc.read(t, result), updated)
		})
	}
}

func TestAnInvalidRESTEndpointFailsEachCall(t *testing.T) {
	const notAURL = "https://example.com:port/v1"
	_, parseErr := url.Parse(notAURL) //nolint:staticcheck // SA1007: the case needs a URL that does not parse
	require.Error(t, parseErr)
	cases := map[string]struct {
		endpoint string
		message  string
	}{
		"a scheme other than http(s)": {
			endpoint: "ftp://example.com/v1",
			message:  `rest endpoint must use http(s): got "ftp"`,
		},
		"no host": {
			endpoint: "https:///v1",
			message:  "rest endpoint must include a host",
		},
		"user-info": {
			endpoint: "https://user:secret@example.com/v1",
			message:  "rest endpoint must not include user-info, query, or fragment",
		},
		"a query": {
			endpoint: "https://example.com/v1?debug=1",
			message:  "rest endpoint must not include user-info, query, or fragment",
		},
		"not a URL": {
			endpoint: notAURL,
			message:  "rest endpoint is not a valid URL: " + parseErr.Error(),
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, err := nams.New(nams.WithEndpoint(tc.endpoint), nams.WithTransportMode(nams.TransportREST))
			require.NoError(t, err)

			for call, err := range map[string]error{
				"Connect":           c.Connect(context.Background()),
				"ListConversations": listConversations(context.Background(), c),
			} {
				var ce *nams.ConnectionError
				require.ErrorAs(t, err, &ce, call)
				assert.Equal(t, tc.message, ce.Message, call)
			}
		})
	}
}

func TestNewNeedsAnEndpoint(t *testing.T) {
	_, err := nams.New(nams.WithTransportMode(nams.TransportREST))

	var me *nams.MemoryError
	require.ErrorAs(t, err, &me)
	assert.EqualError(t, err, "endpoint is required")
}

func TestEachRequestSendsTheHeadersGivenToNew(t *testing.T) {
	for _, mode := range []nams.TransportMode{nams.TransportREST, nams.TransportBridge} {
		t.Run(string(mode), func(t *testing.T) {
			headers := map[string]string{"X-Trace": "given"}
			c, stub := newRESTClient(t, []nams.Option{nams.WithHeaders(headers), nams.WithTransportMode(mode)}, reply{status: 204})
			headers["X-Trace"] = "changed"
			headers["X-Added"] = "later"

			_, err := c.ShortTerm.DeleteConversation(context.Background(), "c1")
			require.NoError(t, err)

			sent := stub.last(t).header
			assert.Equal(t, "given", sent.Get("X-Trace"))
			assert.Empty(t, sent.Get("X-Added"))
		})
	}
}

func TestDeleteConversationPurgesOnlyWhenAskedAndOnlyOverREST(t *testing.T) {
	tests := map[string]struct {
		mode  nams.TransportMode
		reply reply
		opts  []nams.DeleteConversationOption
		check func(t *testing.T, result *nams.DeleteConversationResult, err error, stub *restStub)
	}{
		"REST without purge": {
			mode:  nams.TransportREST,
			reply: reply{status: 200, body: `{"status":"deleted"}`},
			check: func(t *testing.T, result *nams.DeleteConversationResult, err error, stub *restStub) {
				require.NoError(t, err)
				assert.Nil(t, result.Purged)
				assert.Empty(t, stub.last(t).rawQuery)
			},
		},
		"bridge without purge": {
			mode:  nams.TransportBridge,
			reply: reply{status: 204},
			check: func(t *testing.T, result *nams.DeleteConversationResult, err error, stub *restStub) {
				require.NoError(t, err)
				assert.Nil(t, result.Purged)
				sent := stub.last(t)
				assert.Equal(t, "/v1/delete_conversation", sent.path)
				assert.JSONEq(t, `{"conversation_id":"c1"}`, string(sent.body))
			},
		},
		"bridge with purge": {
			mode:  nams.TransportBridge,
			reply: reply{status: 204},
			opts:  []nams.DeleteConversationOption{nams.WithPurge(nams.PurgeExtracted)},
			check: func(t *testing.T, _ *nams.DeleteConversationResult, err error, stub *restStub) {
				var notSupported *nams.NotSupportedError
				require.ErrorAs(t, err, &notSupported)
				assert.Zero(t, stub.count())
			},
		},
	}
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(tt.mode)}, tt.reply)

			result, err := c.ShortTerm.DeleteConversation(context.Background(), "c1", tt.opts...)

			tt.check(t, result, err, stub)
		})
	}
}

func TestRESTOnlyMethodsAreNotSupportedOnTheBridge(t *testing.T) {
	calls := map[string]func(context.Context, *nams.Client) error{
		"ListAPIKeys": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Auth.ListAPIKeys(ctx)
			return err
		},
		"CreateAPIKey": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Auth.CreateAPIKey(ctx, nams.CreateAPIKeyInput{Label: "ci", Category: nams.APIKeyCategoryAdmin})
			return err
		},
		"RevokeAPIKey": func(ctx context.Context, c *nams.Client) error {
			return c.Auth.RevokeAPIKey(ctx, "k1")
		},
		"RotateAPIKey": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Auth.RotateAPIKey(ctx, "k1")
			return err
		},
		"RevealAPIKey": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Auth.RevealAPIKey(ctx, "k1")
			return err
		},
		"RefreshAccessToken": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Auth.RefreshAccessToken(ctx, "r1")
			return err
		},
		"Ontology.List": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.List(ctx)
			return err
		},
		"Ontology.Get": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.Get(ctx, "ont_1")
			return err
		},
		"Ontology.GetActive": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.GetActive(ctx)
			return err
		},
		"Ontology.GetVersion": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.GetVersion(ctx, "ont_1", 1)
			return err
		},
		"Ontology.CloneTemplate": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.CloneTemplate(ctx, "legal")
			return err
		},
		"Ontology.Create": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.Create(ctx, nams.OntologyInput{})
			return err
		},
		"Ontology.Update": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.Update(ctx, "ont_1", nams.OntologyInput{})
			return err
		},
		"Ontology.Activate": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.Activate(ctx, "ov_1")
			return err
		},
		"Ontology.Delete": func(ctx context.Context, c *nams.Client) error {
			return c.Ontology.Delete(ctx, "ont_1")
		},
		"Ontology.ImportDocument": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.ImportDocument(ctx, nams.ImportDocumentInput{Content: "{}"})
			return err
		},
		"Ontology.Diff": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.Diff(ctx, "ont_1", 1, 2)
			return err
		},
		"Ontology.Migrate": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.Migrate(ctx, "ont_1", nams.MigrationSpec{})
			return err
		},
		"Ontology.GetMigration": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.GetMigration(ctx, "mig_1")
			return err
		},
		"Ontology.ListPendingTypes": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.ListPendingTypes(ctx)
			return err
		},
		"Ontology.ListPendingTypes of one ontology": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.ListPendingTypes(ctx, nams.WithPendingTypesOntologyID("ont_1"))
			return err
		},
		"Ontology.MapPendingType": func(ctx context.Context, c *nams.Client) error {
			_, err := c.Ontology.MapPendingType(ctx, "ont_1", "pt_1", "Case")
			return err
		},
		"GetExtractionStatus": func(ctx context.Context, c *nams.Client) error {
			_, err := c.ShortTerm.GetExtractionStatus(ctx, "c1")
			return err
		},
		"Skills.GetCapabilities": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.GetCapabilities(ctx)
		}),
		"Skills.Generate": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.Generate(ctx, nams.SkillScope{Type: nams.SkillScopeWorkspace})
		}),
		"Skills.GetRun": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.GetRun(ctx, "run-1")
		}),
		"Skills.List": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.List(ctx)
		}),
		"Skills.Get": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.Get(ctx, "sk-1")
		}),
		"Skills.Review": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.Review(ctx, "sk-1", nams.SkillReviewApprove)
		}),
		"Skills.Publish": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.Publish(ctx, "sk-1")
		}),
		"Skills.Delete": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.Delete(ctx, "sk-1")
		}),
		"Skills.ListPublished": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.ListPublished(ctx)
		}),
		"Skills.Download": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.Download(ctx, "sk-1")
		}),
		"Skills.Verify": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.Verify(ctx, "sk-1")
		}),
		"Skills.ExplainProvenance": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.ExplainProvenance(ctx, "sk-1")
		}),
		"Skills.GetDrift": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.GetDrift(ctx, "sk-1")
		}),
		"Skills.GetGovernance": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.GetGovernance(ctx)
		}),
		"Skills.PreviewEdit": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.PreviewEdit(ctx, "sk-1", []nams.SkillEditOp{{Op: nams.SkillEditRemove, StepID: "step-1"}})
		}),
		"Skills.CommitEdit": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.CommitEdit(ctx, "sk-1", []nams.SkillEditOp{{Op: nams.SkillEditRemove, StepID: "step-1"}})
		}),
		"Skills.ExtractSubprocedure": skillsCall(func(ctx context.Context, s *nams.SkillsClient) (any, error) {
			return s.ExtractSubprocedure(ctx, "sk-1", []string{"step-1"})
		}),
		"Workspace.Create": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.Create(ctx, nams.CreateWorkspaceInput{Name: "travel"})
		}),
		"Workspace.List": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.List(ctx)
		}),
		"Workspace.Get": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.Get(ctx)
		}),
		"Workspace.Rename": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return nil, w.Rename(ctx, "travel")
		}),
		"Workspace.Delete": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return nil, w.Delete(ctx)
		}),
		"Workspace.Provision": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.Provision(ctx)
		}),
		"Workspace.Reprovision": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.Reprovision(ctx)
		}),
		"Workspace.ListArchives": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.ListArchives(ctx)
		}),
		"Workspace.ListMembers": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.ListMembers(ctx)
		}),
		"Workspace.InviteMember": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.InviteMember(ctx, nams.InviteMemberInput{Role: nams.WorkspaceRoleViewer, Email: "ivy@example.com"})
		}),
		"Workspace.RemoveMember": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return nil, w.RemoveMember(ctx, "u-1")
		}),
		"Workspace.ListInvitations": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.ListInvitations(ctx)
		}),
		"Workspace.RevokeInvitation": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return nil, w.RevokeInvitation(ctx, "i-1")
		}),
		"Workspace.ListMyInvitations": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.ListMyInvitations(ctx)
		}),
		"Workspace.AcceptInvitation": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.AcceptInvitation(ctx, "i-1")
		}),
		"Workspace.DeclineInvitation": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return nil, w.DeclineInvitation(ctx, "i-1")
		}),
		"Workspace.Leave": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return nil, w.Leave(ctx, "ws-1")
		}),
		"Workspace.GetDatabase": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.GetDatabase(ctx)
		}),
		"Workspace.SwitchDatabase": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.SwitchDatabase(ctx, nams.DatabaseModeExternal, nams.WithDatabaseConnection(nams.DatabaseConnectionInput{URI: "neo4j+s://db.example.com", Username: "nams", Password: "secret"}))
		}),
		"Workspace.TestDatabaseConnection": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.TestDatabaseConnection(ctx, nams.DatabaseConnectionInput{URI: "neo4j+s://db.example.com", Username: "nams", Password: "secret"})
		}),
		"Workspace.RevealDatabaseCredentials": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.RevealDatabaseCredentials(ctx)
		}),
		"Workspace.GetResolutionConfig": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.GetResolutionConfig(ctx)
		}),
		"Workspace.SetResolutionConfig": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.SetResolutionConfig(ctx, nams.ResolutionConfig{})
		}),
		"Workspace.GetRelationsConfig": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.GetRelationsConfig(ctx)
		}),
		"Workspace.SetRelationsConfig": workspaceCall(func(ctx context.Context, w *nams.WorkspaceClient) (any, error) {
			return w.SetRelationsConfig(ctx, nams.RelationsConfig{AllowedTypes: []string{"WORKS_AT"}})
		}),
		"Reviews.List": reviewsCall(func(ctx context.Context, r *nams.ReviewsClient) (any, error) {
			return r.List(ctx)
		}),
		"Reviews.GetStats": reviewsCall(func(ctx context.Context, r *nams.ReviewsClient) (any, error) {
			return r.GetStats(ctx)
		}),
		"Reviews.Decide": reviewsCall(func(ctx context.Context, r *nams.ReviewsClient) (any, error) {
			return r.Decide(ctx, "e-2", "e-1", nams.ReviewReject)
		}),
		"Reviews.Reopen": reviewsCall(func(ctx context.Context, r *nams.ReviewsClient) (any, error) {
			return r.Reopen(ctx, "e-2", "e-1")
		}),
	}
	for name, call := range calls {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(nams.TransportBridge)}, reply{status: 200, body: "{}"})

			err := call(context.Background(), c)

			var notSupported *nams.NotSupportedError
			require.ErrorAs(t, err, &notSupported)
			assert.Zero(t, stub.count())
		})
	}
}

func TestWhatOnlyNAMSTakesIsNotSupportedOnTheBridge(t *testing.T) {
	restOnly := func(method string) string {
		return fmt.Sprintf("method %q is not supported by BridgeTransport: it is REST-only", method)
	}
	noField := func(method, param string) string {
		return fmt.Sprintf("method %q takes no %q on BridgeTransport: it is REST-only", method, param)
	}
	cases := map[string]struct {
		call func(context.Context, *nams.Client) error
		want string
	}{
		"SearchSteps": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.SearchSteps(ctx, nams.SearchStepsInput{Query: "hotels"})
				return err
			},
			want: restOnly("search_steps"),
		},
		"ExpandGraph": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.ExpandGraph(ctx, "n1", nil)
				return err
			},
			want: restOnly("expand_graph"),
		},
		"CountEntities": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.CountEntities(ctx)
				return err
			},
			want: restOnly("count_entities"),
		},
		"BulkAddEntities": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.BulkAddEntities(ctx, []nams.NewEntity{{Name: "Alice", Type: "PERSON"}})
				return err
			},
			want: restOnly("bulk_add_entities"),
		},
		"BulkAddRelationships": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.BulkAddRelationships(ctx, []nams.NewRelationship{{SourceID: "e1", TargetID: "e2", RelationshipType: "KNOWS"}})
				return err
			},
			want: restOnly("bulk_add_relationships"),
		},
		"AddEntity with properties": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.AddEntity(ctx, "Alice", "PERSON", nams.WithEntityProperties(map[string]string{"home_town": "Bern"}))
				return err
			},
			want: noField("add_entity", "properties"),
		},
		"LinkTraceToMessage": {
			call: func(ctx context.Context, c *nams.Client) error {
				return c.Reasoning.LinkTraceToMessage(ctx, "t1", "m1")
			},
			want: restOnly("link_trace_to_message"),
		},
		"StartTrace with metadata": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.StartTrace(ctx, "c1", "task", nams.WithTraceMetadata(nams.Metadata{"channel": "web"}))
				return err
			},
			want: noField("start_trace", "metadata"),
		},
		"StartTrace with the message that started it": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.StartTrace(ctx, "c1", "task", nams.WithTriggeredByMessageID("m1"))
				return err
			},
			want: noField("start_trace", "triggered_by_message_id"),
		},
		"RecordStep under a trace": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.RecordStep(ctx, nams.RecordStepInput{ConversationID: "c1", TraceID: "t1", Reasoning: "r", ActionTaken: "a"})
				return err
			},
			want: noField("record_step", "trace_id"),
		},
		"RecordStep with metadata": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.RecordStep(ctx, nams.RecordStepInput{
					ConversationID: "c1", Reasoning: "r", ActionTaken: "a", Metadata: nams.Metadata{"model": "m"},
				})
				return err
			},
			want: noField("record_step", "metadata"),
		},
		"RecordToolCall with its message": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.RecordToolCall(ctx, "s1", "search", map[string]any{}, nams.WithMessageID("m1"))
				return err
			},
			want: noField("record_tool_call", "message_id"),
		},
		"RecordToolCall with the entities it touched": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.RecordToolCall(ctx, "s1", "search", map[string]any{}, nams.WithTouchedEntityIDs("e1"))
				return err
			},
			want: noField("record_tool_call", "touched_entity_ids"),
		},
		"CompleteTrace with an error kind": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.CompleteTrace(ctx, "t1", nams.WithErrorKind("timeout"))
				return err
			},
			want: noField("complete_trace", "error_kind"),
		},
		"CompleteTrace with metrics": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.CompleteTrace(ctx, "t1", nams.WithMetrics(map[string]float64{"tokens": 1200}))
				return err
			},
			want: noField("complete_trace", "metrics"),
		},
		"CompleteTrace with related entities": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.CompleteTrace(ctx, "t1", nams.WithRelatedEntityIDs("e1"))
				return err
			},
			want: noField("complete_trace", "related_entity_ids"),
		},
		"GetSimilarTraces with a minimum score": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.GetSimilarTraces(ctx, nams.SimilarTracesInput{Task: "task", MinScore: 0.5})
				return err
			},
			want: noField("get_similar_traces", "min_score"),
		},
		"GetSimilarTraces of one session": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.GetSimilarTraces(ctx, nams.SimilarTracesInput{Task: "task", SessionID: "c1"})
				return err
			},
			want: noField("get_similar_traces", "session_id"),
		},
		"ListConversations from a cursor": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.ShortTerm.ListConversations(ctx, 5, nams.WithCursor("cur-1"))
				return err
			},
			want: noField("list_conversations", "cursor"),
		},
		"ListTraces from an offset": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Reasoning.ListTraces(ctx, nams.WithTracesOffset(0))
				return err
			},
			want: noField("list_traces", "offset"),
		},
		"GetEntityByName of one type": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.GetEntityByName(ctx, "Alice", nams.WithEntityType("PERSON"))
				return err
			},
			want: noField("get_entity_by_name", "type"),
		},
		"SearchEntities of one type": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.SearchEntities(ctx, "Alice", 5, nams.WithEntityType("PERSON"))
				return err
			},
			want: noField("search_entities", "type"),
		},
		"AddRelationship with a confidence": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.AddRelationship(ctx, "e1", "e2", "KNOWS", nams.WithConfidence(0.8))
				return err
			},
			want: noField("add_relationship", "confidence"),
		},
		"GetEntityGraph with a limit": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.GetEntityGraph(ctx, nams.WithGraphLimit(10))
				return err
			},
			want: noField("get_entity_graph", "limit"),
		},
		"GetEntityGraph with a type": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.GetEntityGraph(ctx, nams.WithEntityType("PERSON"))
				return err
			},
			want: noField("get_entity_graph", "type"),
		},
		"GetEntityGraph from a time": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.GetEntityGraph(ctx, nams.WithFrom(time.Unix(0, 0)))
				return err
			},
			want: noField("get_entity_graph", "from"),
		},
		"GetEntityGraph to a time": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.GetEntityGraph(ctx, nams.WithTo(time.Unix(0, 0)))
				return err
			},
			want: noField("get_entity_graph", "to"),
		},
		"ListEntities sorted": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.ListEntities(ctx, "", 0, nams.WithEntitySort(nams.EntitySortName))
				return err
			},
			want: noField("list_entities", "sort"),
		},
		"ListEntities in an order": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.ListEntities(ctx, "", 0, nams.WithSortOrder(nams.SortAsc))
				return err
			},
			want: noField("list_entities", "order"),
		},
		"ListEntities from a cursor": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.ListEntities(ctx, "", 0, nams.WithCursor("cur-1"))
				return err
			},
			want: noField("list_entities", "cursor"),
		},
		"ListEntities from a time": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.ListEntities(ctx, "", 0, nams.WithFrom(time.Unix(0, 0)))
				return err
			},
			want: noField("list_entities", "from"),
		},
		"ListEntities to a time": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.ListEntities(ctx, "", 0, nams.WithTo(time.Unix(0, 0)))
				return err
			},
			want: noField("list_entities", "to"),
		},
		"GetRelatedEntities with a limit": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.LongTerm.GetRelatedEntities(ctx, "e1", nams.WithRelatedLimit(10))
				return err
			},
			want: noField("get_related_entities", "limit"),
		},
		"Cypher from an offset": {
			call: func(ctx context.Context, c *nams.Client) error {
				_, err := c.Query.Cypher(ctx, nams.CypherInput{Cypher: "RETURN 1", Offset: 1000})
				return err
			},
			want: noField("cypher_query", "offset"),
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(nams.TransportBridge)}, reply{status: 200, body: "{}"})

			err := tc.call(context.Background(), c)

			var notSupported *nams.NotSupportedError
			require.ErrorAs(t, err, &notSupported)
			require.EqualError(t, err, tc.want)
			assert.Zero(t, stub.count())
		})
	}
}

func TestCompleteTraceRefusesAMetricThatJSONCannotCarry(t *testing.T) {
	cases := map[string]float64{
		"NaN":               math.NaN(),
		"positive infinity": math.Inf(1),
		"negative infinity": math.Inf(-1),
	}
	for name, value := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, nil, reply{status: 200, body: "{}"})

			_, err := c.Reasoning.CompleteTrace(context.Background(), "t1",
				nams.WithMetrics(map[string]float64{"latency_ms": 820.5, "tokens": value}))

			var invalid *nams.ValidationError
			require.ErrorAs(t, err, &invalid)
			require.EqualError(t, err, `CompleteTrace: metric "tokens" must be a finite number`)
			assert.Zero(t, stub.count())
		})
	}
}

func TestRelationshipConfidenceThatJSONCannotCarryIsRefusedBeforeAnyRequest(t *testing.T) {
	add := func(confidence float64) func(ctx context.Context, c *nams.Client) error {
		return func(ctx context.Context, c *nams.Client) error {
			_, err := c.LongTerm.AddRelationship(ctx, "e1", "e2", "KNOWS", nams.WithConfidence(confidence))
			return err
		}
	}
	bulkAdd := func(confidence float64) func(ctx context.Context, c *nams.Client) error {
		return func(ctx context.Context, c *nams.Client) error {
			_, err := c.LongTerm.BulkAddRelationships(ctx, []nams.NewRelationship{
				{SourceID: "e1", TargetID: "e2", RelationshipType: "KNOWS", Confidence: &confidence},
			})
			return err
		}
	}
	cases := map[string]struct {
		call   func(ctx context.Context, c *nams.Client) error
		method string
	}{
		"AddRelationship with NaN":                    {call: add(math.NaN()), method: "AddRelationship"},
		"AddRelationship with positive infinity":      {call: add(math.Inf(1)), method: "AddRelationship"},
		"AddRelationship with negative infinity":      {call: add(math.Inf(-1)), method: "AddRelationship"},
		"BulkAddRelationships with NaN":               {call: bulkAdd(math.NaN()), method: "BulkAddRelationships"},
		"BulkAddRelationships with positive infinity": {call: bulkAdd(math.Inf(1)), method: "BulkAddRelationships"},
		"BulkAddRelationships with negative infinity": {call: bulkAdd(math.Inf(-1)), method: "BulkAddRelationships"},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, nil, reply{status: 201, body: "{}"})

			err := tc.call(context.Background(), c)

			var invalid *nams.ValidationError
			require.ErrorAs(t, err, &invalid)
			require.EqualError(t, err, tc.method+": confidence must be above 0 and at most 1")
			assert.Zero(t, stub.count())
		})
	}
}

func TestImportDocumentNeedsContentOrURLAndSendsNothing(t *testing.T) {
	c, stub := newRESTClient(t, nil, reply{status: 200, body: "{}"})

	_, err := c.Ontology.ImportDocument(context.Background(), nams.ImportDocumentInput{Format: "arrows"})

	var ve *nams.ValidationError
	require.ErrorAs(t, err, &ve)
	require.EqualError(t, err, "ImportDocument needs Content or URL")
	assert.Zero(t, stub.count())
}

func TestGetActiveReturnsNoDocumentWhenNAMSSendsNone(t *testing.T) {
	cases := map[string]struct {
		body string
		want nams.ActiveOntology
	}{
		"no ontology and no version": {body: `{}`},
		"a version and no ontology": {
			body: `{"version":{"id":"ov_1","ontology_id":"ont_1","revision":1,"validation_mode":"strict"}}`,
			want: nams.ActiveOntology{VersionID: "ov_1", OntologyID: "ont_1", Revision: 1, ValidationMode: "strict"},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			c, _ := newRESTClient(t, nil, reply{status: 200, body: tc.body})

			active, err := c.Ontology.GetActive(context.Background())

			require.NoError(t, err)
			assert.Nil(t, active.Document)
			assert.Equal(t, tc.want, *active)
		})
	}
}

func skillsCall(call func(context.Context, *nams.SkillsClient) (any, error)) func(context.Context, *nams.Client) error {
	return func(ctx context.Context, c *nams.Client) error {
		_, err := call(ctx, c.Skills)
		return err
	}
}

func reviewsCall(call func(context.Context, *nams.ReviewsClient) (any, error)) func(context.Context, *nams.Client) error {
	return func(ctx context.Context, c *nams.Client) error {
		_, err := call(ctx, c.Reviews)
		return err
	}
}

func workspaceCall(call func(context.Context, *nams.WorkspaceClient) (any, error)) func(context.Context, *nams.Client) error {
	return func(ctx context.Context, c *nams.Client) error {
		_, err := call(ctx, c.Workspace)
		return err
	}
}
