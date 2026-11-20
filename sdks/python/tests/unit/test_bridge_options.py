"""The TCK bridge protocol has no cursor, offset, entity type filter or graph
limit for these methods: the bridge refuses each before any request rather
than drop it."""

from __future__ import annotations

import pytest
import respx

from neo4j_nams import MemoryClient, NotSupportedError

pytestmark = pytest.mark.unit


@pytest.mark.parametrize(
    ("method", "param", "call"),
    [
        (
            "list_conversations",
            "cursor",
            lambda c: c.short_term.list_conversations(cursor="cur-1"),
        ),
        (
            "search_entities",
            "type",
            lambda c: c.long_term.search_entities("Alice", type="PERSON"),
        ),
        (
            "get_entity_by_name",
            "type",
            lambda c: c.long_term.get_entity_by_name("Alice", type="PERSON"),
        ),
        ("get_entity_graph", "limit", lambda c: c.long_term.get_entity_graph(limit=10)),
        ("list_traces", "offset", lambda c: c.reasoning.list_traces(offset=0)),
        ("cypher_query", "offset", lambda c: c.query.cypher("RETURN 1", offset=1000)),
    ],
)
async def test_an_option_the_bridge_protocol_lacks_is_not_supported_on_the_bridge_and_sends_nothing(
    method, param, call
):
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(NotSupportedError) as raised:
                await call(client)
            assert not route.called
    finally:
        await client.close()

    assert (
        str(raised.value)
        == f"Method '{method}' takes no '{param}' on BridgeTransport: it is REST-only"
    )
