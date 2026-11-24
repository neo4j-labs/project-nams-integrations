"""list_entities and get_entity_graph take from_ and to as datetimes, which
JSON cannot carry: any other value is refused before any request."""

from __future__ import annotations

from typing import Any

import pytest
import respx

from neo4j_nams import MemoryClient, ValidationError

pytestmark = pytest.mark.unit


@pytest.mark.parametrize(
    ("method", "name", "call"),
    [
        (
            "list_entities",
            "from_",
            lambda c: c.long_term.list_entities(from_="2026-08-01"),
        ),
        ("list_entities", "to", lambda c: c.long_term.list_entities(to=1754006400)),
        (
            "get_entity_graph",
            "from_",
            lambda c: c.long_term.get_entity_graph(from_="2026-08-01"),
        ),
        (
            "get_entity_graph",
            "to",
            lambda c: c.long_term.get_entity_graph(to=1754006400),
        ),
    ],
)
async def test_a_bound_that_is_not_a_datetime_is_refused_before_any_request(
    method: str, name: str, call: Any
) -> None:
    client = MemoryClient(endpoint="http://nams.test/v1", api_key="nams_test")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(ValidationError) as raised:
                await call(client)
            assert not route.called
    finally:
        await client.close()

    assert str(raised.value) == f"{method}: {name} must be a datetime"
