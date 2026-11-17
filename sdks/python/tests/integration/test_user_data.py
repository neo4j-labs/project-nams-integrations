"""User data crosses the REST transport with its keys as written, in both
directions: metadata, Cypher params and rows, and tool-call arguments and
result, which REST sends as their JSON text."""

from __future__ import annotations

import json

import httpx
import pytest
import respx

from neo4j_nams import MemoryClient

ENDPOINT = "https://memory.test/v1"
CONV = "c1"
METADATA = {
    "source_app": "web",
    "traceId": "t-1",
    "nested": {"inner_key": {"deepKey": "v"}},
}


@pytest.fixture
async def client():
    c = MemoryClient(endpoint=ENDPOINT, api_key="nams_test_key")
    yield c
    await c.close()


def sent(route: respx.Route) -> dict:
    return json.loads(route.calls[0].request.content)


@pytest.mark.integration
@respx.mock
async def test_message_metadata_is_sent_and_read_back_as_written(client: MemoryClient):
    route = respx.post(f"{ENDPOINT}/conversations/{CONV}/messages").mock(
        return_value=httpx.Response(
            201,
            json={
                "id": "m1",
                "conversationId": CONV,
                "role": "user",
                "content": "x",
                "metadata": METADATA,
            },
        )
    )

    message = await client.short_term.add_message(CONV, "user", "x", metadata=METADATA)

    assert sent(route)["metadata"] == METADATA
    assert message.metadata == METADATA


@pytest.mark.integration
@respx.mock
async def test_conversation_metadata_is_sent_and_read_back_as_written(
    client: MemoryClient,
):
    created = respx.post(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(
            201,
            json={
                "id": CONV,
                "userId": "alice",
                "workspaceId": "ws",
                "metadata": METADATA,
            },
        )
    )
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(
            200,
            json={
                "conversations": [{"id": CONV, "userId": "alice", "metadata": METADATA}]
            },
        )
    )

    conversation = await client.short_term.create_conversation(
        user_id="alice", metadata=METADATA
    )
    listed = await client.short_term.list_conversations()

    assert sent(created)["metadata"] == METADATA
    assert conversation.metadata == METADATA
    assert listed[0].metadata == METADATA


@pytest.mark.integration
@respx.mock
async def test_bulk_message_metadata_is_sent_and_read_back_as_written(
    client: MemoryClient,
):
    route = respx.post(f"{ENDPOINT}/conversations/{CONV}/messages/bulk").mock(
        return_value=httpx.Response(
            201,
            json={
                "messages": [
                    {"id": "m1", "role": "user", "content": "x", "metadata": METADATA}
                ]
            },
        )
    )

    messages = await client.short_term.bulk_add_messages(
        CONV, [{"role": "user", "content": "x", "metadata": METADATA}]
    )

    assert sent(route)["messages"][0]["metadata"] == METADATA
    assert messages[0].metadata == METADATA


@pytest.mark.integration
@respx.mock
async def test_cypher_params_and_rows_keep_their_keys(client: MemoryClient):
    route = respx.post(f"{ENDPOINT}/query").mock(
        return_value=httpx.Response(
            200,
            json={
                "columns": ["entityName", "entity_type"],
                "rows": [{"entityName": "Alice", "entity_type": "PERSON"}],
                "stats": {},
            },
        )
    )

    result = await client.query.cypher(
        "MATCH (e {userId: $user_id}) RETURN e.name AS entityName",
        {"user_id": "alice", "nested": {"inner_key": 1}},
    )

    assert sent(route)["params"] == {"user_id": "alice", "nested": {"inner_key": 1}}
    assert result.columns == ["entityName", "entity_type"]
    assert result.rows == [{"entityName": "Alice", "entity_type": "PERSON"}]


@pytest.mark.integration
@respx.mock
async def test_tool_call_arguments_and_result_are_sent_as_their_json_text(
    client: MemoryClient,
):
    route = respx.post(f"{ENDPOINT}/reasoning/tool-calls").mock(
        return_value=httpx.Response(
            201,
            json={
                "id": "t1",
                "stepId": "s1",
                "toolName": "search",
                "status": "success",
            },
        )
    )

    await client.reasoning.record_tool_call(
        "s1",
        "search",
        {"city_name": "Zürich", "maxResults": 3, "filter": "stars>=4"},
        result={"hotel_count": 3},
    )

    assert sent(route)["input"] == (
        '{"city_name":"Zürich","maxResults":3,"filter":"stars>=4"}'
    )
    assert sent(route)["output"] == '{"hotel_count":3}'
