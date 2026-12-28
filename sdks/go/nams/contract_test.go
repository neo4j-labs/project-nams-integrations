package nams

// One contract test per method that contract/coverage.json maps for Go: the
// method is called through the REST transport against a local stub, the
// captured request must be the manifest's operation and match the pinned
// spec, and the operation's fixture must match the spec and be mapped by the
// SDK.
//
// A case with gap is a known mismatch that a later plan item fixes. It must
// fail; when it passes, the test fails, so the PR that fixes the mismatch must
// remove the marker.

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"reflect"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

func cid(n int) string { return fmt.Sprintf("3f2b8c1e-5d4a-4e7b-9c6f-0000000000%02d", n) }

var (
	cConv, cMsg1, cMsg2       = cid(1), cid(2), cid(3)
	cEnt1, cEnt2, cEnt3       = cid(11), cid(12), cid(13)
	cEnt4, cRel2              = cid(14), cid(62)
	cEnt15, cEnt16, cRel3     = cid(15), cid(16), cid(63)
	cStep, cTool, cTrace      = cid(21), cid(22), cid(23)
	cTool2                    = cid(24)
	cObs, cRefl, cRefl0, cKey = cid(31), cid(32), cid(33), cid(41)
	cRel, cWS                 = cid(61), cid(71)
	cOnt, cVer, cJob, cVer0   = cid(51), cid(52), cid(53), cid(54)
	cVer3                     = cid(55)
	cWS2, cInv, cInv2         = cid(72), cid(91), cid(92)
	cAlice                    = "auth0|65f1c2d4e5f6a7b8c9d0e1f1"
	cIvy                      = "auth0|65f1c2d4e5f6a7b8c9d0e1f2"
	cRun                      = "run-" + cid(81)
	cSkill, cSkillVersion     = "sk-" + cRun, "sv-" + cRun
	cT1                       = "2026-08-26T09:15:30Z"
	cT2                       = "2026-08-26T09:16:00Z"
	cCursor                   = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI3VDEwOjAwOjAwWiJ9"
	cNextCursor               = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI2VDA5OjE2OjAwWiJ9"
	// cEntityCursor is the cursor of the entity page before the fixture's, and
	// cNextEntityCursor the one that NAMS computes for its last entity.
	cEntityCursor      = "eyJ2IjoiQWRhIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTAifQ"
	cNextEntityCursor  = "eyJ2IjoiQm9iIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTUifQ"
	sentMetadata       = Metadata{"trip_id": "t-1"}
	sentMetadataBody   = map[string]any{"trip_id": "t-1"}
	sentProperties     = map[string]string{"home_town": "Bern"}
	sentPropertiesBody = map[string]any{"home_town": "Bern"}
	returnedMetadata   = Metadata{"sourceApp": "docs"}
	// Relation types are user data: their keys go to NAMS and come back as written.
	relationDescriptions = map[string]string{"WORKS_AT": "Employment, current or past", "located-in": "Kept as written"}
	externalDatabase     = DatabaseConnectionInput{
		URI: "neo4j+s://db.example.com", Username: "nams", Password: "external-password", Database: "memory",
	}
	// cPair is the pairId that NAMS computes for the pair cEnt4 → cEnt1.
	cPair = "f7c863dea2d47dfe"
)

// travel is the ontology of the ontology fixtures.
var travel = OntologyDocument{
	Domain: &DomainInfo{ID: "travel", Name: "Travel", Description: "Trips and places", Tagline: "Go places", Emoji: "plane"},
	EntityTypes: []EntityTypeDef{
		{
			Label: "Hotel", PoleType: "LOCATION", Subtype: "Lodging", Description: "A place to stay",
			Color: "#1f77b4", Icon: "hotel",
			Properties: []PropertyDef{{
				Name: "rating", Type: "string", Required: true,
				Enum: []string{"budget", "standard", "luxury"}, Default: "standard",
			}},
		},
		{
			Label: "Guest", PoleType: "PERSON", PIISensitive: true,
			Properties: []PropertyDef{{Name: "email", Type: "string", Unique: true, PII: true}},
		},
	},
	Relationships: []RelationshipDef{{
		Type: "STAYED_AT", Source: "Guest", Target: "Hotel", Description: "A guest's stay",
		Cardinality: "many_to_many", Properties: []PropertyDef{{Name: "since", Type: "date"}},
	}},
	ExtractionAliases: map[string]string{"inn": "Hotel", "guesthouse": "Hotel"},
}

// travelSent is travel as the SDK sends it: NAMS reads an absent flag as
// false.
var travelSent = map[string]any{
	"domain": map[string]any{
		"id": "travel", "name": "Travel", "description": "Trips and places", "tagline": "Go places", "emoji": "plane",
	},
	"entity_types": []any{
		map[string]any{
			"label": "Hotel", "pole_type": "LOCATION", "subtype": "Lodging", "description": "A place to stay",
			"color": "#1f77b4", "icon": "hotel",
			"properties": []any{map[string]any{
				"name": "rating", "type": "string", "required": true,
				"enum": []any{"budget", "standard", "luxury"}, "default": "standard",
			}},
		},
		map[string]any{
			"label": "Guest", "pole_type": "PERSON", "pii_sensitive": true,
			"properties": []any{map[string]any{"name": "email", "type": "string", "unique": true, "pii": true}},
		},
	},
	"relationships": []any{map[string]any{
		"type": "STAYED_AT", "source": "Guest", "target": "Hotel", "description": "A guest's stay",
		"cardinality": "many_to_many", "properties": []any{map[string]any{"name": "since", "type": "date"}},
	}},
	"extraction_aliases": map[string]any{"inn": "Hotel", "guesthouse": "Hotel"},
}

func travelVersion(revision int) OntologyVersion {
	doc := travel
	return OntologyVersion{
		ID: cVer, OntologyID: cOnt, Revision: revision, Message: "Add Guest",
		SchemaHash: "sha256:1f2e", ValidationMode: "strict", CreatedBy: "alice",
		CreatedAt: ontologyTime(cT1), Document: &doc,
	}
}

// The pending types of the pending-type fixtures, the most often seen first.
var (
	lodge = PendingType{
		ID: "pt_5e0c2a91d4b7", Label: "Lodge", Status: "rejected", Count: 3, VersionID: cVer,
		FirstSeenEntityID: cEnt1, FirstSeenAt: ontologyTime("2026-08-26T09:15:30.482Z"),
	}
	hostel = PendingType{
		ID: "pt_1c9e4f7a2b6d", Label: "Hostel", Status: "mapped", Count: 2, VersionID: cVer0,
		FirstSeenEntityID: cEnt3, FirstSeenAt: ontologyTime("2026-08-25T17:02:11.904Z"),
	}
	concierge = PendingType{
		ID: "pt_8b3f6d1e0a2c", Label: "Concierge", Status: "rejected", Count: 1, VersionID: cVer,
		FirstSeenEntityID: cEnt2, FirstSeenAt: ontologyTime("2026-08-26T09:16:00.107Z"),
	}
	porter = PendingType{
		ID: "pt_e47a0d3c9b1f", Label: "Porter", Status: "pending", Count: 1, VersionID: cVer0,
		FirstSeenEntityID: cEnt4, FirstSeenAt: ontologyTime("2026-08-25T17:05:42.319Z"),
	}
)

var migrationSpec = MigrationSpec{
	FromVersionID: cVer0, ToVersionID: cVer,
	TypeMappings: []TypeMapping{{From: "Lodging", To: "Hotel", MatchBy: "property", ToPole: "Location"}},
	BatchSize:    500, DryRun: true, DedupByName: true,
}

func ontologyTime(s string) FlexTime {
	tm, err := time.Parse(time.RFC3339, s)
	if err != nil {
		panic(err)
	}
	return FlexTime{Time: tm}
}

type contractCase struct {
	call func(ctx context.Context, c *Client) (any, error)
	// maps asserts that the SDK maps the fixture into its result.
	maps func(t testing.TB, result any)
	// sent asserts on the body of the first request, beyond the spec.
	sent func(t testing.TB, body map[string]any)
	// query asserts on the query of the first request, beyond the spec.
	query map[string]string
	// path is the path of the first request, where the spec cannot tell its
	// parameters apart.
	path string
	gap  string
}

// as returns v as a T, and fails the test when it is not one.
func as[T any](t testing.TB, v any) T {
	t.Helper()
	got, ok := v.(T)
	require.Truef(t, ok, "got %T, want %T", v, got)
	return got
}

// first returns the first item of the []T in v, and fails the test when
// there is none.
func first[T any](t testing.TB, v any) T {
	t.Helper()
	items := as[[]T](t, v)
	require.NotEmpty(t, items)
	return items[0]
}

// field reads a field that the SDK type may not have yet.
func field(t testing.TB, value any, name string) any {
	t.Helper()
	v := reflect.Indirect(reflect.ValueOf(value))
	f := v.FieldByName(name)
	require.Truef(t, f.IsValid(), "%s has no field %s", v.Type(), name)
	return f.Interface()
}

func at(ft FlexTime) string { return ft.Time.UTC().Format(time.RFC3339) }

// flexTime parses an RFC 3339 time of a fixture.
func flexTime(t testing.TB, s string) *FlexTime {
	t.Helper()
	parsed, err := time.Parse(time.RFC3339, s)
	require.NoError(t, err)
	return &FlexTime{parsed}
}

var contractCases = map[string]contractCase{
	"ClearAllData": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return nil, c.ClearAllData(ctx)
		},
	},
	"DeleteUserMemory": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.DeleteUserMemory(ctx, "alice")
		},
		query: map[string]string{"userId": "alice"},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &UserMemoryDeletion{UserID: "alice", Deleted: UserMemoryCounts{
				Conversations: 2, Messages: 7, Entities: 3, Relationships: 1, Aliases: 0,
				Observations: 1, Reflections: 1, ReasoningTraces: 1, AgentSteps: 2, ToolCalls: 1,
			}}, r)
		},
	},

	// Short-term memory
	"ShortTerm.AddMessage": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.AddMessage(ctx, cConv, RoleUser, "Find hotels in Zermatt", WithMetadata(sentMetadata))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, sentMetadataBody, body["metadata"])
		},
		maps: func(t testing.TB, r any) {
			m := as[*Message](t, r)
			require.Equal(t, []any{cMsg1, RoleUser, cConv}, []any{m.ID, m.Role, m.ConversationID})
			require.Equal(t, returnedMetadata, m.Metadata)
		},
	},
	"ShortTerm.GetConversation": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.GetConversation(ctx, cConv)
		},
		maps: func(t testing.TB, r any) {
			conv := as[*Conversation](t, r)
			require.Len(t, conv.Messages, 2)
			require.Equal(t, []string{cMsg1, cMsg2}, []string{conv.Messages[0].ID, conv.Messages[1].ID})
			require.Equal(t, cT1, at(conv.Messages[0].Timestamp))
			require.Equal(t, returnedMetadata, conv.Messages[0].Metadata)
		},
	},
	"ShortTerm.SearchMessages (POST /v1/conversations/{id}/search)": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.SearchMessages(ctx, "hotels", WithSessionID(cConv), WithSearchLimit(5), WithThreshold(0.5))
		},
		maps: func(t testing.TB, r any) {
			m := first[Message](t, r)
			require.Equal(t, cMsg1, m.ID)
			require.Equal(t, returnedMetadata, m.Metadata)
		},
	},
	"ShortTerm.SearchMessages (POST /v1/messages/search)": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.SearchMessages(ctx, "hotels", WithSearchLimit(5), WithThreshold(0.5), WithUserID("alice"))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"query": "hotels", "limit": float64(5), "userId": "alice"}, body)
		},
		maps: func(t testing.TB, r any) {
			m := first[Message](t, r)
			require.Equal(t, cMsg1, m.ID)
			require.Equal(t, cConv, m.ConversationID)
			require.Equal(t, returnedMetadata, m.Metadata)
		},
	},
	"ShortTerm.CreateConversation": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.CreateConversation(ctx, CreateConversationParams{UserID: "alice", Metadata: sentMetadata})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, sentMetadataBody, body["metadata"])
		},
		maps: func(t testing.TB, r any) {
			conv := as[*Conversation](t, r)
			require.Equal(t, []string{cConv, "alice", cWS}, []string{conv.ID, conv.UserID, conv.WorkspaceID})
			require.Equal(t, returnedMetadata, conv.Metadata)
		},
	},
	"ShortTerm.ListConversations": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.ListConversations(ctx, 1, WithCursor(cCursor), WithUserID("alice"))
		},
		query: map[string]string{"limit": "1", "cursor": cCursor, "userId": "alice"},
		maps: func(t testing.TB, r any) {
			page := as[*ConversationPage](t, r)
			conv := first[Conversation](t, page.Conversations)
			require.Equal(t, []string{cConv, "alice", "Trip to Zermatt"}, []string{conv.ID, conv.UserID, conv.Title})
			require.Equal(t, returnedMetadata, conv.Metadata)
			require.Equal(t, cNextCursor, page.NextCursor)
		},
	},
	"ShortTerm.GetConversationMetadata": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.GetConversationMetadata(ctx, cConv)
		},
		maps: func(t testing.TB, r any) {
			conv := as[*Conversation](t, r)
			require.Equal(t, []string{cConv, "alice", cWS, cT1}, []string{conv.ID, conv.UserID, conv.WorkspaceID, at(conv.CreatedAt)})
			require.Equal(t, returnedMetadata, conv.Metadata)
		},
	},
	"ShortTerm.DeleteConversation": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.DeleteConversation(ctx, cConv, WithPurge(PurgeExtracted))
		},
		query: map[string]string{"purge": "extracted"},
		maps: func(t testing.TB, r any) {
			result := as[*DeleteConversationResult](t, r)
			assert.Equal(t, &PurgeCounts{Entities: 4, Relationships: 6, Aliases: 2}, result.Purged)
		},
	},
	"ShortTerm.GetExtractionStatus": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.ShortTerm.GetExtractionStatus(ctx, cConv) },
		maps: func(t testing.TB, r any) {
			firstRun, lastRun := "2026-08-26T09:15:42.517Z", "2026-08-26T09:16:05.031Z"
			failure := "extraction timed out"
			assert.Equal(t, &ExtractionStatus{
				Messages: []MessageExtractionStatus{
					{ID: cMsg1, Role: RoleUser, Status: ExtractionDone, LastRunAt: &firstRun, Attempts: 1},
					{ID: cMsg2, Role: RoleAssistant, Status: ExtractionError, LastRunAt: &lastRun, Attempts: 2, Error: &failure},
				},
				Summary: map[ExtractionState]int{ExtractionDone: 1, ExtractionError: 1},
			}, as[*ExtractionStatus](t, r))
		},
	},
	"ShortTerm.GetContext": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.ShortTerm.GetContext(ctx, cConv) },
		maps: func(t testing.TB, r any) {
			ctx := as[*ConversationContext](t, r)
			require.Equal(t, cMsg2, first[Message](t, ctx.RecentMessages).ID)
			refl := first[Reflection](t, ctx.Reflections)
			obs := first[Observation](t, ctx.Observations)
			require.Equal(t, cRefl, refl.ID)
			require.Equal(t, cObs, obs.ID)
			require.Equal(t, []string{cObs}, field(t, refl, "SourceObsIDs"))
			require.Equal(t, []string{cMsg1, cMsg2}, field(t, obs, "SourceMsgIDs"))
		},
	},
	"ShortTerm.BulkAddMessages": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.BulkAddMessages(ctx, cConv, []BulkMessageInput{
				{Role: RoleUser, Content: "Find hotels in Zermatt", Metadata: sentMetadata},
				{Role: RoleAssistant, Content: "Here are three hotels."},
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			sent := first[any](t, body["messages"])
			require.Equal(t, sentMetadataBody, as[map[string]any](t, sent)["metadata"])
		},
		maps: func(t testing.TB, r any) {
			messages := as[[]Message](t, r)
			require.Len(t, messages, 2)
			require.Equal(t, []string{cMsg1, cMsg2}, []string{messages[0].ID, messages[1].ID})
			require.Equal(t, returnedMetadata, messages[0].Metadata)
		},
	},
	"ShortTerm.GetObservations": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.GetObservations(ctx, cConv, 10)
		},
		maps: func(t testing.TB, r any) {
			o := first[Observation](t, r)
			require.Equal(t, []string{cObs, cConv}, []string{o.ID, o.ConversationID})
			require.Equal(t, []string{cMsg1, cMsg2}, field(t, o, "SourceMsgIDs"))
		},
	},
	"ShortTerm.GetReflections": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.ShortTerm.GetReflections(ctx, cConv)
		},
		maps: func(t testing.TB, r any) {
			refl := first[Reflection](t, r)
			require.Equal(t, []string{cRefl, cConv}, []string{refl.ID, refl.ConversationID})
			require.Equal(t, []string{cObs}, field(t, refl, "SourceObsIDs"))
			require.Equal(t, cRefl0, field(t, refl, "SupersededByID"))
		},
	},

	// Long-term memory
	"LongTerm.AddEntity": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.AddEntity(ctx, "Alice", "PERSON", WithDescription("A traveller"),
				WithEntityProperties(sentProperties), WithUserID("alice"))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"name": "Alice", "type": "PERSON", "description": "A traveller",
				"properties": sentPropertiesBody, "userId": "alice",
			}, body)
		},
		maps: func(t testing.TB, r any) {
			e := as[*BaseEntity](t, r)
			require.Equal(t, []string{cEnt1, "Alice", "PERSON", "A traveller", "alice"}, []string{e.ID, e.Name, e.Type, e.Description, e.UserID})
			require.Nil(t, e.Resolution)
		},
	},
	"LongTerm.BulkAddEntities": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.BulkAddEntities(ctx, []NewEntity{
				{Name: "Alice", Type: "PERSON", Description: "A traveller", Properties: sentProperties, UserID: "alice"},
				{Name: "Alice Smith", Type: "PERSON", UserID: "alice"},
				{Name: "Zermat", Type: "LOCATION"},
				{Name: "Matterhorn", Type: "Peak"},
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"entities": []any{
				map[string]any{
					"name": "Alice", "type": "PERSON", "description": "A traveller",
					"properties": sentPropertiesBody, "userId": "alice",
				},
				map[string]any{"name": "Alice Smith", "type": "PERSON", "userId": "alice"},
				map[string]any{"name": "Zermat", "type": "LOCATION"},
				map[string]any{"name": "Matterhorn", "type": "Peak"},
			}}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &BulkEntitiesResult{
				Created: 1, Merged: 1, ReviewPending: 1, Failed: 1,
				Results: []BulkEntityOutcome{
					{Index: 0, Name: "Alice", Type: "PERSON", ID: cEnt1, Resolution: "created", UserID: "alice"},
					{Index: 1, Name: "Alice Smith", Type: "PERSON", ID: cEnt1, Resolution: "merged", MergedInto: cEnt1, UserID: "alice"},
					{Index: 2, Name: "Zermat", Type: "LOCATION", ID: cEnt3, Resolution: "review_pending", DuplicateOf: cEnt2},
					{Index: 3, Name: "Matterhorn", Type: "Peak", Error: `Type "Peak" is not declared in the active ontology (revision 2)`},
				},
			}, r)
		},
	},
	"LongTerm.SearchEntities": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.SearchEntities(ctx, "Alice", 5, WithEntityType("PERSON"), WithUserID("alice"))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"query": "Alice", "type": "PERSON", "limit": float64(5), "userId": "alice"}, body)
		},
		maps: func(t testing.TB, r any) {
			e := first[BaseEntity](t, r)
			require.Equal(t, []string{cEnt1, "Alice", "PERSON", "alice"}, []string{e.ID, e.Name, e.Type, e.UserID})
		},
	},
	"LongTerm.GetEntityByName": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.GetEntityByName(ctx, "Alice", WithEntityType("PERSON"), WithUserID("alice"))
		},
		query: map[string]string{"name": "Alice", "type": "PERSON", "userId": "alice"},
		maps: func(t testing.TB, r any) {
			e := as[*BaseEntity](t, r)
			require.Equal(t, []string{cEnt1, "Alice", "PERSON", "extraction"}, []string{e.ID, e.Name, e.Type, e.SourceStage})
		},
	},
	"LongTerm.ListEntities": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.ListEntities(ctx, "PERSON", 2,
				WithEntitySort(EntitySortName), WithSortOrder(SortAsc), WithCursor(cEntityCursor),
				WithFrom(time.Date(2026, 8, 1, 0, 0, 0, 0, time.UTC)),
				WithTo(time.Date(2026, 9, 1, 1, 59, 59, 5e8, time.FixedZone("CEST", 2*60*60))))
		},
		query: map[string]string{
			"type": "PERSON", "limit": "2", "sort": "name", "order": "asc", "cursor": cEntityCursor,
			"from": "2026-08-01T00:00:00Z", "to": "2026-08-31T23:59:59.5Z",
		},
		maps: func(t testing.TB, r any) {
			page := as[*EntityPage](t, r)
			require.Len(t, page.Entities, 2)
			e := page.Entities[0]
			require.Equal(t, []string{cEnt1, "Alice", cT1, "extraction", "alice"},
				[]string{e.ID, e.Name, at(e.CreatedAt), e.SourceStage, e.UserID})
			require.Equal(t, BaseEntity{
				ID: cEnt15, Name: "Bob", Type: "PERSON",
				CreatedAt: *flexTime(t, "2026-08-27T10:00:00Z"), UpdatedAt: flexTime(t, "2026-08-27T10:00:00Z"),
			}, page.Entities[1])
			require.Equal(t, cNextEntityCursor, page.NextCursor)
		},
	},
	"LongTerm.GetRelatedEntities": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.GetRelatedEntities(ctx, cEnt1, WithDepth(3), WithRelType("knows"), WithRelatedLimit(2), WithUserID("alice"))
		},
		query: map[string]string{"depth": "3", "relationshipType": "knows", "limit": "2", "userId": "alice"},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &RelatedEntityList{
				Entities: []RelatedEntity{
					{
						BaseEntity: BaseEntity{
							ID: cEnt2, Name: "Zermatt", Type: "LOCATION", Description: "A village below the Matterhorn",
							CreatedAt: *flexTime(t, cT1), UpdatedAt: flexTime(t, cT2), Confidence: ptrTo(0.8),
							SourceStage: "extraction", UserID: "alice",
						},
						Hops: 1,
					},
					{
						BaseEntity: BaseEntity{ID: cEnt3, Name: "Gornergrat", Type: "LOCATION", CreatedAt: *flexTime(t, cT2), UserID: "alice"},
						Hops:       2,
					},
				},
				Truncated: true,
			}, as[*RelatedEntityList](t, r))
		},
	},
	"LongTerm.GetEntity": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.GetEntity(ctx, cEnt1, WithUserID("alice"))
		},
		query: map[string]string{"userId": "alice"},
		maps: func(t testing.TB, r any) {
			e := as[*BaseEntity](t, r)
			require.Equal(t, []string{cEnt1, "Alice"}, []string{e.ID, e.Name})
			rel := first[EntityRelationshipRef](t, e.Relationships)
			require.Equal(t, []string{cRel, "VISITED", cEnt2, "Zermatt"}, []string{rel.ID, rel.Type, rel.TargetID, rel.TargetName})
			require.Equal(t, "out", field(t, rel, "Direction"))
		},
	},
	"LongTerm.UpdateEntity": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.UpdateEntity(ctx, cEnt1, UpdateEntityParams{Name: "Alice Smith", Description: "A frequent traveller"})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"name": "Alice Smith", "description": "A frequent traveller"}, body)
		},
		maps: func(t testing.TB, r any) {
			e := as[*BaseEntity](t, r)
			require.Equal(t, cEnt1, e.ID)
			require.Equal(t, "Alice Smith", e.Name)
			require.Equal(t, "A frequent traveller", e.Description)
		},
	},
	"LongTerm.DeleteEntity": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return nil, c.LongTerm.DeleteEntity(ctx, cEnt1)
		},
	},
	"LongTerm.SetEntityFeedback": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.SetEntityFeedback(ctx, cEnt1, 0.9, true)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &EntityFeedbackResult{ID: cEnt1, Updated: true}, as[*EntityFeedbackResult](t, r))
		},
	},
	"LongTerm.GetEntityHistory": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.GetEntityHistory(ctx, cEnt1, WithUserID("alice"))
		},
		query: map[string]string{"userId": "alice"},
		maps: func(t testing.TB, r any) {
			h := as[*EntityHistory](t, r)
			require.Equal(t, cEnt1, h.EntityID)
			m := first[EntityMention](t, h.Mentions)
			require.Equal(t, []string{cConv, cMsg1, cT1}, []string{m.ConversationID, m.MessageID, at(m.Timestamp)})
		},
	},
	"LongTerm.MergeEntities": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.MergeEntities(ctx, cEnt2, cEnt1)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &EntityMergeResult{SourceID: cEnt2, TargetID: cEnt1, Status: "merged"}, as[*EntityMergeResult](t, r))
		},
	},
	"LongTerm.GetEntityGraph": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.GetEntityGraph(ctx, WithGraphLimit(2), WithUserID("alice"), WithEntityType("PERSON"),
				WithFrom(time.Date(2026, 8, 1, 0, 0, 0, 0, time.UTC)), WithTo(time.Date(2026, 8, 31, 23, 59, 59, 0, time.UTC)))
		},
		query: map[string]string{
			"limit": "2", "userId": "alice", "type": "PERSON", "from": "2026-08-01T00:00:00Z", "to": "2026-08-31T23:59:59Z",
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &EntityGraph{
				Nodes:     []EntityGraphNode{{ID: cEnt16, Name: "Carol", Type: "PERSON"}, {ID: cEnt1, Name: "Alice", Type: "PERSON"}},
				Edges:     []EntityGraphEdge{{ID: cRel3, Source: cEnt1, Target: cEnt16, Type: "KNOWS"}},
				Truncated: true,
			}, as[*EntityGraph](t, r))
		},
	},
	"LongTerm.CountEntities": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.CountEntities(ctx, WithUserID("alice"))
		},
		query: map[string]string{"userId": "alice"},
		maps: func(t testing.TB, r any) {
			require.Equal(t, 3, as[int](t, r))
		},
	},
	"LongTerm.AddRelationship": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.AddRelationship(ctx, cEnt1, cEnt2, "VISITED",
				WithConfidence(0.8), WithProperties(sentMetadataBody), WithUserID("alice"))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"sourceId": cEnt1, "targetId": cEnt2, "relationshipType": "VISITED",
				"confidence": 0.8, "properties": sentMetadataBody, "userId": "alice",
			}, body)
		},
		maps: func(t testing.TB, r any) {
			confidence, created := 0.8, true
			require.Equal(t, &Relationship{
				ID: cRel, SourceID: cEnt1, TargetID: cEnt2, RelationshipType: "VISITED",
				Predicate: "visited", Confidence: &confidence, Created: &created,
			}, r)
		},
	},
	"LongTerm.BulkAddRelationships": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.BulkAddRelationships(ctx, []NewRelationship{
				{SourceID: cEnt1, TargetID: cEnt2, RelationshipType: "VISITED", Confidence: ptrTo(0.8), Properties: sentMetadataBody, UserID: "alice"},
				{SourceID: cEnt1, TargetID: cEnt3, RelationshipType: "admires"},
				{SourceID: cEnt2, TargetID: cEnt4, RelationshipType: "NEAR"},
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"relationships": []any{
				map[string]any{
					"sourceId": cEnt1, "targetId": cEnt2, "relationshipType": "VISITED",
					"confidence": 0.8, "properties": sentMetadataBody, "userId": "alice",
				},
				map[string]any{"sourceId": cEnt1, "targetId": cEnt3, "relationshipType": "admires"},
				map[string]any{"sourceId": cEnt2, "targetId": cEnt4, "relationshipType": "NEAR"},
			}}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &BulkRelationshipsResult{
				Created: 1, Reasserted: 1, Failed: 1,
				Results: []BulkRelationshipOutcome{
					{
						Index: 0, ID: cRel, SourceID: cEnt1, TargetID: cEnt2, RelationshipType: "VISITED",
						Predicate: "visited", Confidence: ptrTo(0.8), Created: true,
					},
					{
						Index: 1, ID: cRel2, SourceID: cEnt1, TargetID: cEnt3, RelationshipType: "RELATED_TO",
						Predicate: "admires", Confidence: ptrTo(0.9),
					},
					{Index: 2, SourceID: cEnt2, TargetID: cEnt4, Error: "source or target entity not found in this workspace"},
				},
			}, r)
		},
	},
	"LongTerm.ExpandGraph": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.LongTerm.ExpandGraph(ctx, cEnt1, []string{cEnt3}, WithDepth(2), WithUserID("alice"))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"nodeId": cEnt1, "loadedIds": []any{cEnt3}, "depth": float64(2), "userId": "alice"}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &ExpandedGraph{
				Nodes: []ExpandedNode{
					{
						ID: cEnt2, Labels: []string{"Entity", "LOCATION"},
						Properties: map[string]any{
							"id": cEnt2, "name": "Zermatt", "type": "LOCATION",
							"aliases": []any{"Zermatt VS"}, "mention_count": float64(3),
						},
					},
					{
						ID: cMsg1, Labels: []string{"Message"},
						Properties: map[string]any{"id": cMsg1, "role": "user", "content": "Alice is planning a trip to Zermatt."},
					},
				},
				Edges: []ExpandedEdge{
					{
						ID: cEnt1 + "|VISITED|" + cEnt2, SourceID: cEnt1, TargetID: cEnt2, Type: "VISITED",
						Confidence: 0.8, Method: "api", Predicate: "visited",
					},
					{
						ID: cMsg1 + "|MENTIONS|" + cEnt1, SourceID: cMsg1, TargetID: cEnt1, Type: "MENTIONS",
						Confidence: 0.95, Method: "llm", SourceMessageCount: 1,
					},
				},
				Truncated: true, Total: 5, Shown: 2,
			}, r)
		},
	},

	// Reasoning memory
	"Reasoning.StartTrace": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.StartTrace(ctx, cConv, "Find a hotel in Zermatt",
				WithTraceMetadata(sentMetadata), WithTriggeredByMessageID(cMsg1))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"conversationId":       cConv,
				"task":                 "Find a hotel in Zermatt",
				"metadata":             sentMetadataBody,
				"triggeredByMessageId": cMsg1,
			}, body)
		},
		maps: func(t testing.TB, r any) {
			tr := as[*ReasoningTrace](t, r)
			require.Equal(t, []string{cTrace, cConv, "Find a hotel in Zermatt", cT1}, []string{tr.ID, tr.SessionID, tr.Task, at(tr.StartedAt)})
			assert.Empty(t, tr.Steps)
			assert.Empty(t, tr.Outcome)
			assert.Nil(t, tr.Success)
			assert.Nil(t, tr.CompletedAt)
		},
	},
	"Reasoning.CompleteTrace": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.CompleteTrace(ctx, cTrace, WithOutcome("Booked the Hotel Matterhorn"), WithSuccess(true),
				WithErrorKind("none"), WithMetrics(map[string]float64{"latency_ms": 820.5, "tokens": 1200}),
				WithRelatedEntityIDs(cEnt2))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"outcome":          "Booked the Hotel Matterhorn",
				"success":          true,
				"errorKind":        "none",
				"metrics":          map[string]any{"latency_ms": 820.5, "tokens": float64(1200)},
				"relatedEntityIds": []any{cEnt2},
			}, body)
		},
		maps: func(t testing.TB, r any) {
			tr := as[*ReasoningTrace](t, r)
			require.Equal(t, []string{cTrace, cConv, "Find a hotel in Zermatt", "Booked the Hotel Matterhorn", cT1}, []string{tr.ID, tr.SessionID, tr.Task, tr.Outcome, at(tr.StartedAt)})
			assert.Empty(t, tr.Steps)
			require.NotNil(t, tr.Success)
			assert.True(t, *tr.Success)
			require.NotNil(t, tr.CompletedAt)
			assert.Equal(t, cT2, at(*tr.CompletedAt))
		},
	},
	"Reasoning.GetTraceWithSteps": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.GetTraceWithSteps(ctx, cTrace)
		},
		maps: func(t testing.TB, r any) {
			success, timedOut, answered := false, 5000, 120
			require.Equal(t, &ReasoningTrace{
				ID:          cTrace,
				SessionID:   cConv,
				UserID:      "alice",
				Task:        "Find a hotel in Zermatt",
				Outcome:     "No hotel had a free room",
				Success:     &success,
				ErrorKind:   "no_results",
				Metrics:     map[string]float64{"latencyMs": 820.5, "tokens": 1200},
				Metadata:    Metadata{"channel": "web"},
				StartedAt:   *flexTime(t, cT1),
				CompletedAt: flexTime(t, "2026-08-26T09:16:10Z"),
				UpdatedAt:   flexTime(t, "2026-08-26T09:16:10Z"),
				Steps: []ReasoningStep{{
					ID:          cStep,
					TraceID:     cTrace,
					SessionID:   cConv,
					StepNumber:  1,
					Thought:     "Look up hotels",
					Action:      "search_hotels",
					Observation: "No hotel has a free room",
					Metadata:    Metadata{"model": "gpt-4o"},
					CreatedAt:   flexTime(t, cT1),
					ToolCalls: []ToolCall{
						{
							ID:         cTool,
							ToolName:   "search_hotels",
							Input:      `{"city":"Zermatt"}`,
							Status:     StatusTimeout,
							DurationMs: &timedOut,
							Error:      "upstream timed out",
							CreatedAt:  flexTime(t, "2026-08-26T09:15:31Z"),
						},
						{
							ID:         cTool2,
							ToolName:   "search_hotels",
							Input:      `{"city":"Zermatt"}`,
							Output:     `{"hotels":[]}`,
							Status:     StatusSuccess,
							DurationMs: &answered,
							CreatedAt:  flexTime(t, "2026-08-26T09:15:37Z"),
						},
					},
				}},
			}, as[*ReasoningTrace](t, r))
		},
	},
	"Reasoning.ListTraces": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.ListTraces(ctx, WithTraceSessionID(cConv), WithTracesLimit(1), WithTracesOffset(2), WithUserID("alice"))
		},
		query: map[string]string{"conversationId": cConv, "limit": "1", "offset": "2", "userId": "alice"},
		maps: func(t testing.TB, r any) {
			success, timedOut, answered := false, 5000, 120
			require.Equal(t, &TracePage{
				Traces: []ReasoningTrace{{
					ID:          cTrace,
					SessionID:   cConv,
					UserID:      "alice",
					Task:        "Find a hotel in Zermatt",
					Outcome:     "No hotel had a free room",
					Success:     &success,
					ErrorKind:   "no_results",
					Metrics:     map[string]float64{"latencyMs": 820.5, "tokens": 1200},
					Metadata:    Metadata{"channel": "web"},
					StartedAt:   *flexTime(t, cT1),
					CompletedAt: flexTime(t, "2026-08-26T09:16:10Z"),
					UpdatedAt:   flexTime(t, "2026-08-26T09:16:10Z"),
					Steps: []ReasoningStep{{
						ID:          cStep,
						TraceID:     cTrace,
						SessionID:   cConv,
						StepNumber:  1,
						Thought:     "Look up hotels",
						Action:      "search_hotels",
						Observation: "No hotel has a free room",
						Metadata:    Metadata{"model": "gpt-4o"},
						CreatedAt:   flexTime(t, cT1),
						ToolCalls: []ToolCall{
							{
								ID:         cTool,
								ToolName:   "search_hotels",
								Input:      `{"city":"Zermatt"}`,
								Status:     StatusTimeout,
								DurationMs: &timedOut,
								Error:      "upstream timed out",
								CreatedAt:  flexTime(t, "2026-08-26T09:15:31Z"),
							},
							{
								ID:         cTool2,
								ToolName:   "search_hotels",
								Input:      `{"city":"Zermatt"}`,
								Status:     StatusSuccess,
								DurationMs: &answered,
								CreatedAt:  flexTime(t, "2026-08-26T09:15:37Z"),
							},
						},
					}},
				}},
				HasMore: true,
			}, as[*TracePage](t, r))
		},
	},
	"Reasoning.RecordStep": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.RecordStep(ctx, RecordStepInput{
				ConversationID: cConv,
				TraceID:        cTrace,
				Reasoning:      "Look up hotels",
				ActionTaken:    "search_hotels",
				Result:         "Found 3 hotels",
				Metadata:       sentMetadata,
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"conversationId": cConv,
				"traceId":        cTrace,
				"reasoning":      "Look up hotels",
				"actionTaken":    "search_hotels",
				"result":         "Found 3 hotels",
				"metadata":       sentMetadataBody,
			}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &AgentStep{
				ID:             cStep,
				ConversationID: cConv,
				TraceID:        cTrace,
				StepNumber:     1,
				Reasoning:      "Look up hotels",
				ActionTaken:    "search_hotels",
				Result:         "Found 3 hotels",
			}, as[*AgentStep](t, r))
		},
	},
	"Reasoning.RecordToolCall": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.RecordToolCall(ctx, cStep, "search_hotels", map[string]any{"city": "Zermatt"},
				WithResult(`{"count":3}`), WithDurationMs(120), WithMessageID(cMsg1), WithTouchedEntityIDs(cEnt2))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"stepId":           cStep,
				"toolName":         "search_hotels",
				"input":            `{"city":"Zermatt"}`,
				"output":           `{"count":3}`,
				"status":           "success",
				"durationMs":       float64(120),
				"messageId":        cMsg1,
				"touchedEntityIds": []any{cEnt2},
			}, body)
		},
		maps: func(t testing.TB, r any) {
			tc := as[*ToolCall](t, r)
			require.Equal(t, []any{cTool, "search_hotels", StatusSuccess}, []any{tc.ID, tc.ToolName, tc.Status})
		},
	},
	"Reasoning.GetToolStats": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.GetToolStats(ctx, "search_hotels")
		},
		query: map[string]string{"toolName": "search_hotels"},
		maps: func(t testing.TB, r any) {
			stats := as[[]ToolStats](t, r)
			require.Len(t, stats, 1)
			s := stats[0]
			require.NotNil(t, s.AvgDurationMs)
			require.NotNil(t, s.LastUsedAt)
			require.Equal(t, "search_hotels", s.Name)
			require.Equal(t, []int{3, 2, 1}, []int{s.TotalCalls, s.SuccessfulCalls, s.FailedCalls})
			require.Equal(t, []float64{0.6667, 120.5}, []float64{s.SuccessRate, *s.AvgDurationMs})
			require.Equal(t, cT1, at(*s.LastUsedAt))
		},
	},
	"Reasoning.GetSimilarTraces": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.GetSimilarTraces(ctx, SimilarTracesInput{
				Task: "Find a hotel in Zermatt", Limit: 3, MinScore: 0.5, SessionID: cConv,
			}, WithUserID("alice"))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"query":          "Find a hotel in Zermatt",
				"limit":          float64(3),
				"successOnly":    false,
				"minScore":       0.5,
				"conversationId": cConv,
				"userId":         "alice",
			}, body)
		},
		maps: func(t testing.TB, r any) {
			traces := as[[]ReasoningTrace](t, r)
			require.Len(t, traces, 1)
			tr := traces[0]
			require.NotNil(t, tr.Success)
			require.NotNil(t, tr.CompletedAt)
			assert.Equal(t,
				[]string{cTrace, cConv, "Find a hotel in Zermatt", "Booked the Hotel Matterhorn", cT1, "2026-08-26T09:20:00Z"},
				[]string{tr.ID, tr.SessionID, tr.Task, tr.Outcome, at(tr.StartedAt), at(*tr.CompletedAt)})
			assert.True(t, *tr.Success)
			durationMs := 120
			assert.Equal(t, []ReasoningStep{{
				ID: cStep, TraceID: cTrace, SessionID: cConv, StepNumber: 1,
				Thought: "Look up hotels", Action: "search_hotels", Observation: "Found 3 hotels",
				CreatedAt: flexTime(t, cT1),
				ToolCalls: []ToolCall{{
					ID: cTool, ToolName: "search_hotels", Input: `{"city":"Zermatt"}`, Status: "success",
					DurationMs: &durationMs, CreatedAt: flexTime(t, cT1),
				}},
			}}, tr.Steps)
		},
	},
	"Reasoning.SearchSteps": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.SearchSteps(ctx, SearchStepsInput{
				Query: "hotels in Zermatt", Limit: 5, SuccessOnly: true, MinScore: 0.5,
			}, WithUserID("alice"))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"query":       "hotels in Zermatt",
				"limit":       float64(5),
				"successOnly": true,
				"minScore":    0.5,
				"userId":      "alice",
			}, body)
		},
		maps: func(t testing.TB, r any) {
			score, success, durationMs := 0.88, true, 120
			require.Equal(t, []StepMatch{{
				Step: ReasoningStep{
					ID: cStep, TraceID: cTrace, SessionID: cConv, StepNumber: 1,
					Thought: "Look up hotels", Action: "search_hotels", Observation: "Found 3 hotels",
					Metadata:  Metadata{"model": "gpt-4o"},
					CreatedAt: flexTime(t, cT1),
					ToolCalls: []ToolCall{{
						ID: cTool, ToolName: "search_hotels", Input: `{"city":"Zermatt"}`, Status: StatusSuccess,
						DurationMs: &durationMs, CreatedAt: flexTime(t, cT1),
					}},
				},
				Score:   &score,
				Task:    "Find a hotel in Zermatt",
				Outcome: "Booked the Hotel Matterhorn",
				Success: &success,
			}}, as[[]StepMatch](t, r))
		},
	},
	"Reasoning.LinkTraceToMessage": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return nil, c.Reasoning.LinkTraceToMessage(ctx, cTrace, cMsg1)
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"messageId": cMsg1}, body)
		},
	},
	"Reasoning.ListSteps": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Reasoning.ListSteps(ctx, cConv) },
		maps: func(t testing.TB, r any) {
			s := first[AgentStep](t, r)
			require.Equal(t, []any{cStep, cTrace, 1, "Look up hotels", "search_hotels"}, []any{s.ID, s.TraceID, s.StepNumber, s.Reasoning, s.ActionTaken})
		},
	},
	"Reasoning.ExplainStep": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Reasoning.ExplainStep(ctx, cStep) },
		maps: func(t testing.TB, r any) {
			s := as[*AgentStepExplanation](t, r)
			require.Equal(t, []string{cStep, cConv, "search_hotels"}, []string{s.ID, s.ConversationID, s.ActionTaken})
			call := first[ToolCall](t, s.ToolCalls)
			require.Equal(t, []string{cTool, "search_hotels"}, []string{call.ID, call.ToolName})
			entity := first[BaseEntity](t, s.InfluencedEntities)
			require.Equal(t, []string{cEnt2, "Zermatt"}, []string{entity.ID, entity.Name})
		},
	},
	"Reasoning.GetTraceByConversation": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.GetTraceByConversation(ctx, cConv)
		},
		maps: func(t testing.TB, r any) {
			tr := as[*ConversationTrace](t, r)
			step := first[AgentStep](t, tr.Steps)
			call := first[ToolCall](t, tr.ToolCalls)
			require.Equal(t, []string{cConv, cStep, cTool, "search_hotels"}, []string{tr.ConversationID, step.ID, call.ID, call.ToolName})
			require.Equal(t, []any{cTrace, 1}, []any{step.TraceID, step.StepNumber})
		},
	},
	"Reasoning.GetEntityProvenance": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reasoning.GetEntityProvenance(ctx, cEnt2)
		},
		maps: func(t testing.TB, r any) {
			p := as[*EntityProvenance](t, r)
			step := first[AgentStep](t, p.Steps)
			require.Equal(t, []string{cEnt2, cStep, cConv}, []string{p.EntityID, step.ID, step.ConversationID})
		},
	},

	// Query console
	"Query.Cypher": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Query.Cypher(ctx, CypherInput{
				Cypher: "MATCH (e:Entity {userId: $user_id}) RETURN e.name AS entityName ORDER BY entityName",
				Params: map[string]any{"user_id": "alice"},
				Offset: 1000,
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"user_id": "alice"}, body["params"])
			require.InDelta(t, 1000, body["offset"], 0)
		},
		maps: func(t testing.TB, r any) {
			res := as[*CypherResult](t, r)
			require.Equal(t, []string{"entityName"}, res.Columns)
			require.Equal(t, map[string]any{"entityName": "Alice"}, first[map[string]any](t, res.Rows))
			require.Equal(t, []any{1000, true, 1001}, []any{res.Offset, res.HasMore, res.NextOffset})
		},
	},

	// Auth
	"Auth.ListAPIKeys": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Auth.ListAPIKeys(ctx) },
		maps: func(t testing.TB, r any) {
			k := first[APIKey](t, r)
			require.Equal(t, []string{cKey, "ci", cWS}, []string{k.ID, k.Label, k.WorkspaceID})
			require.Equal(t, []string{"memory:read", "memory:write"}, k.Scopes)
			require.Equal(t, cT1, at(k.CreatedAt))
			require.NotNil(t, k.ExpiresAt)
			require.Equal(t, "2026-11-24T09:15:30Z", at(*k.ExpiresAt))
		},
	},
	"Auth.CreateAPIKey": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Auth.CreateAPIKey(ctx, CreateAPIKeyInput{
				Label: "ci", Category: APIKeyCategoryWorkspace, WorkspaceID: cWS, AllowProvision: true,
				ExpiresInMinutes: ptrTo(60),
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"label": "ci", "category": "workspace", "workspaceId": cWS, "allowProvision": true,
				"expiresInMinutes": float64(60),
			}, body)
		},
		maps: func(t testing.TB, r any) {
			k := as[*APIKey](t, r)
			require.Equal(t, []string{cKey, "nams_contract-created", "ci", cWS}, []string{k.ID, k.Key, k.Label, k.WorkspaceID})
			require.Equal(t, APIKeyCategoryWorkspace, k.Category)
			require.Equal(t, flexTime(t, "2026-08-26T10:15:30Z"), k.ExpiresAt)
		},
	},
	"Auth.RevokeAPIKey": {
		call: func(ctx context.Context, c *Client) (any, error) { return nil, c.Auth.RevokeAPIKey(ctx, cKey) },
	},
	"Auth.RotateAPIKey": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Auth.RotateAPIKey(ctx, cKey) },
		maps: func(t testing.TB, r any) {
			k := as[*APIKey](t, r)
			require.Equal(t, []string{cKey, "nams_contract-rotated", "ci"}, []string{k.ID, k.Key, k.Label})
			require.Equal(t, flexTime(t, "2026-08-26T10:45:30Z"), k.ExpiresAt)
		},
	},
	"Auth.RevealAPIKey": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Auth.RevealAPIKey(ctx, cKey) },
		maps: func(t testing.TB, r any) {
			k := as[*APIKey](t, r)
			require.Equal(t, []string{cKey, "nams_contract-revealed"}, []string{k.ID, k.Key})
		},
	},
	"Auth.RefreshAccessToken": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Auth.RefreshAccessToken(ctx, "contract-refresh")
		},
		maps: func(t testing.TB, r any) {
			p := as[*AccessTokenPair](t, r)
			require.Equal(t, []string{"contract-access-token", "contract-refresh-token"}, []string{p.AccessToken, p.RefreshToken})
			require.Nil(t, field(t, p, "ExpiresIn"), "NAMS sends no expiry")
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"refresh_token": "contract-refresh"}, body)
		},
	},

	// Ontologies
	"Ontology.List": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Ontology.List(ctx) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, []OntologySummary{{
				ID: cOnt, Name: "travel", DisplayName: "Travel", Description: "Trips and places", Emoji: "plane",
				Tagline: "Go places", IsActive: true, CurrentRevision: 2,
			}}, r)
		},
	},
	"Ontology.Get": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Ontology.Get(ctx, cOnt) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, &Ontology{
				Record: OntologyRecord{
					ID: cOnt, Name: "travel", Description: "Trips and places", WorkspaceID: cWS,
					SourceSHA: "9c1d2e3", CreatedBy: "alice", CreatedAt: ontologyTime(cT1),
				},
				Versions: []OntologyVersion{travelVersion(2)},
			}, r)
		},
	},
	"Ontology.GetVersion": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Ontology.GetVersion(ctx, cOnt, 2) },
		maps: func(t testing.TB, r any) {
			want := travelVersion(2)
			require.Equal(t, &want, r)
		},
	},
	"Ontology.GetActive": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Ontology.GetActive(ctx) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, &ActiveOntology{
				Document: &travel, OntologyID: cOnt, VersionID: cVer, Revision: 2,
				ValidationMode: "strict", SchemaHash: "sha256:1f2e",
			}, r)
		},
	},
	"Ontology.CloneTemplate": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Ontology.CloneTemplate(ctx, "travel") },
		maps: func(t testing.TB, r any) {
			v := travelVersion(1)
			require.Equal(t, &v, r)
		},
	},
	"Ontology.Create": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Ontology.Create(ctx, OntologyInput{Schema: travel, ValidationMode: "strict", Message: "Add Guest"})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"ontology": travelSent, "validation_mode": "strict", "message": "Add Guest"}, body)
		},
		maps: func(t testing.TB, r any) {
			v := travelVersion(2)
			require.Equal(t, &v, r)
		},
	},
	"Ontology.Update": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Ontology.Update(ctx, cOnt, OntologyInput{Schema: travel, ValidationMode: "strict", Message: "Add Guest"})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"ontology": travelSent, "validation_mode": "strict", "message": "Add Guest"}, body)
		},
		maps: func(t testing.TB, r any) {
			v := travelVersion(2)
			require.Equal(t, &v, r)
		},
	},
	"Ontology.Activate": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Ontology.Activate(ctx, cVer) },
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"version_id": cVer}, body)
		},
		maps: func(t testing.TB, r any) {
			v := travelVersion(2)
			require.Equal(t, &v, r)
		},
	},
	"Ontology.Delete": {
		call: func(ctx context.Context, c *Client) (any, error) { return nil, c.Ontology.Delete(ctx, cOnt) },
	},
	"Ontology.ImportDocument": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Ontology.ImportDocument(ctx, ImportDocumentInput{
				Content: `{"nodes":[{"id":"n0","labels":["Hotel"]}]}`, Format: "arrows",
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"content": `{"nodes":[{"id":"n0","labels":["Hotel"]}]}`, "format": "arrows"}, body)
		},
		maps: func(t testing.TB, r any) {
			doc := travel
			require.Equal(t, &OntologyImportResult{
				Document: &doc,
				Warnings: []ImportWarning{{
					Code: "unknown_field", Message: "Ignored field colour", Path: "entity_types[0].colour",
				}},
				DetectedFormat: "arrows",
				SuggestedName:  "travel",
			}, r)
		},
	},
	"Ontology.Diff": {
		call:  func(ctx context.Context, c *Client) (any, error) { return c.Ontology.Diff(ctx, cOnt, 1, 2) },
		query: map[string]string{"from": "1", "to": "2"},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &OntologyDiff{
				FromRevision: 1,
				ToRevision:   2,
				EntityTypes: EntityTypeDiff{
					Added:    []EntityTypeDef{travel.EntityTypes[1]},
					Removed:  []EntityTypeDef{{Label: "Lodging", PoleType: "LOCATION"}},
					Modified: []EntityTypeChange{{Label: "Hotel", Fields: []string{"description", "properties"}}},
					Renamed:  []TypeRename{{From: "Inn", To: "Hotel"}},
				},
				Relationships: RelationshipDiff{
					Added:   []RelationshipDef{travel.Relationships[0]},
					Removed: []RelationshipDef{{Type: "LOCATED_IN", Source: "Hotel", Target: "City"}},
				},
				ModeChange: &ModeChange{From: "permissive", To: "strict"},
			}, r)
		},
	},
	"Ontology.Migrate": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Ontology.Migrate(ctx, cOnt, migrationSpec) },
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"spec": map[string]any{
				"from_version_id": cVer0,
				"to_version_id":   cVer,
				"type_mappings": []any{map[string]any{
					"from": "Lodging", "to": "Hotel", "match_by": "property", "to_pole": "Location",
				}},
				"batch_size":    float64(500),
				"dry_run":       true,
				"dedup_by_name": true,
			}}, body)
		},
		maps: func(t testing.TB, r any) {
			spec := migrationSpec
			require.Equal(t, &MigrationJob{
				ID: cJob, OntologyID: cOnt, WorkspaceID: cWS, Spec: &spec, Status: "pending", Total: 10,
				CreatedBy: "alice", CreatedAt: ontologyTime(cT1), UpdatedAt: ontologyTime("2026-08-26T09:16:00Z"),
			}, r)
		},
	},
	"Ontology.GetMigration": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Ontology.GetMigration(ctx, cJob) },
		maps: func(t testing.TB, r any) {
			spec := migrationSpec
			started, completed := ontologyTime("2026-08-26T09:15:31Z"), ontologyTime("2026-08-26T09:16:00Z")
			require.Equal(t, &MigrationJob{
				ID: cJob, OntologyID: cOnt, WorkspaceID: cWS, Spec: &spec, Status: "failed", Total: 10,
				Processed: 10, Errored: 1, ErrorMessage: "batch 2: constraint violation",
				CreatedBy: "alice", CreatedAt: ontologyTime(cT1), UpdatedAt: ontologyTime("2026-08-26T09:16:00Z"),
				StartedAt: &started, CompletedAt: &completed,
			}, r)
		},
	},

	"Ontology.ListPendingTypes (GET /v1/ontologies/pending-types)": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Ontology.ListPendingTypes(ctx) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, []PendingType{lodge, concierge}, r)
		},
	},
	"Ontology.ListPendingTypes (GET /v1/ontologies/{id}/pending-types)": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Ontology.ListPendingTypes(ctx, WithPendingTypesOntologyID(cOnt))
		},
		path: "/v1/ontologies/" + cOnt + "/pending-types",
		maps: func(t testing.TB, r any) {
			require.Equal(t, []PendingType{lodge, hostel, concierge, porter}, r)
		},
	},
	"Ontology.MapPendingType": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Ontology.MapPendingType(ctx, cOnt, lodge.ID, "Hotel")
		},
		path: "/v1/ontologies/" + cOnt + "/pending-types/" + lodge.ID + "/map",
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"target": "Hotel"}, body)
		},
		maps: func(t testing.TB, r any) {
			doc := travel
			doc.ExtractionAliases = map[string]string{"inn": "Hotel", "guesthouse": "Hotel", "Lodge": "Hotel"}
			want := travelVersion(3)
			want.ID, want.Message, want.SchemaHash = cVer3, `Mapped "Lodge" -> Hotel`, "sha256:7a9c"
			want.CreatedAt, want.Document = ontologyTime(cT2), &doc
			require.Equal(t, &want, r)
		},
	},

	// Skills: each NAMS field under the json tag of its snake_case name.
	"Skills.GetCapabilities": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Skills.GetCapabilities(ctx) },
		maps: mapsSkillFixture("GET /v1/skills/capabilities"),
	},
	"Skills.Generate": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Skills.Generate(ctx,
				SkillScope{Type: SkillScopeTraces, TraceIDs: []string{cTrace}, UserID: "alice", FocusEntityIDs: []string{cEnt1}},
				WithSkillNameHint("book-a-hotel"), WithSkillID(cSkill), WithProcedureFormat(SkillProcedureGraph))
		},
		sent: func(t testing.TB, body map[string]any) {
			t.Helper()
			require.Equal(t, map[string]any{
				"scope":    map[string]any{"type": "traces", "traceIds": []any{cTrace}, "userId": "alice", "focusEntityIds": []any{cEnt1}},
				"nameHint": "book-a-hotel", "skillId": cSkill, "procedureFormat": "graph",
			}, body)
		},
		maps: func(t testing.TB, r any) {
			t.Helper()
			require.Equal(t, &GenerateSkillResult{RunID: cRun, Status: "extracting", Deduplicated: true}, as[*GenerateSkillResult](t, r))
		},
	},
	"Skills.GetRun": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Skills.GetRun(ctx, cRun) },
		maps: mapsSkillFixture("GET /v1/skills/runs/{id}"),
	},
	"Skills.List": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Skills.List(ctx) },
		maps: func(t testing.TB, r any) {
			t.Helper()
			skills := as[[]SkillSummary](t, r)
			require.Equal(t, as[map[string]any](t, skillFixture(t, "GET /v1/skills"))["skills"], jsonValue(t, skills))
			assert.Nil(t, skills[1].DriftStaleClaims)
			require.Len(t, skills, 3)
			assert.Equal(t, SkillSummary{
				ID:              "sk-run-" + cid(83),
				Name:            "cancel-a-booking",
				Description:     "Cancel a hotel booking and confirm the refund.",
				Status:          "in_review",
				LatestVersionID: "sv-run-" + cid(83),
				UpdatedAt:       "2026-08-26T09:40:00Z",
				DriftStatus:     "unknown",
			}, skills[2])
		},
	},
	"Skills.Get": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Skills.Get(ctx, cSkill) },
		maps: mapsSkillFixture("GET /v1/skills/{id}"),
	},
	"Skills.Review": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Skills.Review(ctx, cSkill, SkillReviewApprove, WithReviewFeedback("Clear and grounded."))
		},
		sent: func(t testing.TB, body map[string]any) {
			t.Helper()
			require.Equal(t, map[string]any{"decision": "approve", "feedback": "Clear and grounded."}, body)
		},
		maps: mapsSkillFixture("POST /v1/skills/{id}/review"),
	},
	"Skills.Publish": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Skills.Publish(ctx, cSkill) },
		maps: mapsSkillFixture("POST /v1/skills/{id}/publish"),
	},
	"Skills.Delete": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Skills.Delete(ctx, cSkill) },
		maps: mapsSkillFixture("DELETE /v1/skills/{id}"),
	},
	"Skills.ListPublished": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Skills.ListPublished(ctx) },
		maps: mapsSkillFixture("GET /v1/skills/published"),
	},
	"Skills.Download": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Skills.Download(ctx, cSkill, WithSkillVersion(cSkillVersion))
		},
		query: map[string]string{"version": cSkillVersion},
		maps: func(t testing.TB, r any) {
			require.Empty(t, as[[]byte](t, r))
		},
	},
	"Skills.Verify": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Skills.Verify(ctx, cSkill, WithSkillVersion(cSkillVersion))
		},
		query: map[string]string{"version": cSkillVersion},
		maps:  mapsSkillFixture("GET /v1/skills/{id}/verify"),
	},
	"Skills.ExplainProvenance": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Skills.ExplainProvenance(ctx, cSkill, WithSkillVersion(cSkillVersion))
		},
		query: map[string]string{"version": cSkillVersion},
		maps:  mapsSkillFixture("GET /v1/skills/{id}/explain-provenance"),
	},
	"Skills.GetDrift": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Skills.GetDrift(ctx, cSkill, WithSkillVersion(cSkillVersion))
		},
		query: map[string]string{"version": cSkillVersion},
		maps:  mapsSkillFixture("GET /v1/skills/{id}/drift"),
	},
	"Skills.GetGovernance": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Skills.GetGovernance(ctx) },
		maps: mapsSkillFixture("GET /v1/skills/governance"),
	},
	"Skills.PreviewEdit": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Skills.PreviewEdit(ctx, cSkill, []SkillEditOp{
				{Op: SkillEditCriterion, StepID: "step-001", Criterion: "At least three hotels are found."},
				{Op: SkillEditReorder, StepID: "step-002", Position: ptrTo(2)},
				{Op: SkillEditRetype, StepID: "step-002", Kind: "description"},
				{Op: SkillEditRemove, StepID: "step-003"},
			}, WithSkillVersion(cSkillVersion))
		},
		sent: func(t testing.TB, body map[string]any) {
			t.Helper()
			require.Equal(t, map[string]any{
				"ops": []any{
					map[string]any{"op": "edit_criterion", "stepId": "step-001", "criterion": "At least three hotels are found."},
					map[string]any{"op": "reorder", "stepId": "step-002", "position": float64(2)},
					map[string]any{"op": "retype", "stepId": "step-002", "kind": "description"},
					map[string]any{"op": "remove", "stepId": "step-003"},
				},
				"version": cSkillVersion,
			}, body)
		},
		maps: func(t testing.TB, r any) {
			t.Helper()
			preview := as[*SkillEditPreview](t, r)
			require.Equal(t, skillFixture(t, "POST /v1/skills/{id}/edit"), jsonValue(t, preview))
			assert.Nil(t, preview.Errors)
			assert.Nil(t, preview.Steps[0].DependsOn)
		},
	},
	"Skills.CommitEdit": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Skills.CommitEdit(ctx, cSkill, []SkillEditOp{{Op: SkillEditRemove, StepID: "step-003"}})
		},
		sent: func(t testing.TB, body map[string]any) {
			t.Helper()
			require.Equal(t, map[string]any{"ops": []any{map[string]any{"op": "remove", "stepId": "step-003"}}}, body)
		},
		maps: mapsSkillFixture("POST /v1/skills/{id}/edit/commit"),
	},
	"Skills.ExtractSubprocedure": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Skills.ExtractSubprocedure(ctx, cSkill, []string{"step-001", "step-002"}, WithSubprocedureName("search-and-book"))
		},
		sent: func(t testing.TB, body map[string]any) {
			t.Helper()
			require.Equal(t, map[string]any{"stepIds": []any{"step-001", "step-002"}, "name": "search-and-book"}, body)
		},
		maps: mapsSkillFixture("POST /v1/skills/{id}/extract-subprocedure"),
	},

	// Workspace
	"Workspace.Create": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Workspace.Create(ctx, CreateWorkspaceInput{Name: "travel-agents", DeleteAfterMinutes: ptrTo(60)})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"name": "travel-agents", "deleteAfterMinutes": float64(60)}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &Workspace{
				ID: cWS2, Name: "travel-agents", Status: "pending", DeleteAt: flexTime(t, "2026-08-26T10:15:30Z"),
			}, r)
		},
	},
	"Workspace.List": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.List(ctx) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, []Workspace{
				{ID: cWS, Name: "default", Status: "active", Role: WorkspaceRoleOwner, DBMode: DatabaseModeManaged},
				{ID: cWS2, Name: "travel-agents", DBMode: DatabaseModeExternal},
			}, r)
		},
	},
	"Workspace.Get": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.Get(ctx) },
		maps: func(t testing.TB, r any) {
			days := 30
			require.Equal(t, &Workspace{
				ID: cWS, Name: "default", Status: "error", StatusMessage: "The database did not answer.",
				DBMode: DatabaseModeManaged, CreatedAt: flexTime(t, cT1),
				DeleteAt: flexTime(t, "2026-08-26T10:15:30Z"), ManagedDBInactivityDays: &days,
			}, r)
		},
	},
	"Workspace.Rename": {
		call: func(ctx context.Context, c *Client) (any, error) { return nil, c.Workspace.Rename(ctx, "travel") },
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"name": "travel"}, body)
		},
	},
	"Workspace.Delete": {
		call: func(ctx context.Context, c *Client) (any, error) { return nil, c.Workspace.Delete(ctx) },
	},
	"Workspace.Provision": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Workspace.Provision(ctx, WithRestoreFromArchive("Jm9xk2Lr0a8Q"))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"restoreFromArchive": "Jm9xk2Lr0a8Q"}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &ProvisionResult{Status: "restoring"}, r)
		},
	},
	"Workspace.Reprovision": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Workspace.Reprovision(ctx, WithRestoreFromArchive("Jm9xk2Lr0a8Q"))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"restoreFromArchive": "Jm9xk2Lr0a8Q"}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &ProvisionResult{
				Status: "provisioning", Retry: true, Message: "The database is still starting. Call again to continue.",
			}, r)
		},
	},
	"Workspace.ListArchives": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.ListArchives(ctx) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, []WorkspaceArchive{{
				ID: "Jm9xk2Lr0a8Q", CreatedAt: flexTime(t, "2026-10-01T03:00:00Z"),
				ExpiresAt: flexTime(t, "2026-10-31T03:00:00Z"), Nodes: 1520, Relationships: 3410,
			}}, r)
		},
	},
	"Workspace.ListMembers": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.ListMembers(ctx) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, []WorkspaceMember{
				{ID: cAlice, Email: "alice@example.com", Name: "Alice", Role: WorkspaceRoleOwner, JoinedAt: flexTime(t, cT1)},
				{ID: cIvy, Role: WorkspaceRoleDeveloper, JoinedAt: flexTime(t, cT2)},
				{ID: "auth0|65f1c2d4e5f6a7b8c9d0e1f3", Email: "grace@example.com", Name: "Grace"},
			}, r)
		},
	},
	"Workspace.InviteMember": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Workspace.InviteMember(ctx, InviteMemberInput{Role: WorkspaceRoleDeveloper, Email: "ivy@example.com"})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"email": "ivy@example.com", "role": "developer"}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &MemberInvite{
				Status: "invited",
				Invitation: &WorkspaceInvitation{
					ID: cInv, WorkspaceID: cWS, WorkspaceName: "default", Email: "ivy@example.com",
					Role: WorkspaceRoleDeveloper, Status: "pending", InvitedBy: cAlice, InvitedByName: "Alice",
					CreatedAt: flexTime(t, "2026-10-16T12:00:00Z"), ExpiresAt: flexTime(t, "2026-10-23T12:00:00Z"),
				},
				InviteToken: "inv_3f9a6c0d2b7e4f18a5c1",
				InviteURL:   "https://memory.neo4jlabs.com/invite/inv_3f9a6c0d2b7e4f18a5c1",
			}, r)
		},
	},
	"Workspace.RemoveMember": {
		call: func(ctx context.Context, c *Client) (any, error) { return nil, c.Workspace.RemoveMember(ctx, cIvy) },
	},
	"Workspace.ListInvitations": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.ListInvitations(ctx) },
		maps: func(t testing.TB, r any) {
			invitations := as[[]WorkspaceInvitation](t, r)
			require.Len(t, invitations, 2)
			require.Equal(t, []string{cInv, cInv2}, []string{invitations[0].ID, invitations[1].ID})
			require.Equal(t, []string{"", cIvy, "viewer", "expired"},
				[]string{invitations[1].Email, invitations[1].InviteeUserID, string(invitations[1].Role), invitations[1].Status})
		},
	},
	"Workspace.RevokeInvitation": {
		call: func(ctx context.Context, c *Client) (any, error) { return nil, c.Workspace.RevokeInvitation(ctx, cInv) },
	},
	"Workspace.ListMyInvitations": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.ListMyInvitations(ctx) },
		maps: func(t testing.TB, r any) {
			i := first[WorkspaceInvitation](t, r)
			require.Equal(t, []string{cInv, cWS2, "travel-agents", "pending"}, []string{i.ID, i.WorkspaceID, i.WorkspaceName, i.Status})
		},
	},
	"Workspace.AcceptInvitation": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.AcceptInvitation(ctx, cInv) },
		maps: func(t testing.TB, r any) {
			i := as[*WorkspaceInvitation](t, r)
			require.Equal(t, []string{cInv, cWS2, "accepted", "developer"}, []string{i.ID, i.WorkspaceID, i.Status, string(i.Role)})
		},
	},
	"Workspace.DeclineInvitation": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return nil, c.Workspace.DeclineInvitation(ctx, cInv)
		},
	},
	"Workspace.Leave": {
		call: func(ctx context.Context, c *Client) (any, error) { return nil, c.Workspace.Leave(ctx, cWS2) },
	},
	"Workspace.GetDatabase": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.GetDatabase(ctx) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, &DatabaseConfig{
				Mode: DatabaseModeManaged,
				Connections: &DatabaseConnections{RW: &DatabaseConnection{
					URI: "neo4j+s://abc123.databases.neo4j.io", Database: "neo4j", Username: "ws_rw",
				}},
			}, r)
		},
	},
	"Workspace.SwitchDatabase": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Workspace.SwitchDatabase(ctx, DatabaseModeExternal, WithDatabaseConnection(externalDatabase))
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"mode": "external",
				"connection": map[string]any{
					"uri": "neo4j+s://db.example.com", "username": "nams", "password": "external-password", "database": "memory",
				},
			}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &DatabaseSwitch{Mode: DatabaseModeManaged, Status: "active", Reused: true}, r)
		},
	},
	"Workspace.TestDatabaseConnection": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Workspace.TestDatabaseConnection(ctx, DatabaseConnectionInput{
				URI: "neo4j+s://db.example.com", Username: "nams", Password: "external-password",
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"uri": "neo4j+s://db.example.com", "username": "nams", "password": "external-password"}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &DatabaseConnectionTest{Error: "connection failed"}, r)
		},
	},
	"Workspace.RevealDatabaseCredentials": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.RevealDatabaseCredentials(ctx) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, &DatabaseConfig{
				Mode: DatabaseModeExternal,
				Connection: &DatabaseConnection{
					URI: "neo4j+s://db.example.com", Database: "memory", Username: "nams", Password: "fixture-password",
				},
			}, r)
		},
	},
	"Workspace.GetResolutionConfig": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.GetResolutionConfig(ctx) },
		maps: func(t testing.TB, r any) {
			require.Equal(t, resolutionConfig(0.78, true, 4), r)
		},
	},
	"Workspace.SetResolutionConfig": {
		call: func(ctx context.Context, c *Client) (any, error) {
			review, topK, corefMerge, vectorOverfetch := 0.8, 25, false, 6
			return c.Workspace.SetResolutionConfig(ctx, ResolutionConfig{
				ReviewThreshold: &review, TopK: &topK, CorefMerge: &corefMerge, VectorOverfetch: &vectorOverfetch,
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"review_threshold": 0.8, "top_k": float64(25), "coref_merge": false, "vector_overfetch": float64(6),
			}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, resolutionConfig(0.8, false, 6), r)
		},
	},
	"Workspace.GetRelationsConfig": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Workspace.GetRelationsConfig(ctx) },
		maps: func(t testing.TB, r any) {
			enabled, minConfidence := true, 0.5
			require.Equal(t, &RelationsConfig{
				Enabled:               &enabled,
				AllowedTypes:          []string{"WORKS_AT", "LOCATED_IN"},
				FallbackType:          "RELATED_TO",
				MinConfidence:         &minConfidence,
				CustomDescriptions:    relationDescriptions,
				OntologyTypes:         []string{"STAYS_AT"},
				EffectiveAllowedTypes: []string{"WORKS_AT", "LOCATED_IN", "STAYS_AT"},
			}, r)
		},
	},
	"Reviews.List": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reviews.List(ctx, WithReviewStatus(ReviewsPending), WithReviewBand(ReviewBandSimilarity), WithReviewLimit(2), WithReviewOffset(4))
		},
		query: map[string]string{"status": "pending", "band": "similarity", "limit": "2", "offset": "4"},
		maps: func(t testing.TB, r any) {
			page := as[*ReviewPage](t, r)
			require.Len(t, page.Pairs, 2)
			require.Equal(t, ReviewPair{
				PairID: cPair, SourceID: cEnt4, SourceName: "Alice Smith", SourceType: "PERSON",
				TargetID: cEnt1, TargetName: "Alice", TargetType: "PERSON",
				Confidence: 0.86, Method: "fuzzy", Evidence: "Same first name, same trip",
				CreatedAt: *flexTime(t, cT1), Status: ReviewPairPending, RelatedPairs: 1, MergeRelCount: 2,
			}, page.Pairs[0])
			require.True(t, page.Truncated)
		},
	},
	"Reviews.GetStats": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Reviews.GetStats(ctx) },
		maps: func(t testing.TB, r any) {
			stats := as[*ReviewStats](t, r)
			require.Equal(t, ReviewCounts{
				Pending: 2, Confirmed: 3, Rejected: 1, Skipped: 1, PendingTypeConflict: 1, PendingSimilarity: 1,
			}, stats.Counts)
			require.Equal(t, []ReviewTypeConflict{{SourceType: "PERSON", TargetType: "ORGANIZATION", Count: 1}}, stats.TopTypeConflicts)
			require.Len(t, stats.ConfidenceDistribution, 7)
			require.Equal(t, ReviewConfidenceBucket{Threshold: 0.99, AtOrAbove: 1}, stats.ConfidenceDistribution[0])
		},
	},
	"Reviews.Decide": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Reviews.Decide(ctx, cEnt4, cEnt1, ReviewConfirm, WithResolvedType("PERSON"))
		},
		path: "/v1/reviews/" + cPair + "/decision",
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"sourceId": cEnt4, "targetId": cEnt1, "action": "confirm", "resolvedType": "PERSON"}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &ReviewDecision{
				Status: ReviewPairConfirmed, SourceID: cEnt4, TargetID: cEnt1, MergedInto: cEnt1, ResolvedType: "PERSON", ReviewedBy: cAlice,
			}, as[*ReviewDecision](t, r))
		},
	},
	"Reviews.Reopen": {
		call: func(ctx context.Context, c *Client) (any, error) { return c.Reviews.Reopen(ctx, cEnt4, cEnt1) },
		path: "/v1/reviews/" + cPair + "/reopen",
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{"sourceId": cEnt4, "targetId": cEnt1}, body)
		},
		maps: func(t testing.TB, r any) {
			require.Equal(t, &ReopenedReview{
				Status: ReviewPairPending, SourceID: cEnt4, TargetID: cEnt1, ReversedMerge: true,
			}, as[*ReopenedReview](t, r))
		},
	},
	"Workspace.SetRelationsConfig": {
		call: func(ctx context.Context, c *Client) (any, error) {
			return c.Workspace.SetRelationsConfig(ctx, RelationsConfig{
				AllowedTypes:          []string{"WORKS_AT"},
				CustomDescriptions:    relationDescriptions,
				OntologyTypes:         []string{"STAYS_AT"},
				EffectiveAllowedTypes: []string{"WORKS_AT", "STAYS_AT"},
			})
		},
		sent: func(t testing.TB, body map[string]any) {
			require.Equal(t, map[string]any{
				"allowed_types":       []any{"WORKS_AT"},
				"custom_descriptions": map[string]any{"WORKS_AT": "Employment, current or past", "located-in": "Kept as written"},
			}, body)
		},
		maps: func(t testing.TB, r any) {
			cfg := as[*RelationsConfig](t, r)
			require.Equal(t, []string{"WORKS_AT"}, cfg.AllowedTypes)
			require.Equal(t, []string{"WORKS_AT", "STAYS_AT"}, cfg.EffectiveAllowedTypes)
		},
	},
}

// resolutionConfig is the resolution fixture, with its review threshold.
func resolutionConfig(review float64, corefMerge bool, vectorOverfetch int) *ResolutionConfig {
	enabled, typeStrict, topK := true, true, 25
	autoMerge, embedding, fuzzy, fuzzyMin, semanticMin := 0.92, 0.6, 0.4, 0.5, 0.55
	return &ResolutionConfig{
		Enabled: &enabled, AutoMergeThreshold: &autoMerge, ReviewThreshold: &review, EmbeddingWeight: &embedding,
		FuzzyWeight: &fuzzy, FuzzyMinScore: &fuzzyMin, SemanticMinScore: &semanticMin, TopK: &topK, TypeStrict: &typeStrict,
		CorefMerge: &corefMerge, VectorOverfetch: &vectorOverfetch,
	}
}

// mapsSkillFixture asserts that the result holds each field of the
// fixture's body that is not null, under the json tag of its snake_case name.
func mapsSkillFixture(operation string) func(t testing.TB, result any) {
	return func(t testing.TB, result any) {
		t.Helper()
		require.Equal(t, skillFixture(t, operation), jsonValue(t, result))
	}
}

// skillFixture is the fixture's body with snake_case names and no nulls.
func skillFixture(t testing.TB, operation string) any {
	t.Helper()
	f, err := readFixture(operation)
	require.NoError(t, err)
	var body any
	require.NoError(t, json.Unmarshal(f.Body, &body))
	return withoutNulls(body, snakeCase)
}

// jsonValue is v as its JSON text decodes, without nulls.
func jsonValue(t testing.TB, v any) any {
	t.Helper()
	text, err := json.Marshal(v)
	require.NoError(t, err)
	var out any
	require.NoError(t, json.Unmarshal(text, &out))
	return withoutNulls(out, func(name string) string { return name })
}

func withoutNulls(v any, name func(string) string) any {
	switch v := v.(type) {
	case map[string]any:
		out := make(map[string]any, len(v))
		for k, item := range v {
			if item != nil {
				out[name(k)] = withoutNulls(item, name)
			}
		}
		return out
	case []any:
		out := make([]any, 0, len(v))
		for _, item := range v {
			out = append(out, withoutNulls(item, name))
		}
		return out
	default:
		return v
	}
}

func ptrTo[T any](v T) *T { return &v }

func snakeCase(name string) string {
	if name == "$schema" {
		return "schema"
	}
	var b strings.Builder
	for _, r := range name {
		if r >= 'A' && r <= 'Z' {
			b.WriteByte('_')
			r += 'a' - 'A'
		}
		b.WriteRune(r)
	}
	return b.String()
}

func TestEachMethodThatCoverageMapsForGoHasAContractTest(t *testing.T) {
	mapped := contractCoverage(t, "go")
	want := make([]string, 0, len(mapped))
	for m := range mapped {
		want = append(want, m)
	}
	got := make([]string, 0, len(contractCases))
	for m := range contractCases {
		got = append(got, m)
	}
	assert.ElementsMatch(t, want, got)
}

func TestNoOntologyMethodIsOneThatCoverageDoesNotMapForGo(t *testing.T) {
	// A method that sends two operations has a test for each, named after its
	// operation.
	mapped := map[string]bool{}
	for test := range contractCoverage(t, "go") {
		method, _, _ := strings.Cut(test, " (")
		mapped[method] = true
	}
	ontology := reflect.TypeOf(&OntologyClient{})
	require.Positive(t, ontology.NumMethod())
	var unmapped []string
	for i := range ontology.NumMethod() {
		if name := "Ontology." + ontology.Method(i).Name; !mapped[name] {
			unmapped = append(unmapped, name)
		}
	}
	assert.Empty(t, unmapped)
}

func TestContract(t *testing.T) {
	c := loadContract(t)
	mapped := contractCoverage(t, "go")
	for name, cc := range contractCases {
		t.Run(name, func(t *testing.T) {
			check := func(t testing.TB) { checkContract(t, c, mapped[name], cc) }
			if cc.gap != "" {
				expectGap(t, cc.gap, check)
				return
			}
			check(t)
		})
	}
}

func checkContract(t testing.TB, c *contract, operation string, cc contractCase) {
	t.Helper()
	require.NotEmpty(t, operation, "coverage.json maps no operation to this method")
	stub := startContractStub(t, c)
	client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
	require.NoError(t, err)
	result, err := cc.call(context.Background(), client)
	require.NoError(t, err, "call")
	requests := stub.captured()
	require.NotEmpty(t, requests, "the method sent no request")
	require.Equal(t, operation, c.operationOf(requests[0]))
	for _, req := range requests {
		require.Emptyf(t, c.validateRequest(req), "%s %s does not match the spec", req.Method, req.Path)
	}
	if cc.sent != nil {
		cc.sent(t, as[map[string]any](t, requests[0].Body))
	}
	if cc.query != nil {
		require.Equal(t, cc.query, requests[0].Query)
	}
	if cc.path != "" {
		require.Equal(t, cc.path, requests[0].Path)
	}
	f, err := readFixture(operation)
	require.NoError(t, err)
	require.Empty(t, c.validateResponse(operation, f.Status, f.Body), "the fixture does not match the spec")
	if cc.maps != nil {
		cc.maps(t, result)
	}
}

// gapT runs a check that is expected to fail: it records failures instead of
// reporting them, and stops the check at the first fatal one.
type gapT struct {
	testing.TB
	mu     sync.Mutex
	failed []string
}

func (g *gapT) record(msg string) {
	g.mu.Lock()
	defer g.mu.Unlock()
	g.failed = append(g.failed, msg)
}

func (*gapT) Helper() {}
func (g *gapT) Fail() { g.record("failed") }
func (g *gapT) Failed() bool {
	g.mu.Lock()
	defer g.mu.Unlock()
	return len(g.failed) > 0
}
func (g *gapT) Error(args ...any)                 { g.record(fmt.Sprint(args...)) }
func (g *gapT) Errorf(format string, args ...any) { g.record(fmt.Sprintf(format, args...)) }
func (g *gapT) FailNow()                          { g.record("failed"); runtime.Goexit() }
func (g *gapT) Fatal(args ...any)                 { g.record(fmt.Sprint(args...)); runtime.Goexit() }
func (g *gapT) Fatalf(format string, args ...any) {
	g.record(fmt.Sprintf(format, args...))
	runtime.Goexit()
}

// expectGap passes when check fails, because of the gap that plan item fixes,
// and fails when check passes, so that the item's PR removes the marker.
func expectGap(t *testing.T, item string, check func(testing.TB)) {
	t.Helper()
	g := &gapT{TB: t}
	done := make(chan struct{})
	go func() {
		defer close(done)
		check(g)
	}()
	<-done
	require.Truef(t, g.Failed(), "passes, so the gap that %s fixes is gone: remove the gap marker", item)
	t.Logf("expected to fail until %s: %s", item, gapReason(g.failed[0]))
}

// gapReason is the first lines of a testify failure, from its Error field,
// on one line.
func gapReason(failure string) string {
	if _, after, found := strings.Cut(failure, "Error:"); found {
		failure = after
	}
	if before, _, found := strings.Cut(failure, "Schema:"); found {
		failure = before
	}
	failure = strings.Join(strings.Fields(failure), " ")
	if len(failure) > 200 {
		return failure[:200] + "..."
	}
	return failure
}

// The reads that NAMS cuts off at a limit, or at its default when none is
// sent, report that they may have been cut off.
func TestTruncatedReads(t *testing.T) {
	c := loadContract(t)
	tests := map[string]struct {
		call          func(ctx context.Context, client *Client) (any, error)
		wantQuery     map[string]string
		wantTruncated bool
	}{
		"GetConversation at its limit": {
			call: func(ctx context.Context, client *Client) (any, error) {
				return client.ShortTerm.GetConversation(ctx, cConv, WithLimit(2))
			},
			wantQuery:     map[string]string{"limit": "2"},
			wantTruncated: true,
		},
		"GetConversation below NAMS's default of 50": {
			call: func(ctx context.Context, client *Client) (any, error) {
				return client.ShortTerm.GetConversation(ctx, cConv)
			},
			wantQuery: map[string]string{},
		},
		"GetEntityGraph as NAMS says, below its default of 250": {
			call: func(ctx context.Context, client *Client) (any, error) {
				return client.LongTerm.GetEntityGraph(ctx)
			},
			wantQuery:     map[string]string{},
			wantTruncated: true,
		},
		"Reviews.List below NAMS's default of 50": {
			call: func(ctx context.Context, client *Client) (any, error) {
				return client.Reviews.List(ctx)
			},
			wantQuery: map[string]string{},
		},
	}
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			stub := startContractStub(t, c)
			client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
			require.NoError(t, err)

			result, err := tt.call(context.Background(), client)

			require.NoError(t, err)
			requests := stub.captured()
			require.Len(t, requests, 1)
			require.Empty(t, c.validateRequest(requests[0]))
			assert.Equal(t, tt.wantQuery, requests[0].Query)
			assert.Equal(t, tt.wantTruncated, field(t, result, "Truncated"))
		})
	}
}

func TestReviewsDecideSendsEachActionWithItsOwnField(t *testing.T) {
	c := loadContract(t)
	tests := map[string]struct {
		action ReviewAction
		opt    DecideReviewOption
		want   map[string]any
	}{
		"merge_into": {action: ReviewMergeInto, opt: WithMergeInto(cEnt3), want: map[string]any{"mergeInto": cEnt3}},
		"skip":       {action: ReviewSkip, opt: WithSkipReason("Could be either"), want: map[string]any{"skipReason": "Could be either"}},
	}
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			stub := startContractStub(t, c)
			client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
			require.NoError(t, err)

			_, err = client.Reviews.Decide(context.Background(), cEnt4, cEnt1, tt.action, tt.opt)

			require.NoError(t, err)
			requests := stub.captured()
			require.Len(t, requests, 1)
			assert.Equal(t, "/v1/reviews/"+cPair+"/decision", requests[0].Path)
			want := map[string]any{"sourceId": cEnt4, "targetId": cEnt1, "action": string(tt.action)}
			for k, v := range tt.want {
				want[k] = v
			}
			assert.Equal(t, want, requests[0].Body)
			assert.Empty(t, c.validateRequest(requests[0]))
		})
	}
}

func TestSearchMessagesWithASessionAndAUserSearchesThroughMessagesSearch(t *testing.T) {
	c := loadContract(t)
	stub := startContractStub(t, c)
	client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
	require.NoError(t, err)

	messages, err := client.ShortTerm.SearchMessages(context.Background(), "hotels",
		WithSessionID(cConv), WithSearchLimit(5), WithUserID("alice"))

	require.NoError(t, err)
	requests := stub.captured()
	require.Len(t, requests, 1)
	// The session's route takes no user; POST /v1/messages/search takes both.
	assert.Equal(t, "POST /v1/messages/search", c.operationOf(requests[0]))
	assert.Empty(t, c.validateRequest(requests[0]))
	assert.Equal(t, map[string]any{"query": "hotels", "limit": float64(5), "conversationId": cConv, "userId": "alice"}, requests[0].Body)
	assert.Equal(t, cMsg1, first[Message](t, messages).ID)
}

// A paged read without a limit sends none, and reads the one page that NAMS
// returns at its default size.
func TestPagedReadsWithoutALimitSendNone(t *testing.T) {
	c := loadContract(t)
	tests := map[string]struct {
		call      func(ctx context.Context, client *Client) (any, error)
		wantItems string
	}{
		"ListConversations": {
			call: func(ctx context.Context, client *Client) (any, error) {
				return client.ShortTerm.ListConversations(ctx, 0)
			},
			wantItems: "Conversations",
		},
		"ListTraces": {
			call: func(ctx context.Context, client *Client) (any, error) {
				return client.Reasoning.ListTraces(ctx)
			},
			wantItems: "Traces",
		},
	}
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			stub := startContractStub(t, c)
			client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
			require.NoError(t, err)

			page, err := tt.call(context.Background(), client)

			require.NoError(t, err)
			requests := stub.captured()
			require.Len(t, requests, 1)
			assert.Empty(t, requests[0].Query)
			assert.Len(t, field(t, page, tt.wantItems), 1)
		})
	}
}

func TestMergeDuplicateEntitiesSendsOneOperationAfterTheOther(t *testing.T) {
	const merge, update = "POST /v1/entities/{id}/merge", "PUT /v1/entities/{id}"
	tests := map[string]struct {
		target     string
		opts       []MergeDuplicateEntitiesOption
		operations []string
		paths      []string
		bodies     []map[string]any
		wantName   string
	}{
		"merges and returns the entity that remains": {
			target:     cEnt1,
			operations: []string{merge},
			paths:      []string{"/v1/entities/" + cEnt2 + "/merge"},
			bodies:     []map[string]any{{"targetId": cEnt1}},
			wantName:   "Alice",
		},
		// NAMS may resolve the target to its canonical entity: the PUT names that one.
		"names the entity that remains with a PUT": {
			target:     cEnt3,
			opts:       []MergeDuplicateEntitiesOption{WithCanonicalName("Alice Smith")},
			operations: []string{merge, update},
			paths:      []string{"/v1/entities/" + cEnt2 + "/merge", "/v1/entities/" + cEnt1},
			bodies:     []map[string]any{{"targetId": cEnt3}, {"name": "Alice Smith"}},
			wantName:   "Alice Smith",
		},
	}
	c := loadContract(t)
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			stub := startContractStub(t, c)
			client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
			require.NoError(t, err)

			e, err := client.LongTerm.MergeDuplicateEntities(context.Background(), cEnt2, tt.target, tt.opts...)

			require.NoError(t, err)
			requests := stub.captured()
			operations := make([]string, 0, len(requests))
			paths := make([]string, 0, len(requests))
			bodies := make([]map[string]any, 0, len(requests))
			for _, req := range requests {
				require.Empty(t, c.validateRequest(req))
				operations = append(operations, c.operationOf(req))
				paths = append(paths, req.Path)
				bodies = append(bodies, as[map[string]any](t, req.Body))
			}
			assert.Equal(t, tt.operations, operations)
			assert.Equal(t, tt.paths, paths)
			assert.Equal(t, tt.bodies, bodies)
			assert.Equal(t, cEnt1, e.ID)
			assert.Equal(t, tt.wantName, e.Name)
		})
	}
}

// The coverage manifest maps POST /v1/reasoning/steps to Reasoning.RecordStep.
func TestAddStepSendsTheStepUnderItsTrace(t *testing.T) {
	c := loadContract(t)
	stub := startContractStub(t, c)
	client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
	require.NoError(t, err)

	step, err := client.Reasoning.AddStep(context.Background(), cTrace,
		WithThought("Look up hotels"), WithAction("search_hotels"), WithObservation("Found 3 hotels"))

	require.NoError(t, err)
	requests := stub.captured()
	require.Len(t, requests, 1)
	assert.Equal(t, "POST /v1/reasoning/steps", c.operationOf(requests[0]))
	require.Empty(t, c.validateRequest(requests[0]))
	assert.Equal(t, map[string]any{
		"traceId":     cTrace,
		"reasoning":   "Look up hotels",
		"actionTaken": "search_hotels",
		"result":      "Found 3 hotels",
	}, requests[0].Body)
	assert.Equal(t, &ReasoningStep{
		ID:          cStep,
		TraceID:     cTrace,
		SessionID:   cConv,
		StepNumber:  1,
		Thought:     "Look up hotels",
		Action:      "search_hotels",
		Observation: "Found 3 hotels",
	}, step)
}

func TestAddStepRefusesAStepWithNoThoughtOrActionBeforeAnyRequest(t *testing.T) {
	tests := map[string]struct {
		opts    []AddStepOption
		missing string
	}{
		"no thought":    {opts: []AddStepOption{WithAction("search_hotels")}, missing: "thought"},
		"empty thought": {opts: []AddStepOption{WithThought(""), WithAction("search_hotels")}, missing: "thought"},
		"no action":     {opts: []AddStepOption{WithThought("Look up hotels")}, missing: "action"},
		"empty action":  {opts: []AddStepOption{WithThought("Look up hotels"), WithAction("")}, missing: "action"},
	}
	c := loadContract(t)
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			stub := startContractStub(t, c)
			client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
			require.NoError(t, err)

			_, err = client.Reasoning.AddStep(context.Background(), cTrace, tt.opts...)

			var invalid *ValidationError
			require.ErrorAs(t, err, &invalid)
			assert.Contains(t, err.Error(), tt.missing)
			assert.Empty(t, stub.captured())
		})
	}
}

func TestWorkspaceRefusesACallWithoutWhatNAMSRequiresBeforeAnyRequest(t *testing.T) {
	tests := map[string]struct {
		call    func(ctx context.Context, c *Client) error
		missing string
	}{
		"InviteMember with neither email nor user id": {
			call: func(ctx context.Context, c *Client) error {
				_, err := c.Workspace.InviteMember(ctx, InviteMemberInput{Role: WorkspaceRoleDeveloper})
				return err
			},
			missing: "user_id",
		},
		"InviteMember with both email and user id": {
			call: func(ctx context.Context, c *Client) error {
				_, err := c.Workspace.InviteMember(ctx, InviteMemberInput{Role: WorkspaceRoleDeveloper, Email: "ivy@example.com", UserID: cIvy})
				return err
			},
			missing: "user_id",
		},
		"SwitchDatabase to external without its connection": {
			call: func(ctx context.Context, c *Client) error {
				_, err := c.Workspace.SwitchDatabase(ctx, DatabaseModeExternal)
				return err
			},
			missing: "connection",
		},
	}
	c := loadContract(t)
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			stub := startContractStub(t, c)
			client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
			require.NoError(t, err)

			err = tt.call(context.Background(), client)

			var invalid *ValidationError
			require.ErrorAs(t, err, &invalid)
			assert.Contains(t, err.Error(), tt.missing)
			assert.Empty(t, stub.captured())
		})
	}
}

func TestSwitchDatabaseReadsThe202OfAManagedDatabaseThatIsStillStarting(t *testing.T) {
	accepted := []byte(`{"mode":"managed","status":"provisioning","retry":true,` +
		`"message":"Switched to managed; the database is still starting. Call POST /v1/workspace/provision to continue."}`)
	require.Empty(t, loadContract(t).validateResponse("PUT /v1/workspace/database", http.StatusAccepted, accepted))
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(http.StatusAccepted)
		_, err := w.Write(accepted)
		assert.NoError(t, err)
	}))
	t.Cleanup(server.Close)
	client, err := New(WithEndpoint(server.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
	require.NoError(t, err)

	got, err := client.Workspace.SwitchDatabase(context.Background(), DatabaseModeManaged)

	require.NoError(t, err)
	assert.Equal(t, &DatabaseSwitch{
		Mode: DatabaseModeManaged, Status: "provisioning", Retry: true,
		Message: "Switched to managed; the database is still starting. Call POST /v1/workspace/provision to continue.",
	}, got)
}

func TestWorkspaceSendsWhatACallLeavesOptional(t *testing.T) {
	tests := map[string]struct {
		call     func(ctx context.Context, c *Client) error
		wantBody map[string]any
	}{
		"InviteMember by user id": {
			call: func(ctx context.Context, c *Client) error {
				_, err := c.Workspace.InviteMember(ctx, InviteMemberInput{Role: WorkspaceRoleViewer, UserID: cIvy})
				return err
			},
			wantBody: map[string]any{"user_id": cIvy, "role": "viewer"},
		},
		"SwitchDatabase to managed": {
			call: func(ctx context.Context, c *Client) error {
				_, err := c.Workspace.SwitchDatabase(ctx, DatabaseModeManaged)
				return err
			},
			wantBody: map[string]any{"mode": "managed"},
		},
		"Provision without a snapshot": {
			call: func(ctx context.Context, c *Client) error {
				_, err := c.Workspace.Provision(ctx)
				return err
			},
			wantBody: map[string]any{},
		},
	}
	c := loadContract(t)
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			stub := startContractStub(t, c)
			client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
			require.NoError(t, err)

			require.NoError(t, tt.call(context.Background(), client))

			requests := stub.captured()
			require.Len(t, requests, 1)
			require.Empty(t, c.validateRequest(requests[0]))
			assert.Equal(t, tt.wantBody, requests[0].Body)
		})
	}
}

func TestMinutesOutsideTheRangeOfNAMSAreRefusedBeforeAnyRequest(t *testing.T) {
	c := loadContract(t)
	tests := map[string]struct {
		call func(ctx context.Context, c *Client, minutes int) error
		want string
	}{
		"CreateAPIKey": {
			call: func(ctx context.Context, c *Client, minutes int) error {
				_, err := c.Auth.CreateAPIKey(ctx, CreateAPIKeyInput{
					Label: "ci", Category: APIKeyCategoryAdmin, ExpiresInMinutes: ptrTo(minutes),
				})
				return err
			},
			want: `method "create_api_key" needs "expires_in_minutes" from 5 to 1440 on the REST transport: NAMS requires it`,
		},
		"Workspace.Create": {
			call: func(ctx context.Context, c *Client, minutes int) error {
				_, err := c.Workspace.Create(ctx, CreateWorkspaceInput{Name: "travel", DeleteAfterMinutes: ptrTo(minutes)})
				return err
			},
			want: `method "create_workspace" needs "delete_after_minutes" from 5 to 1440 on the REST transport: NAMS requires it`,
		},
	}
	for name, tt := range tests {
		for _, minutes := range []int{-5, 0, 4, 1441} {
			t.Run(name+" "+strconv.Itoa(minutes), func(t *testing.T) {
				stub := startContractStub(t, c)
				client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
				require.NoError(t, err)

				err = tt.call(context.Background(), client, minutes)

				var invalid *ValidationError
				require.ErrorAs(t, err, &invalid)
				require.EqualError(t, err, tt.want)
				assert.Empty(t, stub.captured())
			})
		}
	}
}

func TestMinutesAreSentOnlyWhenTheyAreSet(t *testing.T) {
	createKey := func(in CreateAPIKeyInput) func(ctx context.Context, c *Client) error {
		return func(ctx context.Context, c *Client) error { _, err := c.Auth.CreateAPIKey(ctx, in); return err }
	}
	createWorkspace := func(in CreateWorkspaceInput) func(ctx context.Context, c *Client) error {
		return func(ctx context.Context, c *Client) error { _, err := c.Workspace.Create(ctx, in); return err }
	}
	tests := map[string]struct {
		call func(ctx context.Context, c *Client) error
		want map[string]any
	}{
		"CreateAPIKey, the shortest lifetime": {
			call: createKey(CreateAPIKeyInput{Label: "ci", Category: APIKeyCategoryAdmin, ExpiresInMinutes: ptrTo(5)}),
			want: map[string]any{"label": "ci", "category": "admin", "expiresInMinutes": float64(5)},
		},
		"CreateAPIKey, the longest lifetime": {
			call: createKey(CreateAPIKeyInput{Label: "ci", Category: APIKeyCategoryAdmin, ExpiresInMinutes: ptrTo(1440)}),
			want: map[string]any{"label": "ci", "category": "admin", "expiresInMinutes": float64(1440)},
		},
		"CreateAPIKey, no lifetime, for a lifecycle key": {
			call: createKey(CreateAPIKeyInput{Label: "ci", Category: APIKeyCategoryLifecycle}),
			want: map[string]any{"label": "ci", "category": "lifecycle"},
		},
		"Workspace.Create, the shortest deadline": {
			call: createWorkspace(CreateWorkspaceInput{Name: "travel", DeleteAfterMinutes: ptrTo(5)}),
			want: map[string]any{"name": "travel", "deleteAfterMinutes": float64(5)},
		},
		"Workspace.Create, the longest deadline": {
			call: createWorkspace(CreateWorkspaceInput{Name: "travel", DeleteAfterMinutes: ptrTo(1440)}),
			want: map[string]any{"name": "travel", "deleteAfterMinutes": float64(1440)},
		},
		"Workspace.Create, no deadline": {
			call: createWorkspace(CreateWorkspaceInput{Name: "travel"}),
			want: map[string]any{"name": "travel"},
		},
	}
	c := loadContract(t)
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			stub := startContractStub(t, c)
			client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
			require.NoError(t, err)

			err = tt.call(context.Background(), client)

			require.NoError(t, err)
			requests := stub.captured()
			require.Len(t, requests, 1)
			assert.Equal(t, tt.want, requests[0].Body)
			assert.Empty(t, c.validateRequest(requests[0]))
		})
	}
}

func TestRelationshipConfidenceOutsideTheRangeOfNAMSIsRefusedBeforeAnyRequest(t *testing.T) {
	addWith := func(confidence float64) func(ctx context.Context, c *Client) error {
		return func(ctx context.Context, c *Client) error {
			_, err := c.LongTerm.AddRelationship(ctx, cEnt1, cEnt2, "VISITED", WithConfidence(confidence))
			return err
		}
	}
	bulkAddWith := func(confidence float64) func(ctx context.Context, c *Client) error {
		return func(ctx context.Context, c *Client) error {
			_, err := c.LongTerm.BulkAddRelationships(ctx, []NewRelationship{
				{SourceID: cEnt1, TargetID: cEnt2, RelationshipType: "VISITED", Confidence: ptrTo(0.8)},
				{SourceID: cEnt1, TargetID: cEnt3, RelationshipType: "admires", Confidence: ptrTo(confidence)},
			})
			return err
		}
	}
	tests := map[string]struct {
		call   func(ctx context.Context, c *Client) error
		method string
	}{
		"AddRelationship with 0":                    {call: addWith(0), method: "AddRelationship"},
		"AddRelationship below 0":                   {call: addWith(-0.5), method: "AddRelationship"},
		"AddRelationship above 1":                   {call: addWith(1.5), method: "AddRelationship"},
		"BulkAddRelationships with an item of 0":    {call: bulkAddWith(0), method: "BulkAddRelationships"},
		"BulkAddRelationships with an item below 0": {call: bulkAddWith(-0.5), method: "BulkAddRelationships"},
		"BulkAddRelationships with an item above 1": {call: bulkAddWith(1.5), method: "BulkAddRelationships"},
	}
	c := loadContract(t)
	for name, tt := range tests {
		t.Run(name, func(t *testing.T) {
			stub := startContractStub(t, c)
			client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
			require.NoError(t, err)

			err = tt.call(context.Background(), client)

			var invalid *ValidationError
			require.ErrorAs(t, err, &invalid)
			require.EqualError(t, err, tt.method+": confidence must be above 0 and at most 1")
			assert.Empty(t, stub.captured())
		})
	}
}

func TestRelationshipConfidenceOf1AndJustAbove0IsSent(t *testing.T) {
	c := loadContract(t)
	stub := startContractStub(t, c)
	client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
	require.NoError(t, err)
	ctx := context.Background()

	_, err = client.LongTerm.AddRelationship(ctx, cEnt1, cEnt2, "VISITED", WithConfidence(1))
	require.NoError(t, err)
	_, err = client.LongTerm.BulkAddRelationships(ctx, []NewRelationship{
		{SourceID: cEnt1, TargetID: cEnt2, RelationshipType: "VISITED", Confidence: ptrTo(1.0)},
		{SourceID: cEnt1, TargetID: cEnt3, RelationshipType: "admires", Confidence: ptrTo(0.001)},
	})
	require.NoError(t, err)

	requests := stub.captured()
	require.Len(t, requests, 2)
	assert.Equal(t, map[string]any{"sourceId": cEnt1, "targetId": cEnt2, "relationshipType": "VISITED", "confidence": float64(1)}, requests[0].Body)
	assert.Equal(t, map[string]any{"relationships": []any{
		map[string]any{"sourceId": cEnt1, "targetId": cEnt2, "relationshipType": "VISITED", "confidence": float64(1)},
		map[string]any{"sourceId": cEnt1, "targetId": cEnt3, "relationshipType": "admires", "confidence": 0.001},
	}}, requests[1].Body)
	for _, request := range requests {
		assert.Empty(t, c.validateRequest(request))
	}
}
