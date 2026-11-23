"""NAMS answers 400 to a relationship confidence above 1, and stores 1 for one
of 0 or below; JSON has no NaN or Infinity."""

from __future__ import annotations

from typing import Any

import pytest

from neo4j_nams import MemoryClient, ValidationError
from neo4j_nams.transport import Transport

pytestmark = pytest.mark.unit


class _Recording(Transport):
    def __init__(self) -> None:
        self.sent: list[dict[str, Any]] = []

    async def connect(self) -> None:
        pass

    async def close(self) -> None:
        pass

    async def request(self, method: str, params: dict[str, Any] | None = None) -> Any:
        self.sent.append(params or {})
        return {
            "id": "r1",
            "source_id": "e-1",
            "target_id": "e-2",
            "relationship_type": "WORKS_AT",
        }


@pytest.mark.parametrize(
    "confidence", [1.5, float("nan"), float("inf"), float("-inf")], ids=repr
)
async def test_a_confidence_above_1_or_not_finite_is_refused_before_any_request(
    confidence,
):
    transport = _Recording()
    client = MemoryClient(transport=transport)

    with pytest.raises(
        ValidationError,
        match="^add_relationship: confidence must be a finite number of at most 1$",
    ):
        await client.long_term.add_relationship(
            "e-1", "e-2", "WORKS_AT", confidence=confidence
        )
    assert transport.sent == []


async def test_1_and_0_or_below_which_nams_stores_as_1_are_sent():
    transport = _Recording()
    client = MemoryClient(transport=transport)

    for confidence in (1, 0, -0.5):
        await client.long_term.add_relationship(
            "e-1", "e-2", "WORKS_AT", confidence=confidence
        )

    assert [p["confidence"] for p in transport.sent] == [1, 0, -0.5]
