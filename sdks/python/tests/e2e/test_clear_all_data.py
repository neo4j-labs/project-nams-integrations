"""clear_all_data against the hosted service. It deletes the memory of the whole
workspace, which pytest can do between test files because it runs them one
after the other."""

from __future__ import annotations

import os

import pytest

from neo4j_nams import MemoryClient
from neo4j_nams.errors import TransportError
from tests.e2e._settings import read_e2e_settings

SETUP = read_e2e_settings(os.environ)
SETTINGS = SETUP.settings

pytestmark = [
    pytest.mark.e2e,
    pytest.mark.skipif(SETTINGS is None, reason=SETUP.skip_reason or ""),
]


async def test_clear_all_data_deletes_the_conversations_and_entities_of_the_workspace():
    async with MemoryClient(
        endpoint=SETTINGS.endpoint, api_key=SETTINGS.api_key
    ) as client:
        conversation = await client.short_term.create_conversation(
            user_id="tck-e2e-py-clear-all-data"
        )
        await client.short_term.add_message(
            conversation.id, "user", "Find hotels in Zermatt"
        )
        entity = await client.long_term.add_entity(
            f"Clear-All-Data-{conversation.id}", "concept"
        )

        await client.clear_all_data()

        with pytest.raises(TransportError) as conversation_gone:
            await client.short_term.get_conversation_metadata(conversation.id)
        assert conversation_gone.value.status_code == 404
        with pytest.raises(TransportError) as entity_gone:
            await client.long_term.get_entity(entity.id)
        assert entity_gone.value.status_code == 404
