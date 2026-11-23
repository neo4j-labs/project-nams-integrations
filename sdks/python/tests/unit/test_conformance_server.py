"""Request handling of the TCK bridge conformance server.

The server runs a real MemoryClient with the bridge transport. respx stands in
for the upstream bridge, so each test sees what the client sent upstream and
what the server answered the TCK.
"""

from __future__ import annotations

import json
from typing import Any

import httpx
import pytest
import respx

from conformance.server import Reply, handle
from neo4j_nams import MemoryClient

pytestmark = pytest.mark.unit

UPSTREAM = "http://upstream.test"

TS = "2026-11-09T10:00:00+00:00"
ID = "6f1c1f0e-0000-4000-8000-0000000000"
MESSAGE = {
    "id": ID + "01",
    "role": "user",
    "content": "Hello",
    "timestamp": TS,
    "metadata": {"source": "test"},
}
CONVERSATION = {"id": ID + "02", "session_id": "s1", "messages": [MESSAGE], "created_at": TS}
ENTITY = {"id": ID + "03", "name": "Alice", "type": "PERSON", "created_at": TS}
TRACE = {"id": ID + "04", "session_id": "s1", "task": "t", "steps": [], "started_at": TS}
AGENT_STEP = {
    "id": ID + "05",
    "conversation_id": ID + "02",
    "reasoning": "r",
    "action_taken": "a",
    "created_at": TS,
}


@pytest.fixture
async def client():
    c = MemoryClient(endpoint=UPSTREAM)
    yield c
    await c.close()


def _body(payload: dict[str, Any]) -> bytes:
    return json.dumps(payload).encode()


def _sent(route: respx.Route) -> Any:
    return json.loads(route.calls.last.request.content)


@respx.mock
async def test_add_message_calls_the_client_and_returns_its_message(client):
    upstream = respx.post(f"{UPSTREAM}/add_message").mock(
        return_value=httpx.Response(200, json=MESSAGE)
    )
    request = {"session_id": "s1", "role": "user", "content": "Hello", "metadata": {"k": "v"}}

    reply = await handle(client, "add_message", _body(request))

    assert _sent(upstream) == request
    assert reply.status == 200
    assert json.loads(reply.body) == MESSAGE


@respx.mock
async def test_reply_is_the_clients_typed_result_not_the_upstream_body(client):
    upstream_body = {k: v for k, v in MESSAGE.items() if k != "metadata"} | {"internal": 1}
    respx.post(f"{UPSTREAM}/add_message").mock(return_value=httpx.Response(200, json=upstream_body))

    reply = await handle(
        client, "add_message", _body({"session_id": "s1", "role": "user", "content": "Hello"})
    )

    assert json.loads(reply.body) == MESSAGE | {"metadata": {}}


@respx.mock
async def test_get_conversation_returns_the_conversation_with_its_messages(client):
    upstream = respx.post(f"{UPSTREAM}/get_conversation").mock(
        return_value=httpx.Response(200, json=CONVERSATION)
    )

    reply = await handle(client, "get_conversation", _body({"session_id": "s1", "limit": 2}))

    assert _sent(upstream) == {"session_id": "s1", "limit": 2}
    assert reply.status == 200
    assert json.loads(reply.body) == CONVERSATION


@respx.mock
async def test_void_method_replies_204_with_no_body(client):
    upstream = respx.post(f"{UPSTREAM}/clear_session").mock(return_value=httpx.Response(204))

    reply = await handle(client, "clear_session", _body({"session_id": "s1"}))

    assert _sent(upstream) == {"session_id": "s1"}
    assert reply == Reply(204)


@respx.mock
async def test_delete_message_wraps_the_clients_boolean(client):
    upstream = respx.post(f"{UPSTREAM}/delete_message").mock(
        return_value=httpx.Response(200, json={"deleted": False})
    )

    reply = await handle(client, "delete_message", _body({"message_id": "m1"}))

    assert _sent(upstream) == {"message_id": "m1"}
    assert reply.status == 200
    assert json.loads(reply.body) == {"deleted": False}


@respx.mock
async def test_missing_result_replies_json_null(client):
    respx.post(f"{UPSTREAM}/get_entity_by_name").mock(
        return_value=httpx.Response(200, content=b"null")
    )

    reply = await handle(client, "get_entity_by_name", _body({"name": "Nobody"}))

    assert reply.status == 200
    assert reply.body == b"null"


@respx.mock
async def test_optional_arguments_reach_the_client_only_when_sent(client):
    upstream = respx.post(f"{UPSTREAM}/search_messages").mock(
        return_value=httpx.Response(200, json=[MESSAGE])
    )

    await handle(client, "search_messages", _body({"query": "Hello"}))
    without_threshold = _sent(upstream)
    reply = await handle(client, "search_messages", _body({"query": "Hello", "threshold": 0.0}))

    assert without_threshold == {"query": "Hello", "limit": 10}
    assert _sent(upstream) == {"query": "Hello", "limit": 10, "threshold": 0.0}
    assert json.loads(reply.body) == [MESSAGE]


async def test_unknown_method_replies_404(client):
    reply = await handle(client, "no_such_method", b"{}")

    assert reply.status == 404
    assert json.loads(reply.body) == {"error": "Unknown method: no_such_method"}


@pytest.mark.parametrize("body", [b"{not json", b"[1, 2]"])
async def test_body_that_is_not_a_json_object_replies_400(client, body):
    reply = await handle(client, "add_message", body)

    assert reply.status == 400
    assert "error" in json.loads(reply.body)


async def test_missing_required_parameter_replies_400_naming_it(client):
    reply = await handle(client, "add_message", _body({"session_id": "s1", "role": "user"}))

    assert reply.status == 400
    assert json.loads(reply.body) == {"error": "Missing parameter: content"}


@respx.mock
async def test_client_failure_replies_500_with_the_error(client):
    respx.post(f"{UPSTREAM}/add_message").mock(
        return_value=httpx.Response(500, json={"error": "boom"})
    )

    reply = await handle(
        client, "add_message", _body({"session_id": "s1", "role": "user", "content": "Hi"})
    )

    assert reply.status == 500
    assert json.loads(reply.body) == {"error": "TransportError: add_message failed: HTTP 500"}


async def test_method_the_transport_does_not_support_replies_501():
    rest_client = MemoryClient(endpoint="https://upstream.test/v1")
    reply = await handle(rest_client, "delete_message", _body({"message_id": "m1"}))
    await rest_client.close()

    assert reply.status == 501
    assert "delete_message" in json.loads(reply.body)["error"]


async def test_setup_reports_the_protocol_version(client):
    reply = await handle(client, "setup", b"")

    assert reply.status == 200
    assert json.loads(reply.body) == {"ok": True, "protocol_version": "0.2.0"}


async def test_teardown_replies_204(client):
    assert await handle(client, "teardown", b"") == Reply(204)


@respx.mock
async def test_clear_all_data_clears_the_upstream(client):
    upstream = respx.post(f"{UPSTREAM}/clear_all_data").mock(return_value=httpx.Response(204))

    reply = await handle(client, "clear_all_data", b"")

    assert upstream.called
    assert reply == Reply(204)


# Every bridge protocol method except the lifecycle ones:
# (method, request body, upstream response, reply status).
PROTOCOL_METHODS = [
    (
        "add_message",
        {"session_id": "s1", "role": "user", "content": "Hi", "metadata": {}},
        MESSAGE,
        200,
    ),
    ("get_conversation", {"session_id": "s1", "limit": 3}, CONVERSATION, 200),
    (
        "search_messages",
        {"query": "q", "session_id": "s1", "limit": 3, "threshold": 0.5},
        [MESSAGE],
        200,
    ),
    (
        "list_sessions",
        {"limit": 5},
        [{"session_id": "s1", "message_count": 1, "created_at": TS}],
        200,
    ),
    ("delete_message", {"message_id": ID + "01"}, {"deleted": True}, 200),
    ("clear_session", {"session_id": "s1"}, None, 204),
    ("add_entity", {"name": "Alice", "entity_type": "PERSON", "description": "d"}, ENTITY, 200),
    (
        "add_preference",
        {"category": "food", "preference": "pizza", "context": "c"},
        {"id": ID + "06", "category": "food", "preference": "pizza"},
        200,
    ),
    (
        "add_fact",
        {"subject": "Alice", "predicate": "KNOWS", "obj": "Bob"},
        {"id": ID + "07", "subject": "Alice", "predicate": "KNOWS", "object": "Bob"},
        200,
    ),
    ("search_entities", {"query": "Al", "limit": 3}, [ENTITY], 200),
    (
        "search_preferences",
        {"query": "pi", "category": "food", "limit": 3},
        [{"id": ID + "06", "category": "food", "preference": "pizza"}],
        200,
    ),
    ("get_entity_by_name", {"name": "Alice"}, ENTITY, 200),
    (
        "get_related_entities",
        {"entity_id": ID + "03", "relationship_type": "KNOWS", "depth": 2},
        [ENTITY],
        200,
    ),
    ("start_trace", {"session_id": "s1", "task": "t"}, TRACE, 200),
    (
        "add_step",
        {"trace_id": ID + "04", "thought": "th", "action": "ac", "observation": "ob"},
        {"id": ID + "08", "trace_id": ID + "04", "step_number": 1},
        200,
    ),
    (
        "record_tool_call",
        {
            "step_id": ID + "08",
            "tool_name": "search",
            "arguments": {"q": "x"},
            "result": {"hits": 1},
            "status": "failure",
            "duration_ms": 12,
            "error": "e",
        },
        {"id": ID + "09", "tool_name": "search", "status": "failure"},
        200,
    ),
    ("complete_trace", {"trace_id": ID + "04", "outcome": "done", "success": False}, TRACE, 200),
    ("get_trace_with_steps", {"trace_id": ID + "04"}, TRACE, 200),
    ("list_traces", {"session_id": "s1", "limit": 3}, [TRACE], 200),
    ("get_tool_stats", {"tool_name": "search"}, [{"name": "search", "total_calls": 1}], 200),
    (
        "add_relationship",
        {
            "source_id": ID + "03",
            "target_id": ID + "10",
            "relationship_type": "KNOWS",
            "properties": {"since": "2020"},
        },
        {
            "id": ID + "11",
            "source_id": ID + "03",
            "target_id": ID + "10",
            "relationship_type": "KNOWS",
        },
        200,
    ),
    (
        "merge_duplicate_entities",
        {"source_id": ID + "03", "target_id": ID + "10", "canonical_name": "Alice"},
        ENTITY,
        200,
    ),
    ("get_similar_traces", {"task": "t", "limit": 3, "success_only": False}, [TRACE], 200),
    ("create_conversation", {"user_id": "u1", "metadata": {"k": "v"}}, CONVERSATION, 200),
    ("list_conversations", {"limit": 3}, [CONVERSATION], 200),
    ("get_conversation_metadata", {"conversation_id": ID + "02"}, CONVERSATION, 200),
    ("delete_conversation", {"conversation_id": ID + "02"}, None, 204),
    (
        "get_context",
        {"conversation_id": ID + "02"},
        {"reflections": [], "observations": [], "recent_messages": [MESSAGE]},
        200,
    ),
    (
        "bulk_add_messages",
        {"conversation_id": ID + "02", "messages": [{"role": "user", "content": "Hi"}]},
        [MESSAGE],
        200,
    ),
    (
        "get_observations",
        {"conversation_id": ID + "02", "limit": 3},
        [{"id": ID + "12", "conversation_id": ID + "02", "content": "o", "created_at": TS}],
        200,
    ),
    (
        "get_reflections",
        {"conversation_id": ID + "02"},
        [{"id": ID + "13", "conversation_id": ID + "02", "content": "r", "created_at": TS}],
        200,
    ),
    ("list_entities", {"type": "PERSON", "limit": 3}, [ENTITY], 200),
    ("get_entity", {"entity_id": ID + "03"}, ENTITY, 200),
    ("update_entity", {"entity_id": ID + "03", "name": "Al", "description": "d"}, ENTITY, 200),
    ("delete_entity", {"entity_id": ID + "03"}, None, 204),
    (
        "set_entity_feedback",
        {"entity_id": ID + "03", "user_score": 0.5, "confirmed": True},
        {"id": ID + "03", "updated": True},
        200,
    ),
    ("get_entity_history", {"entity_id": ID + "03"}, {"entity_id": ID + "03", "mentions": []}, 200),
    (
        "merge_entities",
        {"source_id": ID + "03", "target_id": ID + "10"},
        {"source_id": ID + "03", "target_id": ID + "10", "status": "merged"},
        200,
    ),
    ("get_entity_graph", {}, {"nodes": [], "edges": []}, 200),
    (
        "record_step",
        {"conversation_id": ID + "02", "reasoning": "r", "action_taken": "a", "result": "ok"},
        AGENT_STEP,
        200,
    ),
    ("list_steps", {"conversation_id": ID + "02"}, [AGENT_STEP], 200),
    (
        "explain_step",
        {"step_id": ID + "05"},
        AGENT_STEP | {"tool_calls": [], "influenced_entities": [ENTITY]},
        200,
    ),
    (
        "get_trace_by_conversation",
        {"conversation_id": ID + "02"},
        {"conversation_id": ID + "02", "steps": [AGENT_STEP], "tool_calls": []},
        200,
    ),
    ("get_entity_provenance", {"entity_id": ID + "03"}, {"entity_id": ID + "03", "steps": []}, 200),
    (
        "cypher_query",
        {"cypher": "RETURN $x AS x", "params": {"x": 1}},
        {"columns": ["x"], "rows": [[1]]},
        200,
    ),
]


@respx.mock
@pytest.mark.parametrize(
    "method, request_body, upstream_body, status",
    PROTOCOL_METHODS,
    ids=[m[0] for m in PROTOCOL_METHODS],
)
async def test_each_protocol_method_calls_the_client_with_every_argument(
    client, method, request_body, upstream_body, status
):
    upstream = respx.post(f"{UPSTREAM}/{method}").mock(
        return_value=httpx.Response(204)
        if upstream_body is None
        else httpx.Response(200, json=upstream_body)
    )

    reply = await handle(client, method, _body(request_body))

    sent = _sent(upstream)
    assert {k: sent.get(k) for k in request_body} == request_body
    assert reply.status == status, reply.body


@respx.mock
async def test_list_conversations_returns_the_bare_list_of_the_bridge_protocol(client):
    respx.post(f"{UPSTREAM}/list_conversations").mock(
        return_value=httpx.Response(200, json=[CONVERSATION])
    )

    reply = await handle(client, "list_conversations", _body({"limit": 5}))

    assert reply.status == 200
    assert json.loads(reply.body) == [CONVERSATION]


@respx.mock
async def test_list_entities_returns_the_bare_list_of_the_bridge_protocol(client):
    respx.post(f"{UPSTREAM}/list_entities").mock(return_value=httpx.Response(200, json=[ENTITY]))

    reply = await handle(client, "list_entities", _body({"limit": 5}))

    assert reply.status == 200
    assert [e["id"] for e in json.loads(reply.body)] == [ENTITY["id"]]


@respx.mock
async def test_get_related_entities_returns_the_bare_list_of_the_bridge_protocol(
    client,
):
    respx.post(f"{UPSTREAM}/get_related_entities").mock(
        return_value=httpx.Response(200, json=[ENTITY])
    )

    body = _body({"entity_id": ID + "03"})
    reply = await handle(client, "get_related_entities", body)

    assert reply.status == 200
    assert [e["id"] for e in json.loads(reply.body)] == [ENTITY["id"]]


@respx.mock
async def test_list_traces_returns_the_bare_list_of_the_bridge_protocol(client):
    respx.post(f"{UPSTREAM}/list_traces").mock(
        return_value=httpx.Response(200, json=[TRACE])
    )

    reply = await handle(client, "list_traces", _body({"limit": 5}))

    assert reply.status == 200
    assert [t["id"] for t in json.loads(reply.body)] == [TRACE["id"]]
