from __future__ import annotations

import json

import pytest
import respx

from neo4j_nams import DeleteConversationResult, MemoryClient, NotSupportedError

pytestmark = pytest.mark.unit

CONV = "11111111-1111-1111-1111-111111111111"


async def test_a_rest_delete_purges_nothing_unless_asked() -> None:
    client = MemoryClient(endpoint="http://nams.test/v1", api_key="nams_test_key")
    try:
        with respx.mock() as router:
            route = router.delete(f"http://nams.test/v1/conversations/{CONV}").respond(
                json={"status": "deleted"}
            )
            result = await client.short_term.delete_conversation(CONV)
            assert route.calls.last.request.url.query == b""
        assert result == DeleteConversationResult()
    finally:
        await client.close()


async def test_a_bridge_delete_sends_the_conversation_id_alone() -> None:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock() as router:
            route = router.post("http://bridge.test/delete_conversation").respond(204)
            result = await client.short_term.delete_conversation(CONV)
            assert json.loads(route.calls.last.request.content) == {
                "conversation_id": CONV
            }
        assert result == DeleteConversationResult()
    finally:
        await client.close()


async def test_a_bridge_delete_refuses_a_purge_and_sends_nothing() -> None:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(NotSupportedError):
                await client.short_term.delete_conversation(CONV, purge="extracted")
            assert not route.called
    finally:
        await client.close()
