from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import pytest
import respx

from neo4j_nams import MemoryClient, NotSupportedError

pytestmark = pytest.mark.unit

REST_ONLY_METHODS: dict[str, Callable[[MemoryClient], Awaitable[Any]]] = {
    "list_api_keys": lambda c: c.auth.list_api_keys(),
    "create_api_key": lambda c: c.auth.create_api_key("ci", "admin"),
    "revoke_api_key": lambda c: c.auth.revoke_api_key("key_1"),
    "rotate_api_key": lambda c: c.auth.rotate_api_key("key_1"),
    "reveal_api_key": lambda c: c.auth.reveal_api_key("key_1"),
    "refresh_access_token": lambda c: c.auth.refresh_access_token("refresh_1"),
}


@pytest.mark.parametrize("method", sorted(REST_ONLY_METHODS))
async def test_a_rest_only_auth_method_is_not_supported_on_the_bridge_and_sends_nothing(
    method: str,
) -> None:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(NotSupportedError):
                await REST_ONLY_METHODS[method](client)
            assert not route.called
    finally:
        await client.close()
