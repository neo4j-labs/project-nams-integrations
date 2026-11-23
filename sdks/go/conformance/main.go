// Package main implements the HTTP bridge conformance server for the Go client.
//
// Routes are POST /{snake_case_method} matching the TCK bridge protocol. The
// server proxies BaseAdapter method calls through the Go MemoryClient.
//
// Usage:
//
//	MEMORY_ENDPOINT=http://localhost:7687 go run ./conformance
//	MEMORY_ENDPOINT=https://memory.neo4jlabs.com/v1 \
//	    MEMORY_API_KEY=nams_... go run ./conformance
//	# Then from the TCK repo:
//	pytest -m bronze --bridge-url http://localhost:3001
package main

import (
	"context"
	"encoding/json"
	"fmt"
	"log"
	"net/http"
	"os"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

var client *nams.Client

func main() {
	endpoint := os.Getenv("MEMORY_ENDPOINT")
	if endpoint == "" {
		log.Fatal("Set MEMORY_ENDPOINT env var to the upstream service URL")
	}

	port := os.Getenv("TCK_BRIDGE_PORT")
	if port == "" {
		port = "3001"
	}

	apiKey := os.Getenv("MEMORY_API_KEY")
	opts := []nams.Option{nams.WithEndpoint(endpoint)}
	if apiKey != "" {
		opts = append(opts, nams.WithAPIKey(apiKey))
	}

	var err error
	client, err = nams.New(opts...)
	if err != nil {
		log.Fatalf("Failed to create client: %v", err)
	}

	if err := client.Connect(context.Background()); err != nil {
		log.Printf("warn: Connect failed: %v", err)
	}

	mux := http.NewServeMux()

	// Lifecycle
	mux.HandleFunc("POST /setup", handle(handleSetup))
	mux.HandleFunc("POST /teardown", handle(handleTeardown))
	mux.HandleFunc("POST /clear_all_data", handle(handleClearAllData))

	// Short-Term Memory
	mux.HandleFunc("POST /add_message", handle(handleAddMessage))
	mux.HandleFunc("POST /get_conversation", handle(handleGetConversation))
	mux.HandleFunc("POST /search_messages", handle(handleSearchMessages))
	mux.HandleFunc("POST /list_sessions", handle(handleListSessions))
	mux.HandleFunc("POST /delete_message", handle(handleDeleteMessage))
	mux.HandleFunc("POST /clear_session", handle(handleClearSession))

	// Long-Term Memory
	mux.HandleFunc("POST /add_entity", handle(handleAddEntity))
	mux.HandleFunc("POST /add_preference", handle(handleAddPreference))
	mux.HandleFunc("POST /add_fact", handle(handleAddFact))
	mux.HandleFunc("POST /search_entities", handle(handleSearchEntities))
	mux.HandleFunc("POST /search_preferences", handle(handleSearchPreferences))
	mux.HandleFunc("POST /get_entity_by_name", handle(handleGetEntityByName))
	mux.HandleFunc("POST /get_related_entities", handle(handleGetRelatedEntities))

	// Reasoning
	mux.HandleFunc("POST /start_trace", handle(handleStartTrace))
	mux.HandleFunc("POST /add_step", handle(handleAddStep))
	mux.HandleFunc("POST /record_tool_call", handle(handleRecordToolCall))
	mux.HandleFunc("POST /complete_trace", handle(handleCompleteTrace))
	mux.HandleFunc("POST /get_trace_with_steps", handle(handleGetTraceWithSteps))
	mux.HandleFunc("POST /list_traces", handle(handleListTraces))
	mux.HandleFunc("POST /get_tool_stats", handle(handleGetToolStats))

	// Gold
	mux.HandleFunc("POST /add_relationship", handle(handleAddRelationship))
	mux.HandleFunc("POST /merge_duplicate_entities", handle(handleMergeDuplicateEntities))
	mux.HandleFunc("POST /get_similar_traces", handle(handleGetSimilarTraces))

	// Volume 5 / Platinum
	mux.HandleFunc("POST /create_conversation", handle(handleCreateConversation))
	mux.HandleFunc("POST /list_conversations", handle(handleListConversations))
	mux.HandleFunc("POST /get_conversation_metadata", handle(handleGetConversationMetadata))
	mux.HandleFunc("POST /delete_conversation", handle(handleDeleteConversation))
	mux.HandleFunc("POST /get_context", handle(handleGetContext))
	mux.HandleFunc("POST /bulk_add_messages", handle(handleBulkAddMessages))
	mux.HandleFunc("POST /get_observations", handle(handleGetObservations))
	mux.HandleFunc("POST /get_reflections", handle(handleGetReflections))
	mux.HandleFunc("POST /list_entities", handle(handleListEntities))
	mux.HandleFunc("POST /get_entity", handle(handleGetEntity))
	mux.HandleFunc("POST /update_entity", handle(handleUpdateEntity))
	mux.HandleFunc("POST /delete_entity", handle(handleDeleteEntity))
	mux.HandleFunc("POST /set_entity_feedback", handle(handleSetEntityFeedback))
	mux.HandleFunc("POST /get_entity_history", handle(handleGetEntityHistory))
	mux.HandleFunc("POST /merge_entities", handle(handleMergeEntities))
	mux.HandleFunc("POST /get_entity_graph", handle(handleGetEntityGraph))
	mux.HandleFunc("POST /record_step", handle(handleRecordStep))
	mux.HandleFunc("POST /list_steps", handle(handleListSteps))
	mux.HandleFunc("POST /explain_step", handle(handleExplainStep))
	mux.HandleFunc("POST /get_trace_by_conversation", handle(handleGetTraceByConversation))
	mux.HandleFunc("POST /get_entity_provenance", handle(handleGetEntityProvenance))
	mux.HandleFunc("POST /cypher_query", handle(handleCypherQuery))

	addr := ":" + port
	fmt.Printf("Go conformance server running on http://localhost%s\n", addr)
	fmt.Printf("Upstream: %s\n", endpoint)
	log.Fatal(http.ListenAndServe(addr, mux))
}

type handlerFunc func(ctx context.Context, body map[string]any) (any, error)

func handle(fn handlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		var body map[string]any
		if r.ContentLength > 0 {
			if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
				httpError(w, 400, err.Error())
				return
			}
		}
		if body == nil {
			body = map[string]any{}
		}

		result, err := fn(r.Context(), body)
		if err != nil {
			httpError(w, 500, err.Error())
			return
		}

		if result == nil {
			w.WriteHeader(204)
			return
		}

		w.Header().Set("Content-Type", "application/json")
		// The status is sent with the first write, so a failed write can only
		// cut the body short, which the TCK reports.
		_ = json.NewEncoder(w).Encode(result)
	}
}

func httpError(w http.ResponseWriter, code int, msg string) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(code)
	// The status is sent, so a failed write can only cut the body short.
	_ = json.NewEncoder(w).Encode(map[string]string{"error": msg})
}

// s returns the string at key, or "" when there is none.
func s(m map[string]any, key string) string {
	v, _ := m[key].(string)
	return v
}

// i returns the number at key as an int, or def when there is none.
func i(m map[string]any, key string, def int) int {
	v, ok := m[key].(float64)
	if !ok {
		return def
	}
	return int(v)
}

// f returns the number at key, or def when there is none.
func f(m map[string]any, key string, def float64) float64 {
	v, ok := m[key].(float64)
	if !ok {
		return def
	}
	return v
}

// anyMap returns the object at key, or nil when there is none.
func anyMap(m map[string]any, key string) map[string]any {
	v, _ := m[key].(map[string]any)
	return v
}

// metadata reads m[key] as metadata, which holds strings only. The TCK's
// typed-metadata scenarios send other values, and fail on this error.
func metadata(m map[string]any, key string) (nams.Metadata, error) {
	raw := anyMap(m, key)
	if raw == nil {
		return nil, nil
	}
	out := make(nams.Metadata, len(raw))
	for k, v := range raw {
		text, ok := v.(string)
		if !ok {
			return nil, fmt.Errorf("metadata %q must be a string", k)
		}
		out[k] = text
	}
	return out, nil
}

// --- Handlers ---

func handleSetup(_ context.Context, _ map[string]any) (any, error) {
	return map[string]any{"ok": true, "protocol_version": "0.2.0"}, nil
}

func handleTeardown(_ context.Context, _ map[string]any) (any, error) {
	return nil, nil
}

func handleClearAllData(ctx context.Context, _ map[string]any) (any, error) {
	return nil, client.ClearAllData(ctx)
}

func handleAddMessage(ctx context.Context, body map[string]any) (any, error) {
	meta, err := metadata(body, "metadata")
	if err != nil {
		return nil, err
	}
	opts := []nams.AddMessageOption{}
	if meta != nil {
		opts = append(opts, nams.WithMetadata(meta))
	}
	return client.ShortTerm.AddMessage(ctx, s(body, "session_id"), nams.MessageRole(s(body, "role")), s(body, "content"), opts...)
}

func handleGetConversation(ctx context.Context, body map[string]any) (any, error) {
	opts := []nams.GetConversationOption{}
	if _, ok := body["limit"]; ok {
		opts = append(opts, nams.WithLimit(i(body, "limit", 0)))
	}
	return client.ShortTerm.GetConversation(ctx, s(body, "session_id"), opts...)
}

func handleSearchMessages(ctx context.Context, body map[string]any) (any, error) {
	opts := []nams.SearchMessagesOption{
		nams.WithSearchLimit(i(body, "limit", 10)),
	}
	if _, ok := body["threshold"]; ok {
		opts = append(opts, nams.WithThreshold(f(body, "threshold", 0)))
	}
	if sid := s(body, "session_id"); sid != "" {
		opts = append(opts, nams.WithSessionID(sid))
	}
	return client.ShortTerm.SearchMessages(ctx, s(body, "query"), opts...)
}

func handleListSessions(ctx context.Context, body map[string]any) (any, error) {
	return client.ShortTerm.ListSessions(ctx, nams.WithListLimit(i(body, "limit", 100)))
}

func handleDeleteMessage(ctx context.Context, body map[string]any) (any, error) {
	deleted, err := client.ShortTerm.DeleteMessage(ctx, s(body, "message_id"))
	return map[string]bool{"deleted": deleted}, err
}

func handleClearSession(ctx context.Context, body map[string]any) (any, error) {
	return nil, client.ShortTerm.ClearSession(ctx, s(body, "session_id"))
}

func handleAddEntity(ctx context.Context, body map[string]any) (any, error) {
	opts := []nams.AddEntityOption{}
	if d := s(body, "description"); d != "" {
		opts = append(opts, nams.WithDescription(d))
	}
	entityType := s(body, "entity_type")
	if entityType == "" {
		entityType = s(body, "type")
	}
	return client.LongTerm.AddEntity(ctx, s(body, "name"), entityType, opts...)
}

func handleAddPreference(ctx context.Context, body map[string]any) (any, error) {
	opts := []nams.AddPreferenceOption{}
	if c := s(body, "context"); c != "" {
		opts = append(opts, nams.WithContext(c))
	}
	return client.LongTerm.AddPreference(ctx, s(body, "category"), s(body, "preference"), opts...)
}

func handleAddFact(ctx context.Context, body map[string]any) (any, error) {
	return client.LongTerm.AddFact(ctx, s(body, "subject"), s(body, "predicate"), s(body, "obj"))
}

func handleSearchEntities(ctx context.Context, body map[string]any) (any, error) {
	return client.LongTerm.SearchEntities(ctx, s(body, "query"), i(body, "limit", 10))
}

func handleSearchPreferences(ctx context.Context, body map[string]any) (any, error) {
	opts := []nams.SearchPreferencesOption{
		nams.WithPrefsLimit(i(body, "limit", 10)),
	}
	if c := s(body, "category"); c != "" {
		opts = append(opts, nams.WithCategory(c))
	}
	return client.LongTerm.SearchPreferences(ctx, s(body, "query"), opts...)
}

func handleGetEntityByName(ctx context.Context, body map[string]any) (any, error) {
	return client.LongTerm.GetEntityByName(ctx, s(body, "name"))
}

func handleGetRelatedEntities(ctx context.Context, body map[string]any) (any, error) {
	opts := []nams.GetRelatedEntitiesOption{}
	if t := s(body, "relationship_type"); t != "" {
		opts = append(opts, nams.WithRelType(t))
	}
	if _, ok := body["depth"]; ok {
		opts = append(opts, nams.WithDepth(i(body, "depth", 1)))
	}
	list, err := client.LongTerm.GetRelatedEntities(ctx, s(body, "entity_id"), opts...)
	if err != nil {
		return nil, err
	}
	return list.Entities, nil
}

func handleStartTrace(ctx context.Context, body map[string]any) (any, error) {
	return client.Reasoning.StartTrace(ctx, s(body, "session_id"), s(body, "task"))
}

func handleAddStep(ctx context.Context, body map[string]any) (any, error) {
	opts := []nams.AddStepOption{}
	if t := s(body, "thought"); t != "" {
		opts = append(opts, nams.WithThought(t))
	}
	if a := s(body, "action"); a != "" {
		opts = append(opts, nams.WithAction(a))
	}
	if o := s(body, "observation"); o != "" {
		opts = append(opts, nams.WithObservation(o))
	}
	return client.Reasoning.AddStep(ctx, s(body, "trace_id"), opts...)
}

func handleRecordToolCall(ctx context.Context, body map[string]any) (any, error) {
	args, _ := body["arguments"].(map[string]any)
	if args == nil {
		args = map[string]any{}
	}
	opts := []nams.RecordToolCallOption{}
	if st := s(body, "status"); st != "" {
		opts = append(opts, nams.WithStatus(nams.ToolCallStatus(st)))
	}
	if r, ok := body["result"]; ok {
		opts = append(opts, nams.WithResult(r))
	}
	if _, ok := body["duration_ms"]; ok {
		opts = append(opts, nams.WithDurationMs(i(body, "duration_ms", 0)))
	}
	if e := s(body, "error"); e != "" {
		opts = append(opts, nams.WithError(e))
	}
	return client.Reasoning.RecordToolCall(ctx, s(body, "step_id"), s(body, "tool_name"), args, opts...)
}

func handleCompleteTrace(ctx context.Context, body map[string]any) (any, error) {
	opts := []nams.CompleteTraceOption{}
	if o := s(body, "outcome"); o != "" {
		opts = append(opts, nams.WithOutcome(o))
	}
	if v, ok := body["success"].(bool); ok {
		opts = append(opts, nams.WithSuccess(v))
	}
	return client.Reasoning.CompleteTrace(ctx, s(body, "trace_id"), opts...)
}

func handleGetTraceWithSteps(ctx context.Context, body map[string]any) (any, error) {
	return client.Reasoning.GetTraceWithSteps(ctx, s(body, "trace_id"))
}

func handleListTraces(ctx context.Context, body map[string]any) (any, error) {
	var opts []nams.ListTracesOption
	if limit, ok := body["limit"].(float64); ok {
		opts = append(opts, nams.WithTracesLimit(int(limit)))
	}
	if sid := s(body, "session_id"); sid != "" {
		opts = append(opts, nams.WithTraceSessionID(sid))
	}
	page, err := client.Reasoning.ListTraces(ctx, opts...)
	if err != nil {
		return nil, err
	}
	return page.Traces, nil
}

func handleGetToolStats(ctx context.Context, body map[string]any) (any, error) {
	return client.Reasoning.GetToolStats(ctx, s(body, "tool_name"))
}

func handleAddRelationship(ctx context.Context, body map[string]any) (any, error) {
	return client.LongTerm.AddRelationship(ctx, s(body, "source_id"), s(body, "target_id"), s(body, "relationship_type"),
		nams.WithProperties(anyMap(body, "properties")))
}

func handleMergeDuplicateEntities(ctx context.Context, body map[string]any) (any, error) {
	var opts []nams.MergeDuplicateEntitiesOption
	if name := s(body, "canonical_name"); name != "" {
		opts = append(opts, nams.WithCanonicalName(name))
	}
	return client.LongTerm.MergeDuplicateEntities(ctx, s(body, "source_id"), s(body, "target_id"), opts...)
}

func handleGetSimilarTraces(ctx context.Context, body map[string]any) (any, error) {
	successOnly := true
	if v, ok := body["success_only"].(bool); ok {
		successOnly = v
	}
	return client.Reasoning.GetSimilarTraces(ctx, nams.SimilarTracesInput{
		Task: s(body, "task"), Limit: i(body, "limit", 5), SuccessOnly: successOnly,
	})
}

// ---- Volume 5 / Platinum -----------------------------------------------

func handleCreateConversation(ctx context.Context, body map[string]any) (any, error) {
	meta, err := metadata(body, "metadata")
	if err != nil {
		return nil, err
	}
	return client.ShortTerm.CreateConversation(ctx, nams.CreateConversationParams{
		UserID:   s(body, "user_id"),
		Metadata: meta,
	})
}

func handleListConversations(ctx context.Context, body map[string]any) (any, error) {
	page, err := client.ShortTerm.ListConversations(ctx, i(body, "limit", 0))
	if err != nil {
		return nil, err
	}
	return page.Conversations, nil
}

func handleGetConversationMetadata(ctx context.Context, body map[string]any) (any, error) {
	return client.ShortTerm.GetConversationMetadata(ctx, s(body, "conversation_id"))
}

func handleDeleteConversation(ctx context.Context, body map[string]any) (any, error) {
	_, err := client.ShortTerm.DeleteConversation(ctx, s(body, "conversation_id"))
	return nil, err
}

func handleGetContext(ctx context.Context, body map[string]any) (any, error) {
	return client.ShortTerm.GetContext(ctx, s(body, "conversation_id"))
}

func handleBulkAddMessages(ctx context.Context, body map[string]any) (any, error) {
	raw, _ := body["messages"].([]any)
	msgs := make([]nams.BulkMessageInput, 0, len(raw))
	for _, item := range raw {
		m, _ := item.(map[string]any)
		if m == nil {
			continue
		}
		meta, err := metadata(m, "metadata")
		if err != nil {
			return nil, err
		}
		msgs = append(msgs, nams.BulkMessageInput{
			Role:     nams.MessageRole(s(m, "role")),
			Content:  s(m, "content"),
			Metadata: meta,
		})
	}
	return client.ShortTerm.BulkAddMessages(ctx, s(body, "conversation_id"), msgs)
}

func handleGetObservations(ctx context.Context, body map[string]any) (any, error) {
	return client.ShortTerm.GetObservations(ctx, s(body, "conversation_id"), i(body, "limit", 0))
}

func handleGetReflections(ctx context.Context, body map[string]any) (any, error) {
	return client.ShortTerm.GetReflections(ctx, s(body, "conversation_id"))
}

func handleListEntities(ctx context.Context, body map[string]any) (any, error) {
	list, err := client.LongTerm.ListEntities(ctx, s(body, "type"), i(body, "limit", 0))
	if err != nil {
		return nil, err
	}
	return list.Entities, nil
}

func handleGetEntity(ctx context.Context, body map[string]any) (any, error) {
	return client.LongTerm.GetEntity(ctx, s(body, "entity_id"))
}

func handleUpdateEntity(ctx context.Context, body map[string]any) (any, error) {
	return client.LongTerm.UpdateEntity(ctx, s(body, "entity_id"), nams.UpdateEntityParams{
		Name:        s(body, "name"),
		Description: s(body, "description"),
	})
}

func handleDeleteEntity(ctx context.Context, body map[string]any) (any, error) {
	return nil, client.LongTerm.DeleteEntity(ctx, s(body, "entity_id"))
}

func handleSetEntityFeedback(ctx context.Context, body map[string]any) (any, error) {
	confirmed, _ := body["confirmed"].(bool)
	return client.LongTerm.SetEntityFeedback(ctx, s(body, "entity_id"), f(body, "user_score", 0.0), confirmed)
}

func handleGetEntityHistory(ctx context.Context, body map[string]any) (any, error) {
	return client.LongTerm.GetEntityHistory(ctx, s(body, "entity_id"))
}

func handleMergeEntities(ctx context.Context, body map[string]any) (any, error) {
	return client.LongTerm.MergeEntities(ctx, s(body, "source_id"), s(body, "target_id"))
}

func handleGetEntityGraph(ctx context.Context, _ map[string]any) (any, error) {
	return client.LongTerm.GetEntityGraph(ctx)
}

func handleRecordStep(ctx context.Context, body map[string]any) (any, error) {
	return client.Reasoning.RecordStep(ctx, nams.RecordStepInput{
		ConversationID: s(body, "conversation_id"),
		Reasoning:      s(body, "reasoning"),
		ActionTaken:    s(body, "action_taken"),
		Result:         s(body, "result"),
	})
}

func handleListSteps(ctx context.Context, body map[string]any) (any, error) {
	return client.Reasoning.ListSteps(ctx, s(body, "conversation_id"))
}

func handleExplainStep(ctx context.Context, body map[string]any) (any, error) {
	return client.Reasoning.ExplainStep(ctx, s(body, "step_id"))
}

func handleGetTraceByConversation(ctx context.Context, body map[string]any) (any, error) {
	return client.Reasoning.GetTraceByConversation(ctx, s(body, "conversation_id"))
}

func handleGetEntityProvenance(ctx context.Context, body map[string]any) (any, error) {
	return client.Reasoning.GetEntityProvenance(ctx, s(body, "entity_id"))
}

func handleCypherQuery(ctx context.Context, body map[string]any) (any, error) {
	return client.Query.Cypher(ctx, nams.CypherInput{
		Cypher: s(body, "cypher"),
		Params: anyMap(body, "params"),
	})
}
