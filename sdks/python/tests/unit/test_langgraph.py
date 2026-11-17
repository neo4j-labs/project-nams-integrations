from __future__ import annotations

from typing import Any

import pytest

from neo4j_nams import MemoryClient
from neo4j_nams.integrations.langgraph import MemoryCheckpointSaver
from neo4j_nams.transport import Transport

pytestmark = pytest.mark.unit


class _Recording(Transport):
    def __init__(self) -> None:
        self.calls: list[tuple[str, dict[str, Any]]] = []

    async def connect(self) -> None:
        pass

    async def close(self) -> None:
        pass

    async def request(self, method: str, params: dict[str, Any] | None = None) -> Any:
        self.calls.append((method, params or {}))
        if method == "create_conversation":
            return {"id": "c1"}
        return {"id": "m1", "role": "system", "content": ""}


async def test_aput_writes_string_metadata_only():
    transport = _Recording()
    saver = MemoryCheckpointSaver(MemoryClient(transport=transport))

    await saver.aput(
        {"configurable": {"thread_id": "t1"}},
        {"id": "cp1"},
        {"source": "loop", "step": 3, "writes": {"node": {"x": 1}}, "parents": {}},
    )

    [params] = [params for method, params in transport.calls if method == "add_message"]
    assert params["metadata"] == {
        "checkpoint": "true",
        "source": "loop",
        "step": "3",
        "writes": '{"node":{"x":1}}',
        "parents": "{}",
    }
