"""Conversation, message, trace and step metadata holds strings only, on both
transports: NAMS stores a map of strings and answers 400 to any other value."""

from __future__ import annotations

from typing import Any

import pytest

from neo4j_nams import BulkMessageInput, MemoryClient, ValidationError
from neo4j_nams.transport import Transport

pytestmark = pytest.mark.unit


class _Recording(Transport):
    def __init__(self, response: Any = None):
        self.methods: list[str] = []
        self._response = response

    async def connect(self) -> None:
        pass

    async def close(self) -> None:
        pass

    async def request(self, method: str, params: dict[str, Any] | None = None) -> Any:
        self.methods.append(method)
        return self._response


NOT_A_STRING: Any = {"source": "app", "count": 42}


@pytest.mark.parametrize(
    ("method", "call"),
    [
        ("add_message", lambda c: c.short_term.add_message("c1", "user", "hi", metadata=NOT_A_STRING)),
        (
            "create_conversation",
            lambda c: c.short_term.create_conversation(user_id="u", metadata=NOT_A_STRING),
        ),
        (
            "bulk_add_messages",
            lambda c: c.short_term.bulk_add_messages(
                "c1", [BulkMessageInput(role="user", content="hi", metadata=NOT_A_STRING)]
            ),
        ),
        (
            "bulk_add_messages",
            lambda c: c.short_term.bulk_add_messages(
                "c1", [{"role": "user", "content": "hi", "metadata": NOT_A_STRING}]
            ),
        ),
        (
            "start_trace",
            lambda c: c.reasoning.start_trace("c1", "task", metadata=NOT_A_STRING),
        ),
        (
            "record_step",
            lambda c: c.reasoning.record_step(
                conversation_id="c1",
                reasoning="r",
                action_taken="a",
                metadata=NOT_A_STRING,
            ),
        ),
    ],
)
async def test_a_value_that_is_not_a_string_is_refused_before_any_request(method, call):
    transport = _Recording()
    client = MemoryClient(transport=transport)

    with pytest.raises(ValidationError, match=f'^{method}: metadata "count" must be a string$'):
        await call(client)
    assert transport.methods == []


async def test_a_value_that_is_not_a_string_is_read_back_as_its_json_text():
    typed = {"text": "x", "similarity": 0.87, "active": True, "nested": {"a": 1}}
    as_text = {"text": "x", "similarity": "0.87", "active": "true", "nested": '{"a":1}'}
    messages = MemoryClient(
        transport=_Recording([{"id": "m1", "role": "user", "content": "hi", "metadata": typed}])
    )
    conversations = MemoryClient(transport=_Recording({"id": "c1", "metadata": typed}))

    [message] = await messages.short_term.search_messages("hi")
    conversation = await conversations.short_term.get_conversation_metadata("c1")

    assert message.metadata == as_text
    assert conversation.metadata == as_text
