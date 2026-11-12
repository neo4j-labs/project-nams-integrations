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
	"fmt"
	"reflect"
	"runtime"
	"sort"
	"sync"
	"testing"
	"time"
)

func cid(n int) string { return fmt.Sprintf("3f2b8c1e-5d4a-4e7b-9c6f-0000000000%02d", n) }

var (
	cConv, cMsg1, cMsg2       = cid(1), cid(2), cid(3)
	cEnt1, cEnt2              = cid(11), cid(12)
	cStep, cTool              = cid(21), cid(22)
	cObs, cRefl, cRefl0, cKey = cid(31), cid(32), cid(33), cid(41)
	cRel, cWS                 = cid(61), cid(71)
	cT1                       = "2026-08-26T09:15:30Z"
	sentMetadata              = map[string]interface{}{"trip_id": "t-1"}
	returnedMetadata          = map[string]interface{}{"sourceApp": "docs"}
)

type contractCase struct {
	call func(ctx context.Context, c *Client) (interface{}, error)
	// maps asserts that the SDK maps the fixture into its result.
	maps func(t testing.TB, result interface{})
	// sent asserts on the body of the first request, beyond the spec.
	sent func(t testing.TB, body map[string]interface{})
	gap  string
}

func expectEqual(t testing.TB, what string, got, want interface{}) {
	t.Helper()
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("%s = %#v, want %#v", what, got, want)
	}
}

// field reads a field that the SDK type may not have yet.
func field(t testing.TB, value interface{}, name string) interface{} {
	t.Helper()
	v := reflect.Indirect(reflect.ValueOf(value))
	f := v.FieldByName(name)
	if !f.IsValid() {
		t.Fatalf("%s has no field %s", v.Type(), name)
	}
	return f.Interface()
}

func at(ft FlexTime) string { return ft.Time.UTC().Format(time.RFC3339) }

var contractCases = map[string]contractCase{
	// Short-term memory
	"ShortTerm.AddMessage": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.ShortTerm.AddMessage(ctx, cConv, RoleUser, "Find hotels in Zermatt", WithMetadata(sentMetadata))
		},
		sent: func(t testing.TB, body map[string]interface{}) {
			expectEqual(t, "metadata", body["metadata"], sentMetadata)
		},
		maps: func(t testing.TB, r interface{}) {
			m := r.(*Message)
			expectEqual(t, "message", []interface{}{m.ID, m.Role, m.ConversationID}, []interface{}{cMsg1, RoleUser, cConv})
			expectEqual(t, "metadata", m.Metadata, returnedMetadata)
		},
		gap: "F7",
	},
	"ShortTerm.GetConversation": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.ShortTerm.GetConversation(ctx, cConv)
		},
		maps: func(t testing.TB, r interface{}) {
			conv := r.(*Conversation)
			if len(conv.Messages) != 2 {
				t.Fatalf("messages = %d, want 2", len(conv.Messages))
			}
			expectEqual(t, "ids", []string{conv.Messages[0].ID, conv.Messages[1].ID}, []string{cMsg1, cMsg2})
			expectEqual(t, "timestamp", at(conv.Messages[0].Timestamp), cT1)
			expectEqual(t, "metadata", conv.Messages[0].Metadata, returnedMetadata)
		},
		gap: "B7, F7",
	},
	"ShortTerm.SearchMessages": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.ShortTerm.SearchMessages(ctx, "hotels", WithSessionID(cConv), WithSearchLimit(5))
		},
		maps: func(t testing.TB, r interface{}) {
			m := r.([]Message)[0]
			expectEqual(t, "id", m.ID, cMsg1)
			expectEqual(t, "metadata", m.Metadata, returnedMetadata)
		},
		gap: "F7",
	},
	"ShortTerm.CreateConversation": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.ShortTerm.CreateConversation(ctx, CreateConversationParams{UserID: "alice", Metadata: sentMetadata})
		},
		sent: func(t testing.TB, body map[string]interface{}) {
			expectEqual(t, "metadata", body["metadata"], sentMetadata)
		},
		maps: func(t testing.TB, r interface{}) {
			conv := r.(*Conversation)
			expectEqual(t, "conversation", []string{conv.ID, conv.UserID, conv.WorkspaceID}, []string{cConv, "alice", cWS})
			expectEqual(t, "metadata", conv.Metadata, returnedMetadata)
		},
		gap: "F7",
	},
	"ShortTerm.ListConversations": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.ShortTerm.ListConversations(ctx, 25)
		},
		maps: func(t testing.TB, r interface{}) {
			conv := r.([]Conversation)[0]
			expectEqual(t, "conversation", []string{conv.ID, conv.UserID, conv.Title}, []string{cConv, "alice", "Trip to Zermatt"})
			expectEqual(t, "metadata", conv.Metadata, returnedMetadata)
		},
		gap: "F7",
	},
	"ShortTerm.GetConversationMetadata": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.ShortTerm.GetConversationMetadata(ctx, cConv)
		},
		maps: func(t testing.TB, r interface{}) {
			conv := r.(*Conversation)
			expectEqual(t, "conversation", []string{conv.ID, conv.UserID, conv.WorkspaceID, at(conv.CreatedAt)}, []string{cConv, "alice", cWS, cT1})
			expectEqual(t, "metadata", conv.Metadata, returnedMetadata)
		},
		gap: "F7",
	},
	"ShortTerm.DeleteConversation": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return nil, c.ShortTerm.DeleteConversation(ctx, cConv)
		},
	},
	"ShortTerm.GetContext": {
		call: func(ctx context.Context, c *Client) (interface{}, error) { return c.ShortTerm.GetContext(ctx, cConv) },
		maps: func(t testing.TB, r interface{}) {
			ctx := r.(*ConversationContext)
			expectEqual(t, "recent message", ctx.RecentMessages[0].ID, cMsg2)
			expectEqual(t, "reflection", ctx.Reflections[0].ID, cRefl)
			expectEqual(t, "observation", ctx.Observations[0].ID, cObs)
			expectEqual(t, "source observations", field(t, ctx.Reflections[0], "SourceObsIDs"), []string{cObs})
			expectEqual(t, "source messages", field(t, ctx.Observations[0], "SourceMsgIDs"), []string{cMsg1, cMsg2})
		},
		gap: "B7",
	},
	"ShortTerm.BulkAddMessages": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.ShortTerm.BulkAddMessages(ctx, cConv, []BulkMessageInput{
				{Role: RoleUser, Content: "Find hotels in Zermatt", Metadata: sentMetadata},
				{Role: RoleAssistant, Content: "Here are three hotels."},
			})
		},
		sent: func(t testing.TB, body map[string]interface{}) {
			first := body["messages"].([]interface{})[0].(map[string]interface{})
			expectEqual(t, "metadata", first["metadata"], sentMetadata)
		},
		maps: func(t testing.TB, r interface{}) {
			messages := r.([]Message)
			expectEqual(t, "ids", []string{messages[0].ID, messages[1].ID}, []string{cMsg1, cMsg2})
			expectEqual(t, "metadata", messages[0].Metadata, returnedMetadata)
		},
		gap: "F7",
	},
	"ShortTerm.GetObservations": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.ShortTerm.GetObservations(ctx, cConv, 10)
		},
		maps: func(t testing.TB, r interface{}) {
			o := r.([]Observation)[0]
			expectEqual(t, "observation", []string{o.ID, o.ConversationID}, []string{cObs, cConv})
			expectEqual(t, "source messages", field(t, o, "SourceMsgIDs"), []string{cMsg1, cMsg2})
		},
		gap: "B7",
	},
	"ShortTerm.GetReflections": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.ShortTerm.GetReflections(ctx, cConv)
		},
		maps: func(t testing.TB, r interface{}) {
			refl := r.([]Reflection)[0]
			expectEqual(t, "reflection", []string{refl.ID, refl.ConversationID}, []string{cRefl, cConv})
			expectEqual(t, "source observations", field(t, refl, "SourceObsIDs"), []string{cObs})
			expectEqual(t, "superseded by", field(t, refl, "SupersededByID"), cRefl0)
		},
		gap: "B7",
	},

	// Long-term memory
	"LongTerm.AddEntity": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.LongTerm.AddEntity(ctx, "Alice", "PERSON", WithDescription("A traveller"))
		},
		maps: func(t testing.TB, r interface{}) {
			e := r.(*BaseEntity)
			expectEqual(t, "entity", []string{e.ID, e.Name, e.Type, e.Description}, []string{cEnt1, "Alice", "PERSON", "A traveller"})
		},
		gap: "B8",
	},
	"LongTerm.SearchEntities": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.LongTerm.SearchEntities(ctx, "Alice", 5)
		},
		maps: func(t testing.TB, r interface{}) {
			e := r.([]BaseEntity)[0]
			expectEqual(t, "entity", []string{e.ID, e.Name, e.Type}, []string{cEnt1, "Alice", "PERSON"})
		},
	},
	"LongTerm.ListEntities": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.LongTerm.ListEntities(ctx, "PERSON", 10)
		},
		maps: func(t testing.TB, r interface{}) {
			e := r.([]BaseEntity)[0]
			expectEqual(t, "entity", []string{e.ID, e.Name, at(e.CreatedAt), e.SourceStage}, []string{cEnt1, "Alice", cT1, "extraction"})
		},
	},
	"LongTerm.GetEntity": {
		call: func(ctx context.Context, c *Client) (interface{}, error) { return c.LongTerm.GetEntity(ctx, cEnt1) },
		maps: func(t testing.TB, r interface{}) {
			e := r.(*BaseEntity)
			expectEqual(t, "entity", []string{e.ID, e.Name}, []string{cEnt1, "Alice"})
			rel := e.Relationships[0]
			expectEqual(t, "relationship", []string{rel.ID, rel.Type, rel.TargetID, rel.TargetName}, []string{cRel, "VISITED", cEnt2, "Zermatt"})
			expectEqual(t, "direction", field(t, rel, "Direction"), "out")
		},
		gap: "B7",
	},
	"LongTerm.UpdateEntity": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.LongTerm.UpdateEntity(ctx, cEnt1, UpdateEntityParams{Name: "Alice Smith", Description: "A frequent traveller"})
		},
		sent: func(t testing.TB, body map[string]interface{}) {
			expectEqual(t, "body", body, map[string]interface{}{"name": "Alice Smith", "description": "A frequent traveller"})
		},
		maps: func(t testing.TB, r interface{}) { expectEqual(t, "id", r.(*BaseEntity).ID, cEnt1) },
	},
	"LongTerm.DeleteEntity": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return nil, c.LongTerm.DeleteEntity(ctx, cEnt1)
		},
	},
	"LongTerm.SetEntityFeedback": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.LongTerm.SetEntityFeedback(ctx, cEnt1, 0.9, true)
		},
		maps: func(t testing.TB, r interface{}) {
			expectEqual(t, "result", *r.(*EntityFeedbackResult), EntityFeedbackResult{ID: cEnt1, Updated: true})
		},
	},
	"LongTerm.GetEntityHistory": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.LongTerm.GetEntityHistory(ctx, cEnt1)
		},
		maps: func(t testing.TB, r interface{}) {
			h := r.(*EntityHistory)
			expectEqual(t, "entity", h.EntityID, cEnt1)
			m := h.Mentions[0]
			expectEqual(t, "mention", []string{m.ConversationID, m.MessageID, m.Timestamp}, []string{cConv, cMsg1, cT1})
		},
		gap: "B7",
	},
	"LongTerm.MergeEntities": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.LongTerm.MergeEntities(ctx, cEnt2, cEnt1)
		},
		maps: func(t testing.TB, r interface{}) {
			expectEqual(t, "result", *r.(*EntityMergeResult), EntityMergeResult{SourceID: cEnt2, TargetID: cEnt1, Status: "merged"})
		},
	},
	"LongTerm.GetEntityGraph": {
		call: func(ctx context.Context, c *Client) (interface{}, error) { return c.LongTerm.GetEntityGraph(ctx) },
		maps: func(t testing.TB, r interface{}) {
			g := r.(*EntityGraph)
			expectEqual(t, "node", g.Nodes[0], EntityGraphNode{ID: cEnt1, Name: "Alice", Type: "PERSON"})
			expectEqual(t, "edge", g.Edges[0], EntityGraphEdge{ID: cRel, Source: cEnt1, Target: cEnt2, Type: "VISITED"})
		},
		gap: "B7",
	},

	// Reasoning memory
	"Reasoning.RecordStep": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.Reasoning.RecordStep(ctx, RecordStepInput{ConversationID: cConv, Reasoning: "Look up hotels", ActionTaken: "search_hotels", Result: "Found 3 hotels"})
		},
		maps: func(t testing.TB, r interface{}) {
			s := r.(*AgentStep)
			expectEqual(t, "step", []string{s.ID, s.ConversationID, s.Reasoning, s.ActionTaken}, []string{cStep, cConv, "Look up hotels", "search_hotels"})
		},
	},
	"Reasoning.RecordToolCall": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.Reasoning.RecordToolCall(ctx, cStep, "search_hotels", map[string]interface{}{"city": "Zermatt"},
				WithResult(`{"count":3}`), WithDurationMs(120))
		},
		maps: func(t testing.TB, r interface{}) {
			tc := r.(*ToolCall)
			expectEqual(t, "tool call", []interface{}{tc.ID, tc.ToolName, tc.Status}, []interface{}{cTool, "search_hotels", StatusSuccess})
		},
		gap: "B1",
	},
	"Reasoning.ListSteps": {
		call: func(ctx context.Context, c *Client) (interface{}, error) { return c.Reasoning.ListSteps(ctx, cConv) },
		maps: func(t testing.TB, r interface{}) {
			s := r.([]AgentStep)[0]
			expectEqual(t, "step", []string{s.ID, s.Reasoning, s.ActionTaken}, []string{cStep, "Look up hotels", "search_hotels"})
		},
	},
	"Reasoning.ExplainStep": {
		call: func(ctx context.Context, c *Client) (interface{}, error) { return c.Reasoning.ExplainStep(ctx, cStep) },
		maps: func(t testing.TB, r interface{}) {
			s := r.(*AgentStepExplanation)
			expectEqual(t, "step", []string{s.ID, s.ConversationID, s.ActionTaken}, []string{cStep, cConv, "search_hotels"})
			expectEqual(t, "tool call", []string{s.ToolCalls[0].ID, s.ToolCalls[0].ToolName}, []string{cTool, "search_hotels"})
			expectEqual(t, "entity", []string{s.InfluencedEntities[0].ID, s.InfluencedEntities[0].Name}, []string{cEnt2, "Zermatt"})
		},
	},
	"Reasoning.GetTraceByConversation": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.Reasoning.GetTraceByConversation(ctx, cConv)
		},
		maps: func(t testing.TB, r interface{}) {
			tr := r.(*ConversationTrace)
			expectEqual(t, "trace", []string{tr.ConversationID, tr.Steps[0].ID, tr.ToolCalls[0].ID, tr.ToolCalls[0].ToolName},
				[]string{cConv, cStep, cTool, "search_hotels"})
		},
	},
	"Reasoning.GetEntityProvenance": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.Reasoning.GetEntityProvenance(ctx, cEnt2)
		},
		maps: func(t testing.TB, r interface{}) {
			p := r.(*EntityProvenance)
			expectEqual(t, "provenance", []string{p.EntityID, p.Steps[0].ID, p.Steps[0].ConversationID}, []string{cEnt2, cStep, cConv})
		},
	},

	// Query console
	"Query.Cypher": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.Query.Cypher(ctx, CypherInput{
				Cypher: "MATCH (e:Entity {userId: $user_id}) RETURN e.name AS entityName",
				Params: map[string]interface{}{"user_id": "alice"},
			})
		},
		sent: func(t testing.TB, body map[string]interface{}) {
			expectEqual(t, "params", body["params"], map[string]interface{}{"user_id": "alice"})
		},
		maps: func(t testing.TB, r interface{}) {
			res := r.(*CypherResult)
			expectEqual(t, "columns", res.Columns, []string{"entityName"})
			expectEqual(t, "row", res.Rows[0], map[string]interface{}{"entityName": "Alice"})
		},
		gap: "F7",
	},

	// Auth
	"Auth.ListAPIKeys": {
		call: func(ctx context.Context, c *Client) (interface{}, error) { return c.Auth.ListAPIKeys(ctx, cWS) },
		maps: func(t testing.TB, r interface{}) {
			k := r.([]APIKey)[0]
			expectEqual(t, "key", []string{k.ID, k.Label, k.WorkspaceID}, []string{cKey, "ci", cWS})
			expectEqual(t, "scopes", k.Scopes, []string{"memory:read", "memory:write"})
		},
		gap: "B6",
	},
	"Auth.CreateAPIKey": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.Auth.CreateAPIKey(ctx, CreateAPIKeyInput{Label: "ci", Scopes: []string{"memory:read"}, WorkspaceID: cWS})
		},
		maps: func(t testing.TB, r interface{}) {
			k := r.(*APIKey)
			expectEqual(t, "key", []string{k.ID, k.Key, k.Label, k.WorkspaceID}, []string{cKey, "nams_contract-created", "ci", cWS})
		},
		gap: "B6",
	},
	"Auth.RevokeAPIKey": {
		call: func(ctx context.Context, c *Client) (interface{}, error) { return nil, c.Auth.RevokeAPIKey(ctx, cKey) },
	},
	"Auth.RevealAPIKey": {
		call: func(ctx context.Context, c *Client) (interface{}, error) { return c.Auth.RevealAPIKey(ctx, cKey, cWS) },
		maps: func(t testing.TB, r interface{}) {
			k := r.(*APIKey)
			expectEqual(t, "key", []string{k.ID, k.Key}, []string{cKey, "nams_contract-revealed"})
		},
		gap: "B6",
	},
	"Auth.RefreshAccessToken": {
		call: func(ctx context.Context, c *Client) (interface{}, error) {
			return c.Auth.RefreshAccessToken(ctx, "contract-refresh")
		},
		maps: func(t testing.TB, r interface{}) {
			p := r.(*AccessTokenPair)
			expectEqual(t, "tokens", []string{p.AccessToken, p.RefreshToken}, []string{"contract-access-token", "contract-refresh-token"})
		},
		gap: "B5",
	},
}

func TestEachMethodThatCoverageMapsForGoHasAContractTest(t *testing.T) {
	var want, got []string
	for m := range contractCoverage(t, "go") {
		want = append(want, m)
	}
	for m := range contractCases {
		got = append(got, m)
	}
	sort.Strings(want)
	sort.Strings(got)
	expectEqual(t, "contract tests", got, want)
}

func TestContract(t *testing.T) {
	c := loadContract(t)
	mapped := contractCoverage(t, "go")
	names := make([]string, 0, len(contractCases))
	for name := range contractCases {
		names = append(names, name)
	}
	sort.Strings(names)
	for _, name := range names {
		cc := contractCases[name]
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
	if operation == "" {
		t.Fatal("coverage.json maps no operation to this method")
	}
	stub := startContractStub(t, c)
	client, err := New(WithEndpoint(stub.URL+"/v1"), WithAPIKey("nams_contract-test"), WithTransportMode(TransportREST))
	if err != nil {
		t.Fatal(err)
	}
	result, err := cc.call(context.Background(), client)
	if err != nil {
		t.Fatalf("call: %v", err)
	}
	requests := stub.captured()
	if len(requests) == 0 {
		t.Fatal("the method sent no request")
	}
	expectEqual(t, "operation", c.operationOf(requests[0]), operation)
	for _, req := range requests {
		if errs := c.validateRequest(req); len(errs) != 0 {
			t.Fatalf("%s %s does not match the spec: %v", req.Method, req.Path, errs)
		}
	}
	if cc.sent != nil {
		body, _ := requests[0].Body.(map[string]interface{})
		cc.sent(t, body)
	}
	f, err := readFixture(operation)
	if err != nil {
		t.Fatal(err)
	}
	if errs := c.validateResponse(operation, f.Status, f.Body); len(errs) != 0 {
		t.Fatalf("the fixture does not match the spec: %v", errs)
	}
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

func (g *gapT) Helper()                                   {}
func (g *gapT) Fail()                                     { g.record("failed") }
func (g *gapT) Failed() bool                              { return len(g.failed) > 0 }
func (g *gapT) Error(args ...interface{})                 { g.record(fmt.Sprint(args...)) }
func (g *gapT) Errorf(format string, args ...interface{}) { g.record(fmt.Sprintf(format, args...)) }
func (g *gapT) FailNow()                                  { g.record("failed"); runtime.Goexit() }
func (g *gapT) Fatal(args ...interface{})                 { g.record(fmt.Sprint(args...)); runtime.Goexit() }
func (g *gapT) Fatalf(format string, args ...interface{}) {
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
	if !g.Failed() {
		t.Fatalf("passes, so the gap that %s fixes is gone: remove the gap marker", item)
	}
	t.Logf("expected to fail until %s: %s", item, g.failed[0])
}
