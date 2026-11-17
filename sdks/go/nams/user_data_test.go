package nams_test

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"reflect"
	"testing"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

// User data crosses the REST transport with its keys as written, in both
// directions: metadata, Cypher params and rows, and tool-call arguments.

var userMetadata = map[string]interface{}{
	"source_app": "web",
	"traceId":    "t-1",
	"nested":     map[string]interface{}{"inner_key": map[string]interface{}{"deepKey": "v"}},
}

// replyWith answers every request with status and body, and keeps the last
// request body it read.
type replyWith struct {
	status int
	body   string
	sent   map[string]interface{}
}

func (h *replyWith) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	raw, _ := io.ReadAll(r.Body)
	h.sent = nil
	_ = json.Unmarshal(raw, &h.sent)
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(h.status)
	_, _ = w.Write([]byte(h.body))
}

func mustJSON(t *testing.T, v interface{}) string {
	t.Helper()
	b, err := json.Marshal(v)
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

func expectSame(t *testing.T, what string, got, want interface{}) {
	t.Helper()
	if !reflect.DeepEqual(got, want) {
		t.Errorf("%s = %#v, want %#v", what, got, want)
	}
}

func TestMessageMetadataIsSentAndReadBackAsWritten(t *testing.T) {
	h := &replyWith{status: 201, body: mustJSON(t, map[string]interface{}{
		"id": "m1", "conversationId": "c1", "role": "user", "content": "x", "metadata": userMetadata,
	})}
	c, srv := newRestClient(t, h)
	defer srv.Close()

	m, err := c.ShortTerm.AddMessage(context.Background(), "c1", nams.RoleUser, "x", nams.WithMetadata(userMetadata))
	if err != nil {
		t.Fatal(err)
	}
	expectSame(t, "sent metadata", h.sent["metadata"], userMetadata)
	expectSame(t, "metadata", m.Metadata, userMetadata)
}

func TestConversationMetadataIsSentAndReadBackAsWritten(t *testing.T) {
	h := &replyWith{status: 201, body: mustJSON(t, map[string]interface{}{
		"id": "c1", "userId": "alice", "workspaceId": "ws", "metadata": userMetadata,
	})}
	c, srv := newRestClient(t, h)
	defer srv.Close()

	conv, err := c.ShortTerm.CreateConversation(context.Background(), nams.CreateConversationParams{UserID: "alice", Metadata: userMetadata})
	if err != nil {
		t.Fatal(err)
	}
	expectSame(t, "sent metadata", h.sent["metadata"], userMetadata)
	expectSame(t, "metadata", conv.Metadata, userMetadata)

	h.status, h.body = 200, mustJSON(t, map[string]interface{}{
		"conversations": []interface{}{map[string]interface{}{"id": "c1", "userId": "alice", "metadata": userMetadata}},
	})
	listed, err := c.ShortTerm.ListConversations(context.Background(), 10)
	if err != nil {
		t.Fatal(err)
	}
	expectSame(t, "listed metadata", listed[0].Metadata, userMetadata)
}

func TestCypherParamsAndRowsKeepTheirKeys(t *testing.T) {
	h := &replyWith{status: 200, body: `{"columns":["entityName","entity_type"],"rows":[{"entityName":"Alice","entity_type":"PERSON"}],"stats":{}}`}
	c, srv := newRestClient(t, h)
	defer srv.Close()

	params := map[string]interface{}{"user_id": "alice", "nested": map[string]interface{}{"inner_key": float64(1)}}
	res, err := c.Query.Cypher(context.Background(), nams.CypherInput{
		Cypher: "MATCH (e {userId: $user_id}) RETURN e.name AS entityName",
		Params: params,
	})
	if err != nil {
		t.Fatal(err)
	}
	expectSame(t, "sent params", h.sent["params"], params)
	expectSame(t, "columns", res.Columns, []string{"entityName", "entity_type"})
	expectSame(t, "rows", res.Rows, []map[string]interface{}{{"entityName": "Alice", "entity_type": "PERSON"}})
}

func TestToolCallArgumentsKeepTheirKeys(t *testing.T) {
	h := &replyWith{status: 201, body: `{"id":"t1","stepId":"s1","toolName":"search","status":"success"}`}
	c, srv := newRestClient(t, h)
	defer srv.Close()

	args := map[string]interface{}{"city_name": "Zermatt", "maxResults": float64(3)}
	result := map[string]interface{}{"hotel_count": float64(3)}
	if _, err := c.Reasoning.RecordToolCall(context.Background(), "s1", "search", args, nams.WithResult(result)); err != nil {
		t.Fatal(err)
	}
	expectSame(t, "sent arguments", h.sent["arguments"], args)
	expectSame(t, "sent result", h.sent["result"], result)
}
