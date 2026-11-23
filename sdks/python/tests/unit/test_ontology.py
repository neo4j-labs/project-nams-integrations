from __future__ import annotations

from collections.abc import Awaitable, Callable
from typing import Any

import pytest
import respx

from neo4j_nams import (
    MemoryClient,
    NotSupportedError,
    OntologyDocument,
    ValidationError,
)

pytestmark = pytest.mark.unit

SCHEMA = OntologyDocument()

REST_ONLY_METHODS: dict[str, Callable[[MemoryClient], Awaitable[Any]]] = {
    "list": lambda c: c.ontology.list(),
    "get": lambda c: c.ontology.get("ont_1"),
    "get_version": lambda c: c.ontology.get_version("ont-1", 1),
    "get_active": lambda c: c.ontology.get_active(),
    "clone_template": lambda c: c.ontology.clone_template("legal"),
    "create": lambda c: c.ontology.create(SCHEMA),
    "update": lambda c: c.ontology.update("ont_1", SCHEMA),
    "activate": lambda c: c.ontology.activate("ov_1"),
    "delete": lambda c: c.ontology.delete("ont_1"),
    "import_document": lambda c: c.ontology.import_document(content="{}"),
    "diff": lambda c: c.ontology.diff("ont_1", 1, 2),
    "migrate": lambda c: c.ontology.migrate("ont_1", "ov_1", "ov_2", []),
    "get_migration": lambda c: c.ontology.get_migration("mig_1"),
    "list_pending_types": lambda c: c.ontology.list_pending_types(),
    "list_pending_types of one ontology": lambda c: c.ontology.list_pending_types(
        ontology_id="ont_1"
    ),
    "map_pending_type": lambda c: c.ontology.map_pending_type("ont_1", "pt_1", "Case"),
}


@pytest.mark.parametrize("method", sorted(REST_ONLY_METHODS))
async def test_an_ontology_method_is_not_supported_on_the_bridge_and_sends_nothing(
    method: str,
) -> None:
    client = MemoryClient(endpoint="http://bridge.test", transport_mode="bridge")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(NotSupportedError):
                await REST_ONLY_METHODS[method](client)
            assert not route.called
    finally:
        await client.close()


@pytest.mark.parametrize(
    ("endpoint", "mode", "ontology_id"),
    [
        ("http://nams.test/v1", "rest", ""),
        ("http://nams.test/v1", "rest", "  "),
        ("http://bridge.test", "bridge", ""),
    ],
)
async def test_list_pending_types_refuses_a_blank_ontology_id_and_sends_nothing(
    endpoint: str, mode: str, ontology_id: str
) -> None:
    client = MemoryClient(endpoint=endpoint, transport_mode=mode)
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(
                ValidationError,
                match="^list_pending_types: ontology_id must not be blank$",
            ):
                await client.ontology.list_pending_types(ontology_id=ontology_id)
            assert not route.called
    finally:
        await client.close()


async def test_import_document_needs_content_or_url_and_sends_nothing() -> None:
    client = MemoryClient(endpoint="http://nams.test/v1", transport_mode="rest")
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(ValidationError, match="content or url"):
                await client.ontology.import_document(format="arrows")
            assert not route.called
    finally:
        await client.close()


@pytest.mark.parametrize(
    "body",
    [
        {},
        {"version": {"id": "ov_1", "ontology_id": "ont_1", "revision": 1, "validation_mode": "strict"}},
    ],
)
async def test_get_active_returns_no_document_when_nams_sends_none(body: dict[str, Any]) -> None:
    client = MemoryClient(endpoint="http://nams.test/v1", transport_mode="rest")
    try:
        with respx.mock() as router:
            router.get("http://nams.test/v1/ontologies/active").respond(200, json=body)
            active = await client.ontology.get_active()
        assert active.document is None
        assert active.version_id == body.get("version", {}).get("id")
    finally:
        await client.close()
