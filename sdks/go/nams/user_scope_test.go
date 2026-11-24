package nams_test

import (
	"context"
	"net/http"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

const scopedEntity = "3f2b8c1e-5d4a-4e7b-9c6f-000000000011"

// scopedCalls are the methods that take a user, each called with userID.
var scopedCalls = map[string]func(ctx context.Context, c *nams.Client, userID string) error{
	"ShortTerm.ListConversations": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.ShortTerm.ListConversations(ctx, 0, nams.WithUserID(userID))
		return err
	},
	"ShortTerm.SearchMessages": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.ShortTerm.SearchMessages(ctx, "hotels", nams.WithUserID(userID))
		return err
	},
	"LongTerm.AddEntity": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.AddEntity(ctx, "Alice", "PERSON", nams.WithUserID(userID))
		return err
	},
	"LongTerm.SearchEntities": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.SearchEntities(ctx, "Alice", 10, nams.WithUserID(userID))
		return err
	},
	"LongTerm.ListEntities": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.ListEntities(ctx, "", 0, nams.WithUserID(userID))
		return err
	},
	"LongTerm.GetEntity": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.GetEntity(ctx, scopedEntity, nams.WithUserID(userID))
		return err
	},
	"LongTerm.GetEntityHistory": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.GetEntityHistory(ctx, scopedEntity, nams.WithUserID(userID))
		return err
	},
	"LongTerm.GetEntityGraph": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.GetEntityGraph(ctx, nams.WithUserID(userID))
		return err
	},
	"LongTerm.CountEntities": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.CountEntities(ctx, nams.WithUserID(userID))
		return err
	},
	"LongTerm.GetRelatedEntities": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.GetRelatedEntities(ctx, "e1", nams.WithUserID(userID))
		return err
	},
	"LongTerm.ExpandGraph": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.ExpandGraph(ctx, scopedEntity, nil, nams.WithUserID(userID))
		return err
	},
	"LongTerm.GetEntityByName": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.GetEntityByName(ctx, "Alice", nams.WithUserID(userID))
		return err
	},
	"LongTerm.AddRelationship": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.LongTerm.AddRelationship(ctx, scopedEntity, scopedEntity, "KNOWS", nams.WithUserID(userID))
		return err
	},
	"Reasoning.ListTraces": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.Reasoning.ListTraces(ctx, nams.WithUserID(userID))
		return err
	},
	"Reasoning.GetSimilarTraces": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.Reasoning.GetSimilarTraces(ctx, nams.SimilarTracesInput{Task: "Find a hotel", Limit: 5, SuccessOnly: true}, nams.WithUserID(userID))
		return err
	},
	"Reasoning.SearchSteps": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.Reasoning.SearchSteps(ctx, nams.SearchStepsInput{Query: "hotels"}, nams.WithUserID(userID))
		return err
	},
	"DeleteUserMemory": func(ctx context.Context, c *nams.Client, userID string) error {
		_, err := c.DeleteUserMemory(ctx, userID)
		return err
	},
}

func TestAUserOnTheBridgeIsNotSupportedAndSendsNothing(t *testing.T) {
	for name, call := range scopedCalls {
		t.Run(name, func(t *testing.T) {
			c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(nams.TransportBridge)}, reply{status: 200, body: "{}"})

			err := call(context.Background(), c, "alice")

			var notSupported *nams.NotSupportedError
			require.ErrorAs(t, err, &notSupported)
			assert.Zero(t, stub.count())
		})
	}
}

func TestABlankUserIsRefusedBeforeAnyRequest(t *testing.T) {
	transports := map[string]nams.TransportMode{"REST": nams.TransportREST, "bridge": nams.TransportBridge}
	blanks := map[string]string{"empty": "", "whitespace": " \t"}
	for transport, mode := range transports {
		for blank, userID := range blanks {
			for name, call := range scopedCalls {
				t.Run(transport+"/"+blank+"/"+name, func(t *testing.T) {
					c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(mode)}, reply{status: 200, body: "{}"})

					err := call(context.Background(), c, userID)

					var invalid *nams.ValidationError
					require.ErrorAs(t, err, &invalid)
					assert.Zero(t, stub.count())
				})
			}
		}
	}
}

// A bulk item with no user is shared, so only a user of whitespace is blank.
func TestABulkItemWithAWhitespaceUserIsRefusedBeforeAnyRequest(t *testing.T) {
	calls := map[string]func(ctx context.Context, c *nams.Client) error{
		"LongTerm.BulkAddEntities": func(ctx context.Context, c *nams.Client) error {
			_, err := c.LongTerm.BulkAddEntities(ctx, []nams.NewEntity{
				{Name: "Alice", Type: "PERSON"},
				{Name: "Bob", Type: "PERSON", UserID: " \t"},
			})
			return err
		},
		"LongTerm.BulkAddRelationships": func(ctx context.Context, c *nams.Client) error {
			_, err := c.LongTerm.BulkAddRelationships(ctx, []nams.NewRelationship{
				{SourceID: scopedEntity, TargetID: scopedEntity, RelationshipType: "KNOWS", UserID: " \t"},
			})
			return err
		},
	}
	transports := map[string]nams.TransportMode{"REST": nams.TransportREST, "bridge": nams.TransportBridge}
	for transport, mode := range transports {
		for name, call := range calls {
			t.Run(transport+"/"+name, func(t *testing.T) {
				c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(mode)}, reply{status: 200, body: "{}"})

				err := call(context.Background(), c)

				var invalid *nams.ValidationError
				require.ErrorAs(t, err, &invalid)
				assert.Zero(t, stub.count())
			})
		}
	}
}

func TestAnEntityThatNAMSMergedIsReadInTheMemoryOfTheUsersAdd(t *testing.T) {
	c, stub := newRESTClient(t, nil,
		reply{status: 200, body: `{"id":"e1","resolution":"merged","merged_into":"e1"}`},
		reply{status: 404, body: `{"error":"not found"}`})

	entity, err := c.LongTerm.AddEntity(context.Background(), "Alice", "PERSON", nams.WithUserID("alice"))

	require.NoError(t, err)
	assert.Equal(t, "userId=alice", stub.last(t).rawQuery)
	assert.Equal(t, "alice", entity.UserID)
}

func TestCreateConversationSendsItsUserOnTheBridge(t *testing.T) {
	c, stub := newRESTClient(t, []nams.Option{nams.WithTransportMode(nams.TransportBridge)},
		reply{status: 200, body: `{"id":"c-1","user_id":"alice"}`})

	_, err := c.ShortTerm.CreateConversation(context.Background(), nams.CreateConversationParams{UserID: "alice"})

	require.NoError(t, err)
	assert.JSONEq(t, `{"user_id":"alice"}`, string(stub.last(t).body))
}

func TestDeleteUserMemoryDeletesAgainWhileNAMSAnswersIncompleteAndAddsUpTheCounts(t *testing.T) {
	c, stub := newRESTClient(t, nil,
		reply{status: 200, body: `{"status":"incomplete","userId":"alice","deleted":{"conversations":1,"messages":40}}`},
		reply{status: 200, body: `{"status":"incomplete","userId":"alice","deleted":{"messages":40,"toolCalls":3}}`},
		reply{status: 200, body: `{"status":"deleted","userId":"alice","deleted":{"messages":1,"entities":2}}`},
	)

	result, err := c.DeleteUserMemory(context.Background(), "alice")

	require.NoError(t, err)
	requests := stub.received()
	require.Len(t, requests, 3)
	for _, sent := range requests {
		assert.Equal(t, http.MethodDelete+" /v1/memory?userId=alice", sent.method+" "+sent.path+"?"+sent.rawQuery)
	}
	assert.Equal(t, &nams.UserMemoryDeletion{UserID: "alice", Deleted: nams.UserMemoryCounts{
		Conversations: 1, Messages: 81, Entities: 2, ToolCalls: 3,
	}}, result)
}
