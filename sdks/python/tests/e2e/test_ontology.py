"""The ontology methods against NAMS dev.

The other e2e tests share this workspace, and a strict ontology would refuse
their entity writes, so no test here calls ``activate`` or ``migrate``.
"""

from __future__ import annotations

import dataclasses
import os
import uuid

import pytest

from neo4j_nams import (
    DomainInfo,
    EntityTypeDiff,
    MemoryClient,
    TransportError,
)
from tests.e2e._settings import read_e2e_settings

SETUP = read_e2e_settings(os.environ)
SETTINGS = SETUP.settings

pytestmark = [
    pytest.mark.e2e,
    pytest.mark.skipif(SETTINGS is None, reason=SETUP.skip_reason or ""),
]

TEMPLATE = "conservation"
CLONE_NAME = f"{TEMPLATE}-clone"


@pytest.fixture
async def client():
    c = MemoryClient(endpoint=SETTINGS.endpoint, api_key=SETTINGS.api_key)
    yield c
    await c.close()


async def _delete_clones(client: MemoryClient) -> None:
    """A run that was cancelled leaves its clone, and NAMS refuses a second one."""
    for summary in await client.ontology.list():
        if summary.name == CLONE_NAME and not summary.is_system:
            await client.ontology.delete(summary.id)


async def test_an_ontology_is_cloned_revised_diffed_and_deleted(
    client: MemoryClient,
) -> None:
    before = await client.ontology.get_active()
    names = [summary.name for summary in await client.ontology.list()]
    assert TEMPLATE in names
    await _delete_clones(client)

    v1 = await client.ontology.clone_template(TEMPLATE)
    try:
        assert v1.revision == 1
        assert v1.document is not None and v1.document.entity_types

        detail = await client.ontology.get(v1.ontology_id)
        assert detail.record.name == CLONE_NAME
        assert v1.id in [version.id for version in detail.versions]

        v2 = await client.ontology.update(
            v1.ontology_id,
            v1.document,
            validation_mode="strict",
            message="e2e: strict validation",
        )
        assert (v2.revision, v2.message) == (2, "e2e: strict validation")
        assert v2.document == v1.document
        first = await client.ontology.get_version(v1.ontology_id, 1)
        assert (first.id, first.revision, first.document) == (v1.id, 1, v1.document)

        diff = await client.ontology.diff(v1.ontology_id, 1, 2)
        assert (diff.from_revision, diff.to_revision) == (1, 2)
        assert diff.entity_types == EntityTypeDiff()

        assert await client.ontology.get_active() == before
    finally:
        await client.ontology.delete(v1.ontology_id)

    with pytest.raises(TransportError) as missing:
        await client.ontology.get(v1.ontology_id)
    assert missing.value.status_code == 404


async def test_import_document_converts_an_arrows_document_without_storing_it(
    client: MemoryClient,
) -> None:
    count = len(await client.ontology.list())
    draft = await client.ontology.import_document(
        content=(
            '{"nodes":[{"id":"n0","labels":["Hotel"],"properties":{"stars":"integer"}},'
            '{"id":"n1","labels":["City"],"properties":{}}],'
            '"relationships":[{"id":"r0","type":"LOCATED_IN","fromId":"n0","toId":"n1",'
            '"properties":{}}]}'
        ),
        format="arrows",
    )
    assert draft.detected_format == "arrows"
    assert draft.document is not None
    assert {"Hotel", "City"} <= {e.label for e in draft.document.entity_types}
    assert len(await client.ontology.list()) == count


async def test_create_stores_a_document_as_a_new_ontology(client: MemoryClient) -> None:
    name = f"e2e-created-{uuid.uuid4().hex[:8]}"
    active = await client.ontology.get_active()
    assert active.document is not None
    schema = dataclasses.replace(active.document, domain=DomainInfo(id=name, name=name))
    version = await client.ontology.create(schema, message="e2e")
    try:
        assert (version.revision, version.message) == (1, "e2e")
        assert version.document is not None and version.document.domain == DomainInfo(
            id=name, name=name
        )
        assert name in [summary.name for summary in await client.ontology.list()]
    finally:
        await client.ontology.delete(version.ontology_id)
