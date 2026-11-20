"""Trace metrics hold finite numbers only, and the TCK bridge protocol has no
step search, no trace-message link, and none of the trace, step and tool-call
fields that only NAMS takes: the bridge refuses each before any request rather
than drop it."""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import pytest
import respx

from neo4j_nams import MemoryClient, NotSupportedError, ValidationError
from neo4j_nams.transport import Transport

pytestmark = pytest.mark.unit


class _Recording(Transport):
    def __init__(self) -> None:
        self.methods: list[str] = []

    async def connect(self) -> None:
        pass

    async def close(self) -> None:
        pass

    async def request(self, method: str, params: dict[str, Any] | None = None) -> Any:
        self.methods.append(method)
        return {"id": "t1", "task": "task"}


@pytest.mark.parametrize(
    "value", ["fast", True, None, float("nan"), float("inf")], ids=repr
)
async def test_a_metric_that_is_not_a_finite_number_is_refused_before_any_request(
    value,
):
    transport = _Recording()
    client = MemoryClient(transport=transport)

    with pytest.raises(
        ValidationError,
        match='^complete_trace: metric "tokens" must be a finite number$',
    ):
        await client.reasoning.complete_trace(
            "t1", metrics={"latency_ms": 820.5, "tokens": value}
        )
    assert transport.methods == []


async def test_finite_metrics_are_sent():
    transport = _Recording()
    client = MemoryClient(transport=transport)

    await client.reasoning.complete_trace(
        "t1", metrics={"latency_ms": 820.5, "tokens": 1200}
    )

    assert transport.methods == ["complete_trace"]


async def _on_the_bridge(
    call: Callable[[MemoryClient], Awaitable[Any]],
) -> tuple[Exception, bool]:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(NotSupportedError) as raised:
                await call(client)
            return raised.value, route.called
    finally:
        await client.close()


@pytest.mark.parametrize(
    ("method", "call"),
    [
        ("search_steps", lambda c: c.reasoning.search_steps("hotels")),
        (
            "link_trace_to_message",
            lambda c: c.reasoning.link_trace_to_message("t1", "m1"),
        ),
    ],
)
async def test_a_rest_only_reasoning_method_is_not_supported_on_the_bridge_and_sends_nothing(
    method, call
):
    error, sent = await _on_the_bridge(call)

    assert (
        str(error)
        == f"Method '{method}' is not supported by BridgeTransport: it is REST-only"
    )
    assert not sent


@pytest.mark.parametrize(
    ("method", "param", "call"),
    [
        (
            "start_trace",
            "metadata",
            lambda c: c.reasoning.start_trace(
                "c1", "task", metadata={"channel": "web"}
            ),
        ),
        (
            "start_trace",
            "triggered_by_message_id",
            lambda c: c.reasoning.start_trace(
                "c1", "task", triggered_by_message_id="m1"
            ),
        ),
        (
            "record_step",
            "trace_id",
            lambda c: c.reasoning.record_step(
                conversation_id="c1", reasoning="r", action_taken="a", trace_id="t1"
            ),
        ),
        (
            "record_step",
            "metadata",
            lambda c: c.reasoning.record_step(
                conversation_id="c1",
                reasoning="r",
                action_taken="a",
                metadata={"model": "m"},
            ),
        ),
        (
            "record_tool_call",
            "message_id",
            lambda c: c.reasoning.record_tool_call("s1", "search", {}, message_id="m1"),
        ),
        (
            "record_tool_call",
            "touched_entity_ids",
            lambda c: c.reasoning.record_tool_call(
                "s1", "search", {}, touched_entity_ids=["e1"]
            ),
        ),
        (
            "complete_trace",
            "error_kind",
            lambda c: c.reasoning.complete_trace("t1", error_kind="timeout"),
        ),
        (
            "complete_trace",
            "metrics",
            lambda c: c.reasoning.complete_trace("t1", metrics={"tokens": 1200}),
        ),
        (
            "complete_trace",
            "related_entity_ids",
            lambda c: c.reasoning.complete_trace("t1", related_entity_ids=["e1"]),
        ),
        (
            "get_similar_traces",
            "min_score",
            lambda c: c.reasoning.get_similar_traces("task", min_score=0.5),
        ),
        (
            "get_similar_traces",
            "session_id",
            lambda c: c.reasoning.get_similar_traces("task", session_id="c1"),
        ),
    ],
)
async def test_a_field_the_bridge_protocol_lacks_is_not_supported_on_the_bridge_and_sends_nothing(
    method, param, call
):
    error, sent = await _on_the_bridge(call)

    assert (
        str(error)
        == f"Method '{method}' takes no '{param}' on BridgeTransport: it is REST-only"
    )
    assert not sent
