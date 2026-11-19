"""Integration tests — RestTransport with a mocked httpx backend (respx).

Validates that bridge-style method calls correctly assemble the right HTTP
request, headers, body, and parse the response back into typed dataclasses.
"""

from __future__ import annotations

import json

import httpx
import pytest
import respx

from neo4j_nams import EntityResolution, MemoryClient, ToolStats
from neo4j_nams.errors import (
    AuthenticationError,
    ExternalDatabaseError,
    NotSupportedError,
    TransportError,
)


ENDPOINT = "https://memory.test/v1"


@pytest.fixture
async def client():
    c = MemoryClient(endpoint=ENDPOINT, api_key="nams_test_key")
    yield c
    await c.close()


@pytest.mark.integration
@respx.mock
async def test_create_conversation_request_and_parse(client: MemoryClient):
    route = respx.post(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(
            200,
            json={
                "id": "conv-uuid-1",
                "userId": "alice",
                "workspaceId": "ws-1",
                "createdAt": "2026-05-07T00:00:00Z",
            },
        )
    )

    conv = await client.short_term.create_conversation(user_id="alice", metadata={"source": "e2e"})

    assert route.called
    request = route.calls[0].request
    assert request.headers["Authorization"] == "Bearer nams_test_key"
    assert request.headers["Content-Type"] == "application/json"
    assert b"alice" in request.content

    assert conv.id == "conv-uuid-1"
    assert conv.user_id == "alice"
    assert conv.workspace_id == "ws-1"


@pytest.mark.integration
@respx.mock
async def test_path_params_substituted(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations/conv-42/context").mock(
        return_value=httpx.Response(
            200,
            json={
                "reflections": [
                    {
                        "id": "r1",
                        "conversationId": "conv-42",
                        "content": "user values clarity",
                        "createdAt": "x",
                    }
                ],
                "observations": [
                    {
                        "id": "o1",
                        "conversationId": "conv-42",
                        "content": "long-form messages",
                        "createdAt": "x",
                    }
                ],
                "recentMessages": [{"id": "m1", "role": "user", "content": "hello"}],
            },
        )
    )

    ctx = await client.short_term.get_context("conv-42")
    assert len(ctx.reflections) == 1
    assert ctx.reflections[0].content == "user values clarity"
    assert len(ctx.observations) == 1
    assert len(ctx.recent_messages) == 1


@pytest.mark.integration
@respx.mock
async def test_list_conversations_unwraps_envelope(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(
            200,
            json={
                "conversations": [
                    {"id": "c1", "userId": "alice", "createdAt": "x"},
                    {"id": "c2", "userId": "bob", "createdAt": "y"},
                ]
            },
        )
    )

    convs = (await client.short_term.list_conversations(limit=10)).conversations
    assert len(convs) == 2
    assert convs[0].id == "c1"
    assert convs[1].user_id == "bob"


@pytest.mark.integration
@respx.mock
async def test_get_conversation_returns_newest_first_listing_in_insertion_order(
    client: MemoryClient,
):
    respx.get(f"{ENDPOINT}/conversations/conv-1/messages").mock(
        return_value=httpx.Response(
            200,
            json={
                "messages": [
                    {"id": "m2", "role": "assistant", "content": "second"},
                    {"id": "m1", "role": "user", "content": "first"},
                ]
            },
        )
    )

    conv = await client.short_term.get_conversation("conv-1")
    assert [m.content for m in conv.messages] == ["first", "second"]


@pytest.mark.integration
@respx.mock
async def test_search_messages_omits_unset_threshold(client: MemoryClient):
    route = respx.post(f"{ENDPOINT}/conversations/conv-1/search").mock(
        return_value=httpx.Response(200, json={"messages": []})
    )

    await client.short_term.search_messages("nobel", session_id="conv-1")
    assert json.loads(route.calls[0].request.content) == {"query": "nobel", "limit": 10}


@pytest.mark.integration
@respx.mock
async def test_search_messages_keeps_results_at_or_above_threshold_and_unscored(
    client: MemoryClient,
):
    route = respx.post(f"{ENDPOINT}/conversations/conv-1/search").mock(
        return_value=httpx.Response(
            200,
            json={
                "messages": [
                    {"id": "m1", "role": "user", "content": "a", "score": 0.9},
                    {"id": "m2", "role": "user", "content": "b", "score": 0.2},
                    {"id": "m3", "role": "user", "content": "c", "score": 0.5},
                    {"id": "m4", "role": "user", "content": "d"},
                ]
            },
        )
    )

    found = await client.short_term.search_messages(
        "nobel", session_id="conv-1", threshold=0.5
    )

    assert [m.id for m in found] == ["m1", "m3", "m4"]
    assert json.loads(route.calls[0].request.content) == {"query": "nobel", "limit": 10}


@pytest.mark.integration
@respx.mock
async def test_search_entities_unwraps_envelope(client: MemoryClient):
    respx.post(f"{ENDPOINT}/entities/search").mock(
        return_value=httpx.Response(
            200,
            json={"entities": [{"id": "e1", "name": "Alice", "type": "person", "createdAt": "x"}]},
        )
    )

    entities = await client.long_term.search_entities("alice")
    assert len(entities) == 1
    assert entities[0].name == "Alice"


MERGED = {"id": "e1", "resolution": "merged", "merged_into": "e1", "confidence": 0.93}


@pytest.mark.integration
@pytest.mark.parametrize(
    ("matches", "expected_id"),
    [
        (
            [
                {"id": "e1", "name": "Acme Corp", "matchKind": "name"},
                {"id": "e2", "name": "ACME", "matchKind": "alias"},
            ],
            "e1",
        ),
        ([], None),
    ],
    ids=["returns the best match", "returns None when nothing matches"],
)
@respx.mock
async def test_get_entity_by_name(
    client: MemoryClient, matches: list, expected_id: str | None
):
    route = respx.get(f"{ENDPOINT}/entities/by-name").mock(
        return_value=httpx.Response(200, json={"entities": matches})
    )

    e = await client.long_term.get_entity_by_name("Acme Corporation")

    assert dict(route.calls.last.request.url.params) == {"name": "Acme Corporation"}
    assert (e.id if e else None) == expected_id


@pytest.mark.integration
@pytest.mark.parametrize(
    ("canonical", "expected"),
    [
        (
            httpx.Response(
                200,
                json={"id": "e1", "name": "Alice", "type": "person", "description": "A traveller"},
            ),
            {"id": "e1", "name": "Alice", "type": "person", "description": "A traveller"},
        ),
        (
            httpx.Response(404, json={"error": "entity not found"}),
            {"id": "e1", "name": "Alice Smith", "type": "PERSON", "description": None},
        ),
    ],
    ids=["returns the existing entity", "returns what was sent when it is gone"],
)
@respx.mock
async def test_add_entity_reports_a_merge(
    client: MemoryClient, canonical: httpx.Response, expected: dict
):
    respx.post(f"{ENDPOINT}/entities").mock(return_value=httpx.Response(200, json=MERGED))
    get = respx.get(f"{ENDPOINT}/entities/e1").mock(return_value=canonical)

    e = await client.long_term.add_entity("Alice Smith", "PERSON")

    assert get.call_count == 1
    assert {k: getattr(e, k) for k in expected} == expected
    assert e.resolution == EntityResolution(outcome="merged", merged_into="e1", confidence=0.93)


@pytest.mark.integration
@respx.mock
async def test_add_entity_reports_no_resolution_for_a_created_answer(client: MemoryClient):
    respx.post(f"{ENDPOINT}/entities").mock(
        return_value=httpx.Response(
            201,
            json={
                "id": "e2",
                "name": "Alice Smith",
                "type": "PERSON",
                "resolution": "review_pending",
                "duplicate_of": "e1",
            },
        )
    )

    e = await client.long_term.add_entity("Alice Smith", "PERSON")

    assert (e.id, e.name, e.resolution) == ("e2", "Alice Smith", None)
    assert len(respx.calls) == 1


@pytest.mark.integration
@respx.mock
async def test_add_entity_fails_when_the_merged_entity_cannot_be_read(client: MemoryClient):
    respx.post(f"{ENDPOINT}/entities").mock(return_value=httpx.Response(200, json=MERGED))
    respx.get(f"{ENDPOINT}/entities/e1").mock(
        return_value=httpx.Response(500, json={"error": "internal"})
    )

    with pytest.raises(TransportError) as exc_info:
        await client.long_term.add_entity("Alice Smith", "PERSON")
    assert exc_info.value.status_code == 500


@pytest.mark.integration
@respx.mock
async def test_set_entity_feedback_round_trip(client: MemoryClient):
    respx.put(f"{ENDPOINT}/entities/e1/feedback").mock(
        return_value=httpx.Response(200, json={"id": "e1", "updated": True})
    )

    result = await client.long_term.set_entity_feedback("e1", user_score=0.95, confirmed=True)
    assert result.id == "e1"
    assert result.updated is True


@pytest.mark.integration
@respx.mock
async def test_get_tool_stats_without_a_tool_name_sends_no_filter(client: MemoryClient):
    route = respx.get(f"{ENDPOINT}/reasoning/tools/stats").mock(
        return_value=httpx.Response(
            200,
            json={
                "tools": [
                    {
                        "name": "lookup",
                        "totalCalls": 1,
                        "successfulCalls": 1,
                        "failedCalls": 0,
                        "successRate": 1.0,
                        "avgDurationMs": None,
                    }
                ]
            },
        )
    )

    stats = await client.reasoning.get_tool_stats()

    assert route.calls[0].request.url.query == b""
    assert stats == [
        ToolStats(name="lookup", total_calls=1, successful_calls=1, success_rate=1.0)
    ]


@pytest.mark.integration
@respx.mock
async def test_get_trace_with_steps_reads_a_trace_nams_does_not_find_as_none(
    client: MemoryClient,
):
    respx.get(f"{ENDPOINT}/reasoning/traces/trace-1").mock(
        return_value=httpx.Response(404, json={"error": "trace not found"})
    )

    assert await client.reasoning.get_trace_with_steps("trace-1") is None


@pytest.mark.integration
@respx.mock
async def test_get_trace_with_steps_raises_any_other_failure(client: MemoryClient):
    respx.get(f"{ENDPOINT}/reasoning/traces/trace-1").mock(
        return_value=httpx.Response(424, json={"error": "external_database_error"})
    )

    with pytest.raises(ExternalDatabaseError):
        await client.reasoning.get_trace_with_steps("trace-1")


@pytest.mark.integration
@respx.mock
async def test_cypher_query_passes_params(client: MemoryClient):
    route = respx.post(f"{ENDPOINT}/query").mock(
        return_value=httpx.Response(
            200,
            json={"columns": ["name"], "rows": [["Alice"]], "stats": {"queryTime": 3}},
        )
    )

    result = await client.query.cypher("MATCH (n:Entity) RETURN n.name AS name LIMIT $n", {"n": 1})
    assert route.called
    body = route.calls[0].request.content
    assert b"MATCH" in body
    assert result.columns == ["name"]
    assert result.rows == [["Alice"]]


@pytest.mark.integration
@respx.mock
async def test_401_raises_authentication_error(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(401, json={"error": "bad token"})
    )

    with pytest.raises(AuthenticationError):
        await client.short_term.list_conversations()


@pytest.mark.integration
@respx.mock
async def test_500_raises_transport_error(client: MemoryClient):
    respx.post(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(500, json={"error": "boom"})
    )

    with pytest.raises(TransportError) as exc_info:
        await client.short_term.create_conversation(user_id="x")
    assert exc_info.value.status_code == 500


@pytest.mark.integration
async def test_legacy_method_unsupported_on_rest():
    c = MemoryClient(endpoint=ENDPOINT, api_key="k")
    with pytest.raises(NotSupportedError):
        await c.long_term.add_preference("style", "concise")
    await c.close()


@pytest.mark.integration
@respx.mock
async def test_token_provider_called_per_request():
    calls = {"n": 0}

    def fresh_token() -> str:
        calls["n"] += 1
        return f"nams_token_{calls['n']}"

    c = MemoryClient(endpoint=ENDPOINT, token_provider=fresh_token)
    route = respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(200, json={"conversations": []})
    )

    await c.short_term.list_conversations()
    await c.short_term.list_conversations()

    assert calls["n"] == 2
    auth1 = route.calls[0].request.headers["Authorization"]
    auth2 = route.calls[1].request.headers["Authorization"]
    assert auth1 == "Bearer nams_token_1"
    assert auth2 == "Bearer nams_token_2"
    await c.close()


@pytest.mark.integration
async def test_transport_auto_selection():
    rest_client = MemoryClient(endpoint="https://memory.neo4jlabs.com/v1", api_key="k")
    bridge_client = MemoryClient(endpoint="http://localhost:3001", api_key="k")

    from neo4j_nams.transport import BridgeTransport, RestTransport

    assert isinstance(rest_client._transport, RestTransport)
    assert isinstance(bridge_client._transport, BridgeTransport)

    await rest_client.close()
    await bridge_client.close()


def _memory_all(status: str) -> httpx.Response:
    return httpx.Response(200, json={"status": status, "deleted": {"conversations": 1}})


@pytest.mark.integration
@respx.mock
async def test_clear_all_data_deletes_again_while_nams_answers_incomplete(
    client: MemoryClient,
):
    route = respx.delete(f"{ENDPOINT}/memory/all").mock(
        side_effect=[
            _memory_all("incomplete"),
            _memory_all("incomplete"),
            _memory_all("deleted"),
        ]
    )

    assert await client.clear_all_data() is None
    assert route.call_count == 3


@pytest.mark.integration
@respx.mock
async def test_clear_all_data_raises_when_nams_refuses(client: MemoryClient):
    respx.delete(f"{ENDPOINT}/memory/all").mock(
        return_value=httpx.Response(403, json={"error": "insufficient scope"})
    )

    with pytest.raises(AuthenticationError):
        await client.clear_all_data()


@pytest.mark.integration
@respx.mock
async def test_merge_duplicate_entities_fails_with_the_put_error_and_undoes_nothing(
    client: MemoryClient,
):
    merge = respx.post(f"{ENDPOINT}/entities/source-1/merge").mock(
        return_value=httpx.Response(
            200,
            json={
                "status": "merged",
                "sourceId": "source-1",
                "targetId": "target-1",
                "entity": {"id": "target-1", "name": "Alice", "type": "PERSON"},
            },
        )
    )
    rename = respx.put(f"{ENDPOINT}/entities/target-1").mock(
        return_value=httpx.Response(424, json={"error": "external_db_error"})
    )

    with pytest.raises(ExternalDatabaseError) as failure:
        await client.long_term.merge_duplicate_entities(
            "source-1", "target-1", canonical_name="Alice Smith"
        )

    assert failure.value.status_code == 424
    assert failure.value.code == "external_db_error"
    assert merge.call_count == 1
    assert rename.call_count == 1
    assert len(respx.calls) == 2


@pytest.mark.integration
@respx.mock
async def test_download_returns_the_zip_bytes_of_the_served_version_when_none_is_given(
    client: MemoryClient,
):
    zip_bytes = b"PK\x05\x06" + bytes(18) + b"\xff"
    route = respx.get(f"{ENDPOINT}/skills/sk-1/download").mock(
        return_value=httpx.Response(
            200, content=zip_bytes, headers={"Content-Type": "application/zip"}
        )
    )

    assert await client.skills.download("sk-1") == zip_bytes
    assert route.calls.last.request.url.query == b""
