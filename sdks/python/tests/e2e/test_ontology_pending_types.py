"""The pending types of an ontology against NAMS dev.

The test activates an ontology of its own, which would change what the other
e2e tests write, so it runs only where ``RUN_ISOLATED_ONTOLOGY_TESTS`` is 1:
in the ``python-ontology`` job, whose workspace no other test shares.
"""

from __future__ import annotations

import dataclasses
import os
import uuid

import pytest

from neo4j_nams import DomainInfo, EntityTypeDef, MemoryClient, OntologyDocument
from tests.e2e._settings import read_e2e_settings

SETUP = read_e2e_settings(os.environ)
SETTINGS = SETUP.settings

pytestmark = [
    pytest.mark.e2e,
    pytest.mark.skipif(SETTINGS is None, reason=SETUP.skip_reason or ""),
    pytest.mark.skipif(
        os.environ.get("RUN_ISOLATED_ONTOLOGY_TESTS") != "1",
        reason="RUN_ISOLATED_ONTOLOGY_TESTS is not 1",
    ),
]


@pytest.fixture
async def client():
    c = MemoryClient(endpoint=SETTINGS.endpoint, api_key=SETTINGS.api_key)
    yield c
    await c.close()


async def test_a_type_that_extraction_met_is_listed_and_mapped_to_a_declared_one(
    client: MemoryClient,
) -> None:
    before = await client.ontology.get_active()
    assert before.version_id, "no active version to bind back"
    name = f"e2e-pending-{uuid.uuid4().hex[:8]}"
    v1 = await client.ontology.create(
        OntologyDocument(
            domain=DomainInfo(id=name, name=name),
            entity_types=[EntityTypeDef(label="Hotel", pole_type="LOCATION")],
        ),
        validation_mode="permissive",
        message="e2e: pending types",
    )
    try:
        await client.ontology.activate(v1.id)
        # A permissive ontology takes an entity of a type it does not declare,
        # and queues the type.
        entity = await client.long_term.add_entity(f"Alpine Lodge {name}", "Lodge")
        try:
            lodges = [
                p
                for p in await client.ontology.list_pending_types()
                if p.label == "Lodge"
            ]
            assert len(lodges) == 1
            lodge = lodges[0]
            assert (
                lodge.status,
                lodge.count,
                lodge.version_id,
                lodge.first_seen_entity_id,
            ) == (
                "pending",
                1,
                v1.id,
                entity.id,
            )
            assert await client.ontology.list_pending_types(
                ontology_id=v1.ontology_id
            ) == [lodge]

            v2 = await client.ontology.map_pending_type(
                v1.ontology_id, lodge.id, "Hotel"
            )
            assert (v2.ontology_id, v2.revision, v2.validation_mode) == (
                v1.ontology_id,
                2,
                "permissive",
            )
            assert v2.document is not None
            assert v2.document.extraction_aliases == {"Lodge": "Hotel"}
            assert await client.ontology.list_pending_types(
                ontology_id=v1.ontology_id
            ) == [dataclasses.replace(lodge, status="mapped")]
            assert (await client.ontology.get_active()).version_id == v1.id
        finally:
            await client.long_term.delete_entity(entity.id)
    finally:
        await client.ontology.activate(before.version_id)
        await client.ontology.delete(v1.ontology_id)
