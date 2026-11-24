"""JSON has no NaN or Infinity, and a bool is an int in Python but true or
false in JSON. The range that NAMS takes is checked against the pinned spec in
the contract tests."""

from __future__ import annotations

from typing import Any

import pytest

from neo4j_nams import MemoryClient, NewRelationship, ValidationError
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


NOT_A_FINITE_NUMBER = [float("nan"), float("inf"), float("-inf"), True]


@pytest.mark.parametrize("confidence", NOT_A_FINITE_NUMBER, ids=repr)
async def test_add_relationship_refuses_a_confidence_that_is_not_a_finite_number(
    confidence,
):
    transport = _Recording()
    client = MemoryClient(transport=transport)

    with pytest.raises(
        ValidationError,
        match="^add_relationship: confidence must be above 0 and at most 1$",
    ):
        await client.long_term.add_relationship(
            "e-1", "e-2", "WORKS_AT", confidence=confidence
        )
    assert transport.sent == []


@pytest.mark.parametrize("confidence", NOT_A_FINITE_NUMBER, ids=repr)
async def test_bulk_add_relationships_refuses_an_item_whose_confidence_is_not_a_finite_number(
    confidence,
):
    transport = _Recording()
    client = MemoryClient(transport=transport)

    with pytest.raises(
        ValidationError,
        match="^bulk_add_relationships: confidence must be above 0 and at most 1$",
    ):
        await client.long_term.bulk_add_relationships(
            [NewRelationship("e-1", "e-2", "WORKS_AT", confidence=confidence)]
        )
    assert transport.sent == []
