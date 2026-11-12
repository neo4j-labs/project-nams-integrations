package nams

import (
	"reflect"
	"testing"
)

func TestSnakeKey(t *testing.T) {
	cases := map[string]string{
		"":            "",
		"id":          "id",
		"userId":      "user_id",
		"createdAt":   "created_at",
		"messageId":   "message_id",
		"sourceStage": "source_stage",
		"v1Test":      "v1_test",
	}
	for in, want := range cases {
		if got := snakeKey(in); got != want {
			t.Errorf("snakeKey(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestCamelKey(t *testing.T) {
	cases := map[string]string{
		"":              "",
		"id":            "id",
		"user_id":       "userId",
		"created_at":    "createdAt",
		"message_id":    "messageId",
		"source_stage":  "sourceStage",
		"already_snake": "alreadySnake",
	}
	for in, want := range cases {
		if got := camelKey(in); got != want {
			t.Errorf("camelKey(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestSnakeToCamelDict(t *testing.T) {
	in := map[string]interface{}{"user_id": "alice", "source_ref": map[string]interface{}{"is_active": true}}
	want := map[string]interface{}{"userId": "alice", "sourceRef": map[string]interface{}{"isActive": true}}
	got := snakeToCamel(in)
	if !reflect.DeepEqual(got, want) {
		t.Errorf("snakeToCamel = %#v, want %#v", got, want)
	}
}

func TestCamelToSnakeDict(t *testing.T) {
	in := map[string]interface{}{"userId": "alice", "sourceRef": map[string]interface{}{"isActive": true}}
	want := map[string]interface{}{"user_id": "alice", "source_ref": map[string]interface{}{"is_active": true}}
	got := camelToSnake(in)
	if !reflect.DeepEqual(got, want) {
		t.Errorf("camelToSnake = %#v, want %#v", got, want)
	}
}

func expectCasing(t *testing.T, what string, got, want interface{}) {
	t.Helper()
	if !reflect.DeepEqual(got, want) {
		t.Errorf("%s = %#v, want %#v", what, got, want)
	}
}

func TestUserDataKeepsItsKeys(t *testing.T) {
	t.Run("a multi-word metadata key is sent as written", func(t *testing.T) {
		metadata := map[string]interface{}{"source_app": "web", "traceId": "t-1"}
		expectCasing(t, "snakeToCamel",
			snakeToCamel(map[string]interface{}{"session_id": "s", "metadata": metadata}),
			map[string]interface{}{"sessionId": "s", "metadata": metadata})
	})
	t.Run("a multi-word metadata key is read back as written", func(t *testing.T) {
		metadata := map[string]interface{}{"source_app": "web", "traceId": "t-1"}
		expectCasing(t, "camelToSnake",
			camelToSnake(map[string]interface{}{"conversationId": "c", "metadata": metadata}),
			map[string]interface{}{"conversation_id": "c", "metadata": metadata})
	})
	t.Run("a Cypher param is sent as written", func(t *testing.T) {
		params := map[string]interface{}{"user_id": "alice"}
		expectCasing(t, "snakeToCamel",
			snakeToCamel(map[string]interface{}{"cypher": "RETURN $user_id", "params": params}),
			map[string]interface{}{"cypher": "RETURN $user_id", "params": params})
	})
	t.Run("query row keys are read back as the columns name them", func(t *testing.T) {
		columns := []interface{}{"entityName"}
		rows := []interface{}{map[string]interface{}{"entityName": "Alice"}}
		expectCasing(t, "camelToSnake",
			camelToSnake(map[string]interface{}{"columns": columns, "rows": rows, "hasMore": false}),
			map[string]interface{}{"columns": columns, "rows": rows, "has_more": false})
	})
	t.Run("a nested value inside metadata is kept as written", func(t *testing.T) {
		metadata := map[string]interface{}{
			"source_app": "web",
			"nested":     map[string]interface{}{"innerKey": 1, "outer_key": []interface{}{map[string]interface{}{"deepKey": 2}}},
		}
		expectCasing(t, "snakeToCamel",
			snakeToCamel(map[string]interface{}{"messages": []interface{}{map[string]interface{}{"message_id": "m", "metadata": metadata}}}),
			map[string]interface{}{"messages": []interface{}{map[string]interface{}{"messageId": "m", "metadata": metadata}}})
		expectCasing(t, "camelToSnake",
			camelToSnake(map[string]interface{}{"messages": []interface{}{map[string]interface{}{"messageId": "m", "metadata": metadata}}}),
			map[string]interface{}{"messages": []interface{}{map[string]interface{}{"message_id": "m", "metadata": metadata}}})
	})
	t.Run("entity and relationship properties are kept as written", func(t *testing.T) {
		properties := map[string]interface{}{"home_city": "Zermatt", "visitCount": 2}
		expectCasing(t, "snakeToCamel",
			snakeToCamel(map[string]interface{}{"source_id": "a", "properties": properties}),
			map[string]interface{}{"sourceId": "a", "properties": properties})
		expectCasing(t, "camelToSnake",
			camelToSnake(map[string]interface{}{"sourceId": "a", "properties": properties}),
			map[string]interface{}{"source_id": "a", "properties": properties})
	})
	t.Run("tool-call arguments and result, and trace metrics, are kept as written", func(t *testing.T) {
		args := map[string]interface{}{"max_results": 3}
		result := []interface{}{map[string]interface{}{"hitCount": 2}}
		metrics := map[string]interface{}{"latency_ms": 12}
		expectCasing(t, "snakeToCamel",
			snakeToCamel(map[string]interface{}{"tool_name": "search", "arguments": args, "result": result, "metrics": metrics}),
			map[string]interface{}{"toolName": "search", "arguments": args, "result": result, "metrics": metrics})
		expectCasing(t, "camelToSnake",
			camelToSnake(map[string]interface{}{"toolName": "search", "arguments": args, "result": result, "metrics": metrics}),
			map[string]interface{}{"tool_name": "search", "arguments": args, "result": result, "metrics": metrics})
	})
}

func TestCamelSnakeRoundtrip(t *testing.T) {
	original := map[string]interface{}{
		"user_id": "alice",
		"items": []interface{}{
			map[string]interface{}{"item_id": 1, "is_active": true},
		},
	}
	roundtrip := camelToSnake(snakeToCamel(original))
	if !reflect.DeepEqual(roundtrip, original) {
		t.Errorf("roundtrip not equal:\n got = %#v\nwant = %#v", roundtrip, original)
	}
}

func TestCasingIgnoresPrimitives(t *testing.T) {
	for _, v := range []interface{}{"hello", 42, true, nil, 3.14} {
		if got := snakeToCamel(v); !reflect.DeepEqual(got, v) {
			t.Errorf("snakeToCamel(%v) = %v, want %v", v, got, v)
		}
	}
}

func TestIsRestEndpoint(t *testing.T) {
	cases := map[string]bool{
		"https://memory.neo4jlabs.com/v1":  true,
		"https://memory.neo4jlabs.com/v2/": true,
		"https://memory.neo4jlabs.com":     false,
		"http://localhost:3001":            false,
		"http://localhost:3001/":           false,
		"https://example.com/v1/something": true,
		"https://example.com/api/v1":       true,
	}
	for in, want := range cases {
		if got := isRestEndpoint(in); got != want {
			t.Errorf("isRestEndpoint(%q) = %v, want %v", in, got, want)
		}
	}
}
