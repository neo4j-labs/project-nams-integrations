from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import pytest
import respx

from neo4j_nams import (
    DatabaseConnectionInput,
    MemoryClient,
    NotSupportedError,
    RelationsConfig,
    ResolutionConfig,
)

pytestmark = pytest.mark.unit

CONNECTION = DatabaseConnectionInput(uri="neo4j+s://db.example.com", username="nams", password="secret")

WORKSPACE_METHODS: dict[str, Callable[[MemoryClient], Awaitable[Any]]] = {
    "create": lambda c: c.workspace.create("travel"),
    "list": lambda c: c.workspace.list(),
    "get": lambda c: c.workspace.get(),
    "rename": lambda c: c.workspace.rename("travel"),
    "delete": lambda c: c.workspace.delete(),
    "provision": lambda c: c.workspace.provision(),
    "reprovision": lambda c: c.workspace.reprovision(),
    "list_archives": lambda c: c.workspace.list_archives(),
    "list_members": lambda c: c.workspace.list_members(),
    "invite_member": lambda c: c.workspace.invite_member("viewer", email="ivy@example.com"),
    "remove_member": lambda c: c.workspace.remove_member("u-1"),
    "list_invitations": lambda c: c.workspace.list_invitations(),
    "revoke_invitation": lambda c: c.workspace.revoke_invitation("i-1"),
    "list_my_invitations": lambda c: c.workspace.list_my_invitations(),
    "accept_invitation": lambda c: c.workspace.accept_invitation("i-1"),
    "decline_invitation": lambda c: c.workspace.decline_invitation("i-1"),
    "leave": lambda c: c.workspace.leave("ws-1"),
    "get_database": lambda c: c.workspace.get_database(),
    "switch_database": lambda c: c.workspace.switch_database("external", connection=CONNECTION),
    "test_database_connection": lambda c: c.workspace.test_database_connection(CONNECTION),
    "reveal_database_credentials": lambda c: c.workspace.reveal_database_credentials(),
    "get_resolution_config": lambda c: c.workspace.get_resolution_config(),
    "set_resolution_config": lambda c: c.workspace.set_resolution_config(ResolutionConfig(top_k=10)),
    "get_relations_config": lambda c: c.workspace.get_relations_config(),
    "set_relations_config": lambda c: c.workspace.set_relations_config(
        RelationsConfig(allowed_types=["WORKS_AT"])
    ),
}


@pytest.mark.parametrize("method", sorted(WORKSPACE_METHODS))
async def test_a_workspace_method_is_not_supported_on_the_bridge_and_sends_nothing(
    method: str,
) -> None:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(NotSupportedError):
                await WORKSPACE_METHODS[method](client)
            assert not route.called
    finally:
        await client.close()
