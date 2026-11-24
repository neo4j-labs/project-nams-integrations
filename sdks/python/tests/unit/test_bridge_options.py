"""The TCK bridge protocol has no cursor, offset, entity type filter, entity
properties, entity sort or order, creation-time bounds, graph limit,
related-entities limit or relationship confidence for these methods: the
bridge refuses each before any request rather than drop it."""

from __future__ import annotations

import json
from datetime import datetime, timezone

import pytest
import respx

from neo4j_nams import (
    MemoryClient,
    NotSupportedError,
    RelatedEntity,
    RelatedEntityList,
)

pytestmark = pytest.mark.unit

_EPOCH = datetime(1970, 1, 1, tzinfo=timezone.utc)


@pytest.mark.parametrize(
    ("method", "param", "call"),
    [
        (
            "list_conversations",
            "cursor",
            lambda c: c.short_term.list_conversations(cursor="cur-1"),
        ),
        (
            "add_entity",
            "properties",
            lambda c: c.long_term.add_entity(
                "Alice", "PERSON", properties={"home_town": "Bern"}
            ),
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
        ("get_entity_graph", "type", lambda c: c.long_term.get_entity_graph(type="PERSON")),
        ("get_entity_graph", "from_", lambda c: c.long_term.get_entity_graph(from_=_EPOCH)),
        ("get_entity_graph", "to", lambda c: c.long_term.get_entity_graph(to=_EPOCH)),
        ("list_entities", "sort", lambda c: c.long_term.list_entities(sort="name")),
        ("list_entities", "order", lambda c: c.long_term.list_entities(order="asc")),
        ("list_entities", "cursor", lambda c: c.long_term.list_entities(cursor="cur-1")),
        ("list_entities", "from_", lambda c: c.long_term.list_entities(from_=_EPOCH)),
        ("list_entities", "to", lambda c: c.long_term.list_entities(to=_EPOCH)),
        (
            "add_relationship",
            "confidence",
            lambda c: c.long_term.add_relationship("e-1", "e-2", "WORKS_AT", confidence=0.8),
        ),
        (
            "get_related_entities",
            "limit",
            lambda c: c.long_term.get_related_entities("e-1", limit=10),
        ),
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


async def test_get_related_entities_on_the_bridge_sends_the_depth_and_reads_the_list():
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.post("http://bridge.test/get_related_entities").respond(
                200, json=[{"id": "e-2", "name": "Acme", "type": "ORGANIZATION"}]
            )
            related = await client.long_term.get_related_entities(
                "e-1", relationship_type="WORKS_AT", depth=5
            )
    finally:
        await client.close()

    assert json.loads(route.calls[0].request.content) == {
        "entity_id": "e-1",
        "relationship_type": "WORKS_AT",
        "depth": 5,
    }
    assert related == RelatedEntityList(
        entities=[RelatedEntity(id="e-2", name="Acme", type="ORGANIZATION")]
    )
