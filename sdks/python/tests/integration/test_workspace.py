"""The workspace a client acts on, sent as X-Workspace-Id."""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import httpx
import pytest
import respx

from neo4j_nams import MemoryClient

pytestmark = pytest.mark.integration

ENDPOINT = "https://memory.test/v1"
WORKSPACE = "6f1c2a7e-0d4b-4c8e-9a51-3b7d2e8f4c10"


def record_workspace_headers(base: str, reply: Any) -> list[str | None]:
    """Answers every request under ``base`` and records the X-Workspace-Id each one carried."""
    seen: list[str | None] = []

    def answer(request: httpx.Request) -> httpx.Response:
        seen.append(request.headers.get("x-workspace-id"))
        return httpx.Response(200, json=reply)

    respx.route(url__startswith=base).mock(side_effect=answer)
    return seen


async def run(call: Callable[[MemoryClient], Awaitable[Any]], **options: Any) -> None:
    client = MemoryClient(api_key="nams_test_key", **options)
    try:
        await call(client)
    finally:
        await client.close()


@respx.mock
@pytest.mark.parametrize(
    "call",
    [
        pytest.param(lambda c: c.connect(), id="connect"),
        pytest.param(lambda c: c.short_term.list_conversations(), id="list_conversations"),
    ],
)
async def test_sends_workspace_id_as_x_workspace_id(call):
    seen = record_workspace_headers(ENDPOINT, {"conversations": []})

    await run(call, endpoint=ENDPOINT, workspace_id=WORKSPACE)

    assert seen == [WORKSPACE]


@respx.mock
async def test_reads_the_workspace_from_memory_workspace_id_when_the_option_is_absent(monkeypatch):
    monkeypatch.setenv("MEMORY_WORKSPACE_ID", WORKSPACE)
    seen = record_workspace_headers(ENDPOINT, {"conversations": []})

    await run(lambda c: c.short_term.list_conversations(), endpoint=ENDPOINT)

    assert seen == [WORKSPACE]


@respx.mock
async def test_sends_no_x_workspace_id_without_a_workspace(monkeypatch):
    monkeypatch.delenv("MEMORY_WORKSPACE_ID", raising=False)
    seen = record_workspace_headers(ENDPOINT, {"conversations": []})

    await run(lambda c: c.short_term.list_conversations(), endpoint=ENDPOINT)

    assert seen == [None]


@respx.mock
async def test_keeps_an_x_workspace_id_entry_of_headers_over_workspace_id():
    seen = record_workspace_headers(ENDPOINT, {"conversations": []})

    await run(
        lambda c: c.short_term.list_conversations(),
        endpoint=ENDPOINT,
        workspace_id=WORKSPACE,
        headers={"x-workspace-id": "explicit"},
    )

    assert seen == ["explicit"]


@respx.mock
@pytest.mark.parametrize(
    "call",
    [
        pytest.param(lambda c: c.auth.list_api_keys(), id="list_api_keys"),
        pytest.param(lambda c: c.auth.create_api_key("ci", "admin"), id="create_api_key"),
        pytest.param(lambda c: c.auth.revoke_api_key("k1"), id="revoke_api_key"),
        pytest.param(lambda c: c.auth.reveal_api_key("k1"), id="reveal_api_key"),
        pytest.param(lambda c: c.auth.rotate_api_key("k1"), id="rotate_api_key"),
        pytest.param(lambda c: c.auth.refresh_access_token("r1"), id="refresh_access_token"),
    ],
)
async def test_sends_no_x_workspace_id_on_the_account_level_auth_routes(call):
    seen = record_workspace_headers(
        f"{ENDPOINT}/auth", {"id": "k1", "label": "ci", "keys": [], "token": "t", "refresh_token": "r"}
    )

    await run(call, endpoint=ENDPOINT, workspace_id=WORKSPACE)

    assert seen == [None]


@respx.mock
@pytest.mark.parametrize(
    "call",
    [
        pytest.param(lambda c: c.workspace.create("travel"), id="workspace.create"),
        pytest.param(lambda c: c.workspace.list(), id="workspace.list"),
        pytest.param(lambda c: c.workspace.list_my_invitations(), id="workspace.list_my_invitations"),
        pytest.param(lambda c: c.workspace.accept_invitation("i1"), id="workspace.accept_invitation"),
        pytest.param(lambda c: c.workspace.decline_invitation("i1"), id="workspace.decline_invitation"),
        pytest.param(lambda c: c.workspace.leave("w2"), id="workspace.leave"),
    ],
)
async def test_sends_no_x_workspace_id_on_the_account_level_workspace_routes(call):
    seen = record_workspace_headers(
        ENDPOINT,
        {"id": "w2", "name": "travel", "workspaces": [], "invitations": [], "invitation": {"id": "i1"}},
    )

    await run(call, endpoint=ENDPOINT, workspace_id=WORKSPACE)

    assert seen == [None]


@respx.mock
@pytest.mark.parametrize(
    "call",
    [
        pytest.param(lambda c: c.workspace.get(), id="workspace.get"),
        pytest.param(lambda c: c.workspace.provision(), id="workspace.provision"),
        pytest.param(lambda c: c.workspace.get_resolution_config(), id="workspace.get_resolution_config"),
    ],
)
async def test_sends_workspace_id_on_the_routes_that_act_on_the_workspace(call):
    seen = record_workspace_headers(ENDPOINT, {"id": WORKSPACE, "name": "default", "status": "active"})

    await run(call, endpoint=ENDPOINT, workspace_id=WORKSPACE)

    assert seen == [WORKSPACE]


@respx.mock
async def test_sends_no_x_workspace_id_on_the_bridge_transport_which_has_no_workspaces():
    seen = record_workspace_headers("http://bridge.test", [])

    await run(lambda c: c.short_term.list_sessions(), endpoint="http://bridge.test", workspace_id=WORKSPACE)

    assert seen == [None]
