from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import pytest
import respx

from neo4j_nams import MemoryClient, NotSupportedError, SkillEditOp, SkillScope

pytestmark = pytest.mark.unit

SKILL_METHODS: dict[str, Callable[[MemoryClient], Awaitable[Any]]] = {
    "get_capabilities": lambda c: c.skills.get_capabilities(),
    "generate": lambda c: c.skills.generate(SkillScope("workspace")),
    "get_run": lambda c: c.skills.get_run("run-1"),
    "list": lambda c: c.skills.list(),
    "get": lambda c: c.skills.get("sk-1"),
    "review": lambda c: c.skills.review("sk-1", "approve"),
    "publish": lambda c: c.skills.publish("sk-1"),
    "delete": lambda c: c.skills.delete("sk-1"),
    "list_published": lambda c: c.skills.list_published(),
    "download": lambda c: c.skills.download("sk-1"),
    "verify": lambda c: c.skills.verify("sk-1"),
    "explain_provenance": lambda c: c.skills.explain_provenance("sk-1"),
    "get_drift": lambda c: c.skills.get_drift("sk-1"),
    "get_governance": lambda c: c.skills.get_governance(),
    "preview_edit": lambda c: c.skills.preview_edit("sk-1", [SkillEditOp("remove", "step-1")]),
    "commit_edit": lambda c: c.skills.commit_edit("sk-1", [SkillEditOp("remove", "step-1")]),
    "extract_subprocedure": lambda c: c.skills.extract_subprocedure("sk-1", ["step-1"]),
}


@pytest.mark.parametrize("method", sorted(SKILL_METHODS))
async def test_a_skills_method_is_not_supported_on_the_bridge_and_sends_nothing(
    method: str,
) -> None:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(NotSupportedError):
                await SKILL_METHODS[method](client)
            assert not route.called
    finally:
        await client.close()
