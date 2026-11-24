from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import httpx
import pytest
import respx

from neo4j_nams import (
    MemoryClient,
    NewEntity,
    NewRelationship,
    NotSupportedError,
    UserMemoryCounts,
    ValidationError,
)

pytestmark = pytest.mark.unit

ENT = "3f2b8c1e-5d4a-4e7b-9c6f-000000000011"

SCOPED_CALLS: dict[str, Callable[[MemoryClient, str], Awaitable[Any]]] = {
    "short_term.list_conversations": lambda c, u: c.short_term.list_conversations(
        user_id=u
    ),
    "short_term.search_messages": lambda c, u: c.short_term.search_messages(
        "hotels", user_id=u
    ),
    "long_term.add_entity": lambda c, u: c.long_term.add_entity(
        "Alice", "PERSON", user_id=u
    ),
    "long_term.search_entities": lambda c, u: c.long_term.search_entities(
        "Alice", user_id=u
    ),
    "long_term.list_entities": lambda c, u: c.long_term.list_entities(user_id=u),
    "long_term.get_entity": lambda c, u: c.long_term.get_entity(ENT, user_id=u),
    "long_term.get_entity_history": lambda c, u: c.long_term.get_entity_history(
        ENT, user_id=u
    ),
    "long_term.get_entity_graph": lambda c, u: c.long_term.get_entity_graph(user_id=u),
    "long_term.count_entities": lambda c, u: c.long_term.count_entities(user_id=u),
    "long_term.get_entity_by_name": lambda c, u: c.long_term.get_entity_by_name(
        "Alice", user_id=u
    ),
    "long_term.get_related_entities": lambda c, u: c.long_term.get_related_entities(
        ENT, user_id=u
    ),
    "long_term.add_relationship": lambda c, u: c.long_term.add_relationship(
        ENT, ENT, "KNOWS", user_id=u
    ),
    "long_term.bulk_add_entities": lambda c, u: c.long_term.bulk_add_entities(
        [NewEntity("Alice", "PERSON", user_id=u)]
    ),
    "long_term.bulk_add_relationships": lambda c, u: c.long_term.bulk_add_relationships(
        [NewRelationship(ENT, ENT, "KNOWS", user_id=u)]
    ),
    "long_term.expand_graph": lambda c, u: c.long_term.expand_graph(ENT, user_id=u),
    "reasoning.get_similar_traces": lambda c, u: c.reasoning.get_similar_traces(
        "Find a hotel", user_id=u
    ),
    "reasoning.list_traces": lambda c, u: c.reasoning.list_traces(user_id=u),
    "reasoning.search_steps": lambda c, u: c.reasoning.search_steps(
        "hotels", user_id=u
    ),
    "delete_user_memory": lambda c, u: c.delete_user_memory(u),
}


async def _refused(
    endpoint: str, method: str, user_id: str, error: type[Exception]
) -> None:
    client = MemoryClient(endpoint=endpoint, api_key="nams_test")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route().mock(return_value=httpx.Response(200, json={}))
            with pytest.raises(error):
                await SCOPED_CALLS[method](client, user_id)
            assert not route.called
    finally:
        await client.close()


@pytest.mark.parametrize("method", sorted(SCOPED_CALLS))
async def test_a_user_on_the_bridge_is_not_supported_and_sends_nothing(
    method: str,
) -> None:
    await _refused("http://bridge.test", method, "alice", NotSupportedError)


@pytest.mark.parametrize("user_id", ["", " \t"])
@pytest.mark.parametrize("endpoint", ["http://bridge.test", "https://memory.test/v1"])
@pytest.mark.parametrize("method", sorted(SCOPED_CALLS))
async def test_a_blank_user_is_refused_before_any_request(
    endpoint: str, method: str, user_id: str
) -> None:
    await _refused(endpoint, method, user_id, ValidationError)


async def test_an_entity_that_nams_merged_is_read_in_the_memory_of_the_users_add() -> (
    None
):
    client = MemoryClient(endpoint="https://memory.test/v1", api_key="nams_test")
    try:
        with respx.mock(assert_all_called=False) as router:
            router.post("https://memory.test/v1/entities").mock(
                return_value=httpx.Response(
                    200, json={"id": ENT, "resolution": "merged", "merged_into": ENT}
                )
            )
            read = router.get(f"https://memory.test/v1/entities/{ENT}").mock(
                return_value=httpx.Response(404, json={"error": "not found"})
            )
            entity = await client.long_term.add_entity(
                "Alice", "PERSON", user_id="alice"
            )
            assert read.calls[0].request.url.params["userId"] == "alice"
            assert entity.user_id == "alice"
    finally:
        await client.close()


async def test_create_conversation_sends_its_user_on_the_bridge() -> None:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.post("http://bridge.test/create_conversation").mock(
                return_value=httpx.Response(200, json={"id": "c-1", "user_id": "alice"})
            )
            await client.short_term.create_conversation(user_id="alice")
            assert route.calls[0].request.read() == b'{"user_id":"alice"}'
    finally:
        await client.close()


def _deleted(status: str, **counts: int) -> httpx.Response:
    return httpx.Response(
        200, json={"status": status, "userId": "alice", "deleted": counts}
    )


async def test_delete_user_memory_deletes_again_while_nams_answers_incomplete_and_adds_up_the_counts() -> (
    None
):
    client = MemoryClient(endpoint="https://memory.test/v1", api_key="nams_test")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.delete(
                "https://memory.test/v1/memory", params={"userId": "alice"}
            ).mock(
                side_effect=[
                    _deleted("incomplete", conversations=1, messages=40),
                    _deleted("incomplete", messages=40, toolCalls=3),
                    _deleted("deleted", messages=1, entities=2),
                ]
            )
            result = await client.delete_user_memory("alice")
            assert route.call_count == 3
    finally:
        await client.close()

    assert result.user_id == "alice"
    assert result.deleted == UserMemoryCounts(
        conversations=1, messages=81, entities=2, tool_calls=3
    )
