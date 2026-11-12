"""Unit tests for snake_case ↔ camelCase translation."""

from __future__ import annotations

import pytest

from neo4j_nams.casing import camel_to_snake, snake_to_camel


@pytest.mark.unit
class TestSnakeToCamel:
    def test_top_level_keys(self):
        assert snake_to_camel({"user_id": "x"}) == {"userId": "x"}

    def test_already_camel_unchanged(self):
        assert snake_to_camel({"userId": "x"}) == {"userId": "x"}

    def test_nested_dict(self):
        assert snake_to_camel({"outer_key": {"inner_key": 1}}) == {
            "outerKey": {"innerKey": 1}
        }

    def test_list_of_dicts(self):
        assert snake_to_camel([{"a_b": 1}, {"c_d": 2}]) == [{"aB": 1}, {"cD": 2}]

    def test_primitives_passthrough(self):
        assert snake_to_camel("hello") == "hello"
        assert snake_to_camel(42) == 42
        assert snake_to_camel(None) is None
        assert snake_to_camel(True) is True

    def test_empty_dict(self):
        assert snake_to_camel({}) == {}

    def test_underscore_with_digit(self):
        assert snake_to_camel({"v1_test": 1}) == {"v1Test": 1}


@pytest.mark.unit
class TestCamelToSnake:
    def test_top_level_keys(self):
        assert camel_to_snake({"userId": "x"}) == {"user_id": "x"}

    def test_already_snake_unchanged(self):
        assert camel_to_snake({"user_id": "x"}) == {"user_id": "x"}

    def test_nested(self):
        assert camel_to_snake({"outerKey": {"innerKey": 1}}) == {
            "outer_key": {"inner_key": 1}
        }

    def test_list(self):
        assert camel_to_snake([{"aB": 1}]) == [{"a_b": 1}]

    def test_roundtrip(self):
        original = {
            "user_id": "alice",
            "metadata": {"is_active": True, "tags": ["a", "b"]},
        }
        assert camel_to_snake(snake_to_camel(original)) == original


@pytest.mark.unit
class TestUserDataKeepsItsKeys:
    def test_multi_word_metadata_key_is_sent_as_written(self):
        metadata = {"source_app": "web", "traceId": "t-1"}
        assert snake_to_camel({"session_id": "s", "metadata": metadata}) == {
            "sessionId": "s",
            "metadata": metadata,
        }

    def test_multi_word_metadata_key_is_read_back_as_written(self):
        metadata = {"source_app": "web", "traceId": "t-1"}
        assert camel_to_snake({"conversationId": "c", "metadata": metadata}) == {
            "conversation_id": "c",
            "metadata": metadata,
        }

    def test_cypher_param_is_sent_as_written(self):
        params = {"user_id": "alice"}
        assert snake_to_camel({"cypher": "RETURN $user_id", "params": params}) == {
            "cypher": "RETURN $user_id",
            "params": params,
        }

    def test_query_row_keys_are_read_back_as_the_columns_name_them(self):
        result = {
            "columns": ["entityName"],
            "rows": [{"entityName": "Alice"}],
            "hasMore": False,
        }
        assert camel_to_snake(result) == {
            "columns": ["entityName"],
            "rows": [{"entityName": "Alice"}],
            "has_more": False,
        }

    def test_nested_value_inside_metadata_is_kept_as_written(self):
        metadata = {
            "source_app": "web",
            "nested": {"innerKey": 1, "outer_key": [{"deepKey": 2}]},
        }
        assert snake_to_camel(
            {"messages": [{"message_id": "m", "metadata": metadata}]}
        ) == {"messages": [{"messageId": "m", "metadata": metadata}]}
        assert camel_to_snake(
            {"messages": [{"messageId": "m", "metadata": metadata}]}
        ) == {"messages": [{"message_id": "m", "metadata": metadata}]}

    def test_entity_and_relationship_properties_are_kept_as_written(self):
        properties = {"home_city": "Zermatt", "visitCount": 2}
        assert snake_to_camel({"source_id": "a", "properties": properties}) == {
            "sourceId": "a",
            "properties": properties,
        }
        assert camel_to_snake({"sourceId": "a", "properties": properties}) == {
            "source_id": "a",
            "properties": properties,
        }

    def test_tool_call_arguments_and_result_and_trace_metrics_are_kept_as_written(self):
        call = {
            "arguments": {"max_results": 3},
            "result": [{"hitCount": 2}],
            "metrics": {"latency_ms": 12},
        }
        assert snake_to_camel({"tool_name": "search", **call}) == {
            "toolName": "search",
            **call,
        }
        assert camel_to_snake({"toolName": "search", **call}) == {
            "tool_name": "search",
            **call,
        }
