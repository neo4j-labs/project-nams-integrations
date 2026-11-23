from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import pytest
import respx

from neo4j_nams import MemoryClient, NotSupportedError

pytestmark = pytest.mark.unit

REVIEW_METHODS: dict[str, Callable[[MemoryClient], Awaitable[Any]]] = {
    "list": lambda c: c.reviews.list(),
    "get_stats": lambda c: c.reviews.get_stats(),
    "decide": lambda c: c.reviews.decide("e-2", "e-1", "reject"),
    "reopen": lambda c: c.reviews.reopen("e-2", "e-1"),
}


@pytest.mark.parametrize("method", sorted(REVIEW_METHODS))
async def test_a_reviews_method_is_not_supported_on_the_bridge_and_sends_nothing(
    method: str,
) -> None:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(NotSupportedError):
                await REVIEW_METHODS[method](client)
            assert not route.called
    finally:
        await client.close()
