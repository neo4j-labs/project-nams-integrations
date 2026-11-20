from __future__ import annotations

import pytest
import respx

from neo4j_nams import MemoryClient, NotSupportedError

pytestmark = pytest.mark.unit


async def test_get_extraction_status_is_not_supported_on_the_bridge_and_sends_nothing() -> None:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(NotSupportedError):
                await client.short_term.get_extraction_status("c1")
            assert not route.called
    finally:
        await client.close()
