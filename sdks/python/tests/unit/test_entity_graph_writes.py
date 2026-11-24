"""The bulk writes and the graph expansion have no TCK bridge method, and NAMS
stores entity properties as strings."""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import pytest
import respx

from neo4j_nams import (
    MemoryClient,
    NewEntity,
    NewRelationship,
    NotSupportedError,
    ValidationError,
)

pytestmark = pytest.mark.unit


async def _refused(
    endpoint: str, call: Callable[[MemoryClient], Awaitable[Any]], error: type[Exception]
) -> Exception:
    client = MemoryClient(endpoint=endpoint, api_key="nams_test")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(error) as raised:
                await call(client)
            assert not route.called
    finally:
        await client.close()
    return raised.value


@pytest.mark.parametrize(
    ("method", "call"),
    [
        ("expand_graph", lambda c: c.long_term.expand_graph("n1")),
        ("count_entities", lambda c: c.long_term.count_entities()),
        (
            "bulk_add_entities",
            lambda c: c.long_term.bulk_add_entities([NewEntity("Alice", "PERSON")]),
        ),
        (
            "bulk_add_relationships",
            lambda c: c.long_term.bulk_add_relationships(
                [NewRelationship("e1", "e2", "KNOWS")]
            ),
        ),
    ],
)
async def test_a_bulk_write_expansion_or_count_is_not_supported_on_the_bridge(
    method, call
):
    error = await _refused("http://bridge.test", call, NotSupportedError)

    assert (
        str(error) == f"Method '{method}' is not supported by BridgeTransport: it is REST-only"
    )


NOT_A_STRING: Any = {"home_town": "Bern", "visits": 3}


@pytest.mark.parametrize(
    ("method", "call"),
    [
        (
            "add_entity",
            lambda c: c.long_term.add_entity("Alice", "PERSON", properties=NOT_A_STRING),
        ),
        (
            "bulk_add_entities",
            lambda c: c.long_term.bulk_add_entities(
                [NewEntity("Alice", "PERSON", properties=NOT_A_STRING)]
            ),
        ),
    ],
)
async def test_a_property_that_is_not_a_string_is_refused_before_any_request(method, call):
    error = await _refused("https://memory.test/v1", call, ValidationError)

    assert str(error) == f'{method}: property "visits" must be a string'
