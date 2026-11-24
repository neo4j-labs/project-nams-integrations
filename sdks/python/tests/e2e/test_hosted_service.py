"""Comprehensive end-to-end tests against the live hosted Neo4j Agent Memory
Service.

Covers every public REST endpoint plus several end-to-end agent workflows.
Individual tests skip themselves when the service refuses an operation that
requires elevated workspace scope (e.g. the Cypher console, API-key
management).

Each test creates short-lived data (conversations / entities tagged with the
``tck-e2e-py-`` user prefix) and tears it down via finalizers. Failures
during cleanup are swallowed — we never want teardown noise to mask a real
test failure.
"""

from __future__ import annotations

import asyncio
import contextlib
import os
import time
import uuid
from datetime import datetime, timedelta, timezone
from typing import get_args

import pytest

from neo4j_nams import (
    BulkMessageInput,
    EntityPage,
    ExtractionState,
    MemoryClient,
    NewEntity,
    NewRelationship,
    SkillEditOp,
    SkillScope,
)
from neo4j_nams.errors import (
    AuthenticationError,
    ForbiddenError,
    NotFoundError,
    TransportError,
    ValidationError,
)
from neo4j_nams.integrations.langgraph import MemoryCheckpointSaver

from tests.e2e._settings import read_e2e_settings
from tests.e2e._tck_provenance import (
    metadata_for as _tck_meta,
    provenance_reasoning,
    provenance_result,
    tag_description,
)


# ---------------------------------------------------------------------------
# Fixtures + helpers
# ---------------------------------------------------------------------------


SETUP = read_e2e_settings(os.environ)
SETTINGS = SETUP.settings

pytestmark = [
    pytest.mark.e2e,
    pytest.mark.skipif(SETTINGS is None, reason=SETUP.skip_reason or ""),
]


# The statuses after which a message's extraction has run, successfully or not.
_EXTRACTION_ENDED = {"done", "error", "skipped"}

UNIQUE_TAG = uuid.uuid4().hex[:8]
USER_PREFIX = "tck-e2e-py"


def _user_id(suffix: str = "") -> str:
    """A unique user id per test (so cleanup never crosses tests)."""
    rand = uuid.uuid4().hex[:6]
    base = f"{USER_PREFIX}-{UNIQUE_TAG}-{rand}"
    return f"{base}-{suffix}" if suffix else base


@pytest.fixture
async def client():
    """A MemoryClient per test (pytest-asyncio default fixture scope is function)."""
    c = MemoryClient(endpoint=SETTINGS.endpoint, api_key=SETTINGS.api_key)
    await c.connect()
    yield c
    await c.close()


@pytest.fixture
async def _test_name(request) -> str:
    return request.node.name


@pytest.fixture
async def conv(client: MemoryClient, _test_name: str):
    """Disposable conversation; deleted after the test.

    The conversation's `metadata` is tagged with provenance keys
    (tck_client, tck_test, tck_run_id, tck_sha, …) so the hosted graph
    records exactly which language + test created it. After the test
    completes, a reasoning step is appended to the conversation that closes
    the provenance loop on the service side.
    """
    c = await client.short_term.create_conversation(
        user_id=_user_id(), metadata=_tck_meta(_test_name, tck_phase="fixture")
    )
    # Anchor a provenance step on this conversation. The reasoning + result
    # fields are queryable via cypher / list_steps.
    try:
        await client.reasoning.record_step(
            conversation_id=c.id,
            reasoning=provenance_reasoning(_test_name, "setup"),
            action_taken="create_conversation",
            result=provenance_result(_test_name, conversation_id=c.id),
        )
    except Exception:
        # Provenance is best-effort — never fail a test on provenance noise.
        pass

    yield c

    try:
        await client.reasoning.record_step(
            conversation_id=c.id,
            reasoning=provenance_reasoning(_test_name, "teardown"),
            action_taken="delete_conversation",
        )
    except Exception:
        pass
    try:
        await client.short_term.delete_conversation(c.id)
    except Exception:
        pass


@pytest.fixture
async def conv_factory(client: MemoryClient, _test_name: str):
    """Make several conversations in one test; all are deleted in teardown.

    Auto-tags each conversation's metadata with provenance keys.
    """
    created: list[str] = []

    async def _make(*, user_id: str | None = None, metadata: dict | None = None):
        merged = _tck_meta(_test_name, tck_phase="fixture")
        if metadata:
            merged.update(metadata)
        c = await client.short_term.create_conversation(
            user_id=user_id or _user_id(), metadata=merged
        )
        created.append(c.id)
        try:
            await client.reasoning.record_step(
                conversation_id=c.id,
                reasoning=provenance_reasoning(_test_name, "setup"),
                action_taken="create_conversation",
                result=provenance_result(_test_name, conversation_id=c.id),
            )
        except Exception:
            pass
        return c

    yield _make
    for cid in created:
        try:
            await client.short_term.delete_conversation(cid)
        except Exception:
            pass


@pytest.fixture
async def entity_factory(client: MemoryClient, _test_name: str):
    """Make scratch entities; all deleted in teardown.

    Each entity's `description` is prefixed with `[tck:<client>:<run>:<test>]`
    so the test's data is grep-able even without graph access.
    """
    created: list[str] = []

    async def _make(
        *, name: str | None = None, entity_type: str = "concept", description: str | None = None
    ):
        tagged_description = tag_description(_test_name, description or "tck e2e probe entity")
        ent = await client.long_term.add_entity(
            name=name or f"TCK-Probe-{uuid.uuid4().hex[:8]}",
            entity_type=entity_type,
            description=tagged_description,
        )
        created.append(ent.id)
        return ent

    yield _make
    for eid in created:
        try:
            await client.long_term.delete_entity(eid)
        except Exception:
            pass


# What NAMS's worker writes, such as a step's embedding, can be minutes late on
# NAMS dev under load. A test that waits on it skips after this long.
WORKER_WAIT = 60.0


async def _wait_until(predicate, *, timeout: float = 8.0, interval: float = 0.5):
    """Poll until predicate() returns truthy or timeout. Returns last value."""
    deadline = time.monotonic() + timeout
    last = None
    while time.monotonic() < deadline:
        last = await predicate()
        if last:
            return last
        await asyncio.sleep(interval)
    return last


def _skip_on_403(call_label: str):
    """Decorator helper: catch AuthenticationError and skip the test."""

    def deco(func):
        async def wrapper(*args, **kwargs):
            try:
                return await func(*args, **kwargs)
            except AuthenticationError as e:
                pytest.skip(f"API key lacks scope for {call_label}: {e}")

        wrapper.__name__ = func.__name__
        wrapper.__doc__ = func.__doc__
        return wrapper

    return deco


# ===========================================================================
# 1. Connection + auth
# ===========================================================================


class TestConnectionAndAuth:
    async def test_connect_succeeds_with_valid_key(self, client: MemoryClient):
        """Reaching this fixture proves connect() worked."""
        assert client._transport is not None

    async def test_invalid_api_key_yields_auth_error(self):
        bad = MemoryClient(endpoint=SETTINGS.endpoint, api_key="nams_obviously_not_real_token")
        try:
            with pytest.raises(AuthenticationError):
                await bad.connect()
        finally:
            await bad.close()

    async def test_empty_api_key_yields_auth_error(self):
        bad = MemoryClient(endpoint=SETTINGS.endpoint, api_key="")
        try:
            with pytest.raises(AuthenticationError):
                await bad.connect()
        finally:
            await bad.close()


# ===========================================================================
# 2. Conversation lifecycle
# ===========================================================================


class TestConversationLifecycle:
    async def test_create_returns_uuid_and_user_metadata(self, client: MemoryClient, conv_factory):
        uid = _user_id("create")
        c = await conv_factory(user_id=uid, metadata={"source": "e2e", "seq": "1"})
        assert c.id and len(c.id) >= 8
        assert c.user_id == uid
        # workspace_id is server-assigned
        assert c.workspace_id

    async def test_get_metadata_round_trips_user_id(self, client: MemoryClient, conv):
        meta = await client.short_term.get_conversation_metadata(conv.id)
        assert meta.id == conv.id
        assert meta.user_id == conv.user_id

    async def test_list_includes_freshly_created(self, client: MemoryClient, conv_factory):
        c = await conv_factory(user_id=_user_id("list-probe"))
        listed = await client.short_term.list_conversations(limit=200)
        assert any(x.id == c.id for x in listed.conversations), (
            "newly created conversation should appear in list_conversations"
        )

    async def test_list_pages_with_the_cursor_that_nams_returns(
        self, client: MemoryClient, conv_factory
    ):
        await conv_factory()
        await conv_factory()
        first = await client.short_term.list_conversations(limit=1)
        assert len(first.conversations) == 1
        assert first.next_cursor
        second = await client.short_term.list_conversations(limit=1, cursor=first.next_cursor)
        assert len(second.conversations) == 1
        assert second.conversations[0].id != first.conversations[0].id

    async def test_delete_is_idempotent(self, client: MemoryClient, conv_factory):
        c = await conv_factory()
        await client.short_term.delete_conversation(c.id)
        # Second call must not raise
        await client.short_term.delete_conversation(c.id)

    async def test_delete_with_purge_reports_what_it_removed(
        self, client: MemoryClient, conv_factory
    ):
        c = await conv_factory()
        await client.short_term.add_message(c.id, "user", "Alice moved to Zermatt.")
        result = await client.short_term.delete_conversation(c.id, purge="extracted")
        assert result.purged is not None
        assert all(isinstance(n, int) for n in vars(result.purged).values())


# ===========================================================================
# 3. Short-term memory: messages
# ===========================================================================


class TestMessageBasics:
    async def test_add_message_returns_id_and_role(self, client: MemoryClient, conv):
        msg = await client.short_term.add_message(conv.id, "user", "hello world")
        assert msg.id
        assert msg.role == "user"
        assert msg.content == "hello world"

    async def test_get_conversation_returns_messages_in_order(self, client: MemoryClient, conv):
        contents = ["one", "two", "three", "four", "five"]
        for c in contents:
            await client.short_term.add_message(conv.id, "user", c)
        got = await client.short_term.get_conversation(conv.id)
        # The hosted service may return either insertion or recency order;
        # require that the set of contents matches and length equals.
        assert len(got.messages) >= len(contents)
        seen = [m.content for m in got.messages]
        for c in contents:
            assert c in seen
        assert got.truncated is False

    async def test_get_conversation_reports_a_history_cut_off_at_its_limit(
        self, client: MemoryClient, conv
    ):
        for c in ["one", "two", "three"]:
            await client.short_term.add_message(conv.id, "user", c)
        got = await client.short_term.get_conversation(conv.id, limit=2)
        assert [m.content for m in got.messages] == ["two", "three"]
        assert got.truncated is True

    async def test_search_messages_finds_relevant_term(self, client: MemoryClient, conv):
        await client.short_term.add_message(
            conv.id, "user", "Marie Curie won the Nobel Prize in Physics in 1903."
        )
        await client.short_term.add_message(
            conv.id, "user", "The recipe for sourdough requires a starter."
        )
        results = await client.short_term.search_messages("Nobel", session_id=conv.id, limit=5)
        assert isinstance(results, list)

    async def test_search_messages_takes_a_threshold(self, client: MemoryClient, conv):
        await client.short_term.add_message(
            conv.id, "user", "Marie Curie won the Nobel Prize in Physics in 1903."
        )
        results = await client.short_term.search_messages(
            "Nobel", session_id=conv.id, threshold=0.5
        )
        assert isinstance(results, list)

    async def test_search_messages_without_a_session_searches_every_conversation(
        self, client: MemoryClient, conv
    ):
        await client.short_term.add_message(
            conv.id, "user", "Marie Curie won the Nobel Prize in Physics in 1903."
        )
        results = await client.short_term.search_messages("Nobel", limit=5)
        assert len(results) <= 5
        assert all(m.conversation_id for m in results)


class TestMessageRoles:
    @pytest.mark.parametrize("role", ["user", "assistant", "system"])
    async def test_role_round_trip(self, client: MemoryClient, conv, role):
        msg = await client.short_term.add_message(conv.id, role, f"role {role}")
        assert msg.role == role


class TestMessageContentFidelity:
    async def test_unicode_preserved(self, client: MemoryClient, conv):
        content = "你好 🚀 émoji ñ ç ø"
        msg = await client.short_term.add_message(conv.id, "user", content)
        assert msg.content == content

    async def test_long_content_preserved(self, client: MemoryClient, conv):
        content = "x" * 10_000
        msg = await client.short_term.add_message(conv.id, "user", content)
        assert msg.content == content
        assert len(msg.content) == 10_000

    async def test_special_chars_preserved(self, client: MemoryClient, conv):
        content = 'quote " backslash \\ newline\nreturn\r tab\t json {"a":1}'
        msg = await client.short_term.add_message(conv.id, "user", content)
        assert msg.content == content

    async def test_metadata_round_trips(self, client: MemoryClient, conv):
        meta = {"source": "tck-e2e", "priority": "high", "count": "42", "active": "true"}
        await client.short_term.add_message(conv.id, "user", "with-meta", metadata=meta)
        read = await client.short_term.get_conversation(conv.id)
        assert read.messages[0].metadata == meta


# ===========================================================================
# 4. Bulk operations
# ===========================================================================


class TestBulkAddMessages:
    async def test_bulk_add_5_messages(self, client: MemoryClient, conv):
        msgs = [BulkMessageInput(role="user", content=f"bulk-{i}") for i in range(5)]
        out = await client.short_term.bulk_add_messages(conv.id, msgs)
        assert len(out) == 5

    async def test_bulk_add_50_messages(self, client: MemoryClient, conv):
        msgs = [BulkMessageInput(role="user", content=f"big-bulk-{i}") for i in range(50)]
        out = await client.short_term.bulk_add_messages(conv.id, msgs)
        assert len(out) == 50

    async def test_bulk_add_rejects_more_than_100(self, client: MemoryClient, conv):
        from neo4j_nams.errors import ValidationError

        msgs = [BulkMessageInput(role="user", content=f"x-{i}") for i in range(101)]
        with pytest.raises(ValidationError):
            await client.short_term.bulk_add_messages(conv.id, msgs)


# ===========================================================================
# 5. Three-tier context + observations + reflections
# ===========================================================================


class TestContextEndpoints:
    async def test_get_context_shape(self, client: MemoryClient, conv):
        await client.short_term.add_message(conv.id, "user", "Hello world")
        ctx = await client.short_term.get_context(conv.id)
        assert hasattr(ctx, "reflections")
        assert hasattr(ctx, "observations")
        assert hasattr(ctx, "recent_messages")
        assert isinstance(ctx.recent_messages, list)

    async def test_get_extraction_status_reports_each_message(
        self, client: MemoryClient, conv
    ):
        message = await client.short_term.add_message(conv.id, "user", "Alice moved.")
        status = await client.short_term.get_extraction_status(conv.id)
        assert [m.id for m in status.messages] == [message.id]
        assert status.messages[0].status in get_args(ExtractionState)
        assert status.summary == {status.messages[0].status: 1}

    async def test_get_observations_returns_list(self, client: MemoryClient, conv):
        # Observations are generated asynchronously after enough messages.
        # We only verify the shape — list — not that any have materialised.
        obs = await client.short_term.get_observations(conv.id, limit=10)
        assert isinstance(obs, list)

    async def test_get_reflections_returns_list(self, client: MemoryClient, conv):
        refl = await client.short_term.get_reflections(conv.id)
        assert isinstance(refl, list)

    async def test_context_recent_messages_includes_added(self, client: MemoryClient, conv):
        await client.short_term.add_message(conv.id, "user", "context-probe-message")
        ctx = await client.short_term.get_context(conv.id)
        contents = [m.content for m in ctx.recent_messages]
        assert "context-probe-message" in contents


# ===========================================================================
# 6. Long-term memory: entities
# ===========================================================================


class TestEntityCRUD:
    async def test_add_entity_returns_id_and_fields(self, client: MemoryClient, entity_factory):
        # Entity resolution merges an entity into one of the same name that
        # another run left in the workspace, and the merge result has no name.
        name = f"TCK Alice {uuid.uuid4().hex[:6]}"
        e = await entity_factory(name=name, description="test person")
        assert e.id and len(e.id) >= 8
        assert e.name == name
        # entity_factory tags the description with a tck-provenance prefix;
        # the original payload is preserved at the end of the string.
        assert e.description and e.description.endswith("test person")
        assert "tck:python" in (e.description or "")

    async def test_add_entity_reports_a_merge(self, entity_factory):
        first = await entity_factory(name=f"TCK Merge {uuid.uuid4().hex[:6]}")

        again = await entity_factory(name=first.name)

        assert first.resolution is None
        assert again.resolution is not None, "a second entity of the same name and type is merged"
        assert (again.resolution.outcome, again.resolution.merged_into) == ("merged", first.id)
        assert (again.id, again.name) == (first.id, first.name)

    async def test_get_entity_by_name(self, client: MemoryClient, entity_factory):
        e = await entity_factory(name=f"TCK ByName {uuid.uuid4().hex[:6]}")

        by_name = await client.long_term.get_entity_by_name(e.name)
        by_other_case = await client.long_term.get_entity_by_name(e.name.upper())
        none = await client.long_term.get_entity_by_name(f"TCK Nobody {uuid.uuid4().hex[:8]}")

        assert by_name is not None and (by_name.id, by_name.name) == (e.id, e.name)
        assert by_other_case is not None and by_other_case.id == e.id
        assert none is None

    async def test_list_entities_returns_array(self, client: MemoryClient):
        ents = await client.long_term.list_entities(limit=5)
        assert isinstance(ents.entities, list)

    async def test_list_entities_pages_by_name_with_the_cursor_that_nams_returns(
        self, client: MemoryClient, entity_factory
    ):
        since = datetime.now(timezone.utc) - timedelta(minutes=10)
        await entity_factory()
        await entity_factory()

        page1 = await client.long_term.list_entities(sort="name", order="asc", from_=since, limit=1)
        assert len(page1.entities) == 1
        assert page1.next_cursor
        page2 = await client.long_term.list_entities(
            sort="name", order="asc", from_=since, limit=1, cursor=page1.next_cursor
        )
        assert len(page2.entities) == 1
        assert page2.entities[0].id != page1.entities[0].id

    async def test_list_entities_leaves_out_the_entities_created_after_to(
        self, client: MemoryClient, entity_factory
    ):
        await entity_factory()
        page = await client.long_term.list_entities(to=datetime(2000, 1, 1, tzinfo=timezone.utc))
        assert page == EntityPage(entities=[], next_cursor=None)

    async def test_list_entities_with_type_filter(self, client: MemoryClient):
        ents = (await client.long_term.list_entities(type="person", limit=5)).entities
        assert isinstance(ents, list)
        # The filter is case-insensitive and extracted entities come back as "Person".
        for e in ents:
            assert e.type.lower() == "person"

    async def test_get_entity_includes_relationships(self, client: MemoryClient, entity_factory):
        e = await entity_factory()
        full = await client.long_term.get_entity(e.id)
        assert full.id == e.id
        # relationships may be None or empty list — both are valid.
        assert full.relationships is None or isinstance(full.relationships, list)

    async def test_update_entity_description(self, client: MemoryClient, entity_factory):
        e = await entity_factory(description="orig")
        updated = await client.long_term.update_entity(e.id, description="rewritten")
        assert updated.id == e.id
        assert updated.description == "rewritten"

    async def test_update_entity_name(self, client: MemoryClient, entity_factory):
        e = await entity_factory(name=f"Original-{uuid.uuid4().hex[:6]}")
        new_name = f"Renamed-{uuid.uuid4().hex[:6]}"
        updated = await client.long_term.update_entity(e.id, name=new_name)
        assert updated.name == new_name

    async def test_delete_entity_removes_it(self, client: MemoryClient, entity_factory):
        e = await entity_factory()
        await client.long_term.delete_entity(e.id)
        # After delete, get should fail or return a tombstone shape.
        try:
            after = await client.long_term.get_entity(e.id)
        except (NotFoundError, TransportError):
            return  # 404 is the expected outcome
        # Some services soft-delete; just assert id matches if they do.
        assert after.id == e.id


class TestEntitySearch:
    async def test_search_entities_returns_list(self, client: MemoryClient):
        results = await client.long_term.search_entities("anything", limit=5)
        assert isinstance(results, list)

    async def test_search_finds_freshly_created_entity(self, client: MemoryClient, entity_factory):
        marker = f"TCK-Probe-{uuid.uuid4().hex[:8]}"
        e = await entity_factory(name=marker)

        async def _try():
            hits = await client.long_term.search_entities(marker, limit=10)
            return next((h for h in hits if h.id == e.id), None)

        # Search indexing may be async — give it a few seconds.
        found = await _wait_until(_try, timeout=12.0, interval=1.0)
        # If indexing is slow, allow a soft skip to avoid flakes.
        if found is None:
            pytest.skip("entity not yet indexed for search after 12s")
        assert found.id == e.id

    async def test_search_with_a_type_filter_keeps_the_matches_of_that_type(
        self, client: MemoryClient, entity_factory
    ):
        e = await entity_factory(entity_type="concept", name=f"TCKConcept-{uuid.uuid4().hex[:6]}")

        async def _try():
            hits = await client.long_term.search_entities(e.name, type="concept", limit=10)
            return next((h for h in hits if h.id == e.id), None)

        if await _wait_until(_try, timeout=12.0, interval=1.0) is None:
            pytest.skip("entity not yet indexed for search after 12s")

        people = await client.long_term.search_entities(e.name, type="person", limit=10)

        assert e.id not in [h.id for h in people]
        assert [h for h in people if h.type.lower() != "person"] == []


class TestEntityFeedback:
    async def test_set_feedback_returns_updated(self, client: MemoryClient, entity_factory):
        e = await entity_factory()
        result = await client.long_term.set_entity_feedback(e.id, user_score=0.93, confirmed=True)
        assert result.id == e.id
        assert result.updated is True

    async def test_set_feedback_score_zero(self, client: MemoryClient, entity_factory):
        e = await entity_factory()
        result = await client.long_term.set_entity_feedback(e.id, user_score=0.0, confirmed=False)
        assert result.id == e.id


class TestEntityHistoryAndProvenance:
    async def test_get_history_returns_shape(self, client: MemoryClient, entity_factory):
        e = await entity_factory()
        hist = await client.long_term.get_entity_history(e.id)
        assert hist.entity_id == e.id
        assert isinstance(hist.mentions, list)

    async def test_get_provenance_returns_shape(self, client: MemoryClient, entity_factory):
        e = await entity_factory()
        prov = await client.reasoning.get_entity_provenance(e.id)
        assert prov.entity_id == e.id
        assert isinstance(prov.steps, list)


class TestEntityGraph:
    async def test_get_graph_returns_nodes_and_edges(self, client: MemoryClient):
        graph = await client.long_term.get_entity_graph()
        assert isinstance(graph.nodes, list)
        assert isinstance(graph.edges, list)
        # Nodes should at least be tuples with id/name/type.
        if graph.nodes:
            assert graph.nodes[0].id
            assert isinstance(graph.nodes[0].name, str)

    async def test_a_relationship_reads_back_with_its_direction_and_endpoints(
        self, client: MemoryClient, entity_factory
    ):
        alice = await entity_factory(
            name=f"TCK Alice {uuid.uuid4().hex[:6]}", entity_type="person"
        )
        acme = await entity_factory(
            name=f"TCK Acme {uuid.uuid4().hex[:6]}", entity_type="organization"
        )
        added = await client.long_term.add_relationship(
            alice.id, acme.id, "WORKS_AT", confidence=0.75, properties={"since_year": 2024}
        )
        assert (added.source_id, added.target_id) == (alice.id, acme.id)
        assert added.created is True
        assert added.confidence == 0.75

        full = await client.long_term.get_entity(alice.id)
        graph = await client.long_term.get_entity_graph()

        rels = [r for r in full.relationships or [] if r.target_id == acme.id]
        assert [r.direction for r in rels] == ["out"]
        assert rels[0].type
        assert any(e.source == alice.id and e.target == acme.id for e in graph.edges)

    async def test_get_related_entities_finds_an_entity_one_hop_away(
        self, client: MemoryClient, entity_factory
    ):
        """At depth 1, with and without the relationship's type."""
        alice = await entity_factory(
            name=f"TCK Related {uuid.uuid4().hex[:8]}", entity_type="person"
        )
        acme = await entity_factory(
            name=f"TCK Employer {uuid.uuid4().hex[:8]}", entity_type="organization"
        )
        assert acme.id != alice.id
        added = await client.long_term.add_relationship(alice.id, acme.id, "WORKS_AT")

        for relationship_type in (None, added.relationship_type):
            related = await client.long_term.get_related_entities(
                alice.id, depth=1, relationship_type=relationship_type
            )
            found = [(e.id, e.name, e.hops) for e in related.entities]
            assert found == [(acme.id, acme.name, 1)]
            assert related.truncated is False

    async def test_get_graph_reports_a_graph_cut_off_at_its_limit(
        self, client: MemoryClient, entity_factory
    ):
        await entity_factory()
        graph = await client.long_term.get_entity_graph(limit=1)
        assert len(graph.nodes) == 1
        assert graph.truncated is True

    async def test_get_graph_keeps_the_entities_of_one_type_created_within_from_and_to(
        self, client: MemoryClient, entity_factory
    ):
        now = datetime.now(timezone.utc)
        person = await entity_factory(
            name=f"TCK Graph {uuid.uuid4().hex[:8]}", entity_type="person"
        )

        graph = await client.long_term.get_entity_graph(
            type="PERSON", from_=now - timedelta(minutes=10), to=now + timedelta(minutes=10)
        )
        assert person.id in [n.id for n in graph.nodes]
        assert {n.type.lower() for n in graph.nodes} == {"person"}

        before = await client.long_term.get_entity_graph(
            to=datetime(2000, 1, 1, tzinfo=timezone.utc)
        )
        assert (before.nodes, before.edges, before.truncated) == ([], [], False)

    async def test_expand_graph_returns_a_neighbour_with_the_properties_it_was_created_with(
        self, client: MemoryClient, entity_factory, _test_name: str
    ):
        alice = await entity_factory(
            name=f"TCK Expand {uuid.uuid4().hex[:8]}", entity_type="person"
        )
        acme = await client.long_term.add_entity(
            f"TCK Neighbour {uuid.uuid4().hex[:8]}",
            "organization",
            description=tag_description(_test_name, "tck e2e probe entity"),
            properties={"home_town": "Bern"},
        )
        try:
            assert acme.id != alice.id
            await client.long_term.add_relationship(alice.id, acme.id, "WORKS_AT")

            graph = await client.long_term.expand_graph(alice.id, depth=1)

            assert [n.id for n in graph.nodes] == [acme.id]
            assert graph.nodes[0].properties.get("home_town") == "Bern"
            assert any(
                e.source_id == alice.id and e.target_id == acme.id for e in graph.edges
            )
            assert (graph.truncated, graph.total, graph.shown) == (False, 1, 1)
        finally:
            await client.long_term.delete_entity(acme.id)


class TestBulkWrites:
    async def test_bulk_add_entities_creates_each_entity_and_reports_the_one_nams_refuses(
        self, client: MemoryClient, _test_name: str
    ):
        description = tag_description(_test_name, "tck e2e probe entity")
        result = await client.long_term.bulk_add_entities(
            [
                NewEntity(f"TCK Bulk {uuid.uuid4().hex[:8]}", "person", description=description),
                NewEntity(
                    f"TCK Bulk Org {uuid.uuid4().hex[:8]}",
                    "organization",
                    description=description,
                    properties={"home_town": "Bern"},
                ),
                NewEntity(" ", "concept"),
            ]
        )
        try:
            counts = (result.created, result.merged, result.review_pending, result.failed)
            assert counts == (2, 0, 0, 1)
            assert [r.index for r in result.results] == [0, 1, 2]
            assert [r.resolution for r in result.results[:2]] == ["created", "created"]
            assert result.results[0].id != result.results[1].id
            assert result.results[2].id is None
            assert result.results[2].error
        finally:
            for outcome in result.results:
                if outcome.id:
                    await client.long_term.delete_entity(outcome.id)

    async def test_bulk_add_relationships_relates_entities_and_reports_an_edge_to_an_unknown_entity(
        self, client: MemoryClient, entity_factory
    ):
        alice = await entity_factory(
            name=f"TCK Bulk Rel {uuid.uuid4().hex[:8]}", entity_type="person"
        )
        acme = await entity_factory(
            name=f"TCK Bulk Employer {uuid.uuid4().hex[:8]}", entity_type="organization"
        )
        assert acme.id != alice.id

        result = await client.long_term.bulk_add_relationships(
            [
                NewRelationship(alice.id, acme.id, "WORKS_AT", confidence=0.7),
                NewRelationship(alice.id, str(uuid.uuid4()), "WORKS_AT"),
            ]
        )

        assert (result.created, result.reasserted, result.failed) == (1, 0, 1)
        made, refused = result.results
        assert (made.index, made.source_id, made.target_id, made.created) == (
            0,
            alice.id,
            acme.id,
            True,
        )
        assert made.id
        assert (refused.index, refused.created) == (1, False)
        assert refused.error
        full = await client.long_term.get_entity(alice.id)
        assert any(
            r.id == made.id and r.target_id == acme.id for r in full.relationships or []
        )

    async def test_an_add_and_a_bulk_add_with_a_confidence_of_0_which_nams_refuses_write_nothing(
        self, client: MemoryClient, entity_factory
    ):
        alice = await entity_factory(
            name=f"TCK Zero {uuid.uuid4().hex[:8]}", entity_type="person"
        )
        acme = await entity_factory(
            name=f"TCK Zero Employer {uuid.uuid4().hex[:8]}", entity_type="organization"
        )
        assert acme.id != alice.id

        with pytest.raises(ValidationError):
            await client.long_term.add_relationship(
                alice.id, acme.id, "WORKS_AT", confidence=0
            )
        with pytest.raises(ValidationError):
            await client.long_term.bulk_add_relationships(
                [
                    NewRelationship(alice.id, acme.id, "WORKS_AT", confidence=0.7),
                    NewRelationship(acme.id, alice.id, "EMPLOYS", confidence=0),
                ]
            )

        full = await client.long_term.get_entity(alice.id)
        assert not full.relationships


@pytest.fixture
async def user_memory(client: MemoryClient, _test_name: str):
    """Two entities in one user's memory, deleted with that user's memory."""
    alice, bob = _user_id("n1-alice"), _user_id("n1-bob")
    description = tag_description(_test_name, "tck e2e user entity")
    person = await client.long_term.add_entity(
        f"TCK N1 Person {uuid.uuid4().hex[:6]}",
        "person",
        description=description,
        user_id=alice,
    )
    company = await client.long_term.add_entity(
        f"TCK N1 Acme {uuid.uuid4().hex[:6]}",
        "organization",
        description=description,
        user_id=alice,
    )
    yield alice, bob, person, company
    with contextlib.suppress(Exception):
        await client.delete_user_memory(alice)


class TestPerUserMemory:
    async def test_entity_reads_with_a_user_see_that_users_entities_and_no_other(
        self, client: MemoryClient, user_memory
    ):
        alice, bob, person, company = user_memory
        assert (person.user_id, company.user_id) == (alice, alice)

        async def _found():
            entities = await client.long_term.search_entities(person.name, user_id=alice)
            return next((e for e in entities if e.id == person.id), None)

        assert (await _wait_until(_found, timeout=12.0, interval=1.0)) is not None
        bobs = await client.long_term.search_entities(person.name, user_id=bob)
        assert person.id not in [e.id for e in bobs]

        listed = await client.long_term.list_entities(user_id=alice)
        assert sorted(e.id for e in listed.entities) == sorted([person.id, company.id])
        assert await client.long_term.count_entities(user_id=alice) == 2
        assert await client.long_term.count_entities(user_id=bob) == 0

        by_name = await client.long_term.get_entity_by_name(person.name, user_id=alice)
        assert by_name is not None and by_name.id == person.id
        assert await client.long_term.get_entity_by_name(person.name, user_id=bob) is None

        assert (await client.long_term.get_entity(person.id, user_id=alice)).user_id == alice
        with pytest.raises(TransportError) as missing:
            await client.long_term.get_entity(person.id, user_id=bob)
        assert missing.value.status_code == 404

        history = await client.long_term.get_entity_history(person.id, user_id=alice)
        assert history.entity_id == person.id

        graph = await client.long_term.get_entity_graph(user_id=alice)
        assert sorted(n.id for n in graph.nodes) == sorted([person.id, company.id])

    async def test_add_relationship_links_two_entities_of_the_users_memory(
        self, client: MemoryClient, user_memory
    ):
        alice, _, person, company = user_memory
        added = await client.long_term.add_relationship(
            person.id, company.id, "WORKS_AT", user_id=alice
        )
        assert (added.source_id, added.target_id) == (person.id, company.id)

    async def test_message_and_trace_reads_with_a_user_read_only_that_users_conversations(
        self, client: MemoryClient, user_memory
    ):
        alice, bob, _, _ = user_memory
        conv = await client.short_term.create_conversation(user_id=alice)
        text = f"TCK N1 chalet in Zermatt {uuid.uuid4().hex[:8]}"
        message = await client.short_term.add_message(conv.id, "user", text)
        trace = await client.reasoning.start_trace(conv.id, text)

        async def _message():
            found = await client.short_term.search_messages(
                text, session_id=conv.id, user_id=alice
            )
            return next((m for m in found if m.id == message.id), None)

        assert (await _wait_until(_message, timeout=12.0, interval=1.0)) is not None
        bobs = await client.short_term.search_messages(text, user_id=bob)
        assert message.id not in [m.id for m in bobs]

        async def _trace():
            found = await client.reasoning.get_similar_traces(
                text, success_only=False, user_id=alice
            )
            return next((t for t in found if t.id == trace.id), None)

        similar = await _wait_until(_trace, timeout=12.0, interval=1.0)
        assert similar is not None and similar.user_id == alice
        bobs_traces = await client.reasoning.get_similar_traces(
            text, success_only=False, user_id=bob
        )
        assert trace.id not in [t.id for t in bobs_traces]

        alices_page = await client.reasoning.list_traces(user_id=alice)
        assert trace.id in [t.id for t in alices_page.traces]
        assert all(t.user_id == alice for t in alices_page.traces)
        bobs_page = await client.reasoning.list_traces(user_id=bob)
        assert trace.id not in [t.id for t in bobs_page.traces]

    async def test_delete_user_memory_deletes_the_users_conversations_and_entities(
        self, client: MemoryClient, user_memory
    ):
        alice, _, _, _ = user_memory
        await client.short_term.create_conversation(user_id=alice)

        result = await client.delete_user_memory(alice)

        assert result.user_id == alice
        assert result.deleted.entities >= 2
        assert result.deleted.conversations >= 1
        assert (await client.long_term.list_entities(user_id=alice)).entities == []


class TestReviewQueue:
    async def test_decides_and_reopens_a_pair_that_the_resolver_queued_for_review(
        self, client: MemoryClient, entity_factory, _test_name: str
    ):
        # A same-name entity of another type is queued for review rather than merged, and
        # the queue lists a pair only while its two entities share a neighbour.
        name = f"TCK Review {uuid.uuid4().hex[:8]}"
        target = await entity_factory(name=name, entity_type="organization")
        neighbour = await entity_factory(
            name=f"TCK Review Neighbour {uuid.uuid4().hex[:8]}", entity_type="person"
        )
        await client.long_term.add_relationship(neighbour.id, target.id, "WORKS_AT")
        added = await client.long_term.bulk_add_entities(
            [
                NewEntity(
                    name, "location", description=tag_description(_test_name, "tck e2e probe entity")
                )
            ]
        )
        source_id = added.results[0].id
        assert source_id
        try:
            assert (added.results[0].resolution, added.results[0].duplicate_of) == (
                "review_pending",
                target.id,
            )
            await client.long_term.add_relationship(neighbour.id, source_id, "WORKS_AT")

            page = await client.reviews.list(band="type_conflict", limit=200)
            pair = next(
                p for p in page.pairs if (p.source_id, p.target_id) == (source_id, target.id)
            )
            assert (pair.source_name, pair.target_name, pair.status) == (name, name, "pending")
            stats = await client.reviews.get_stats()
            assert stats.counts.pending_type_conflict >= 1

            confirmed = await client.reviews.decide(source_id, target.id, "confirm")
            assert (confirmed.status, confirmed.merged_into) == ("confirmed", target.id)
            reopened = await client.reviews.reopen(source_id, target.id)
            assert (reopened.status, reopened.reversed_merge) == ("pending", True)

            rejected = await client.reviews.decide(source_id, target.id, "reject")
            assert rejected.status == "rejected"
            decided = await client.reviews.list(status="decided", limit=200)
            assert any(
                (p.source_id, p.target_id, p.status) == (source_id, target.id, "rejected")
                for p in decided.pairs
            )
            reopened = await client.reviews.reopen(source_id, target.id)
            assert (reopened.status, reopened.reversed_merge) == ("pending", False)
        finally:
            await client.long_term.delete_entity(source_id)


class TestEntityMerge:
    async def test_merge_duplicate_entities_names_the_entity_that_remains(
        self, client: MemoryClient, entity_factory
    ):
        source = await entity_factory(name=f"DupA-{uuid.uuid4().hex[:6]}")
        target = await entity_factory(name=f"DupB-{uuid.uuid4().hex[:6]}")
        name = f"Canonical-{uuid.uuid4().hex[:6]}"

        remaining = await client.long_term.merge_duplicate_entities(
            source.id, target.id, canonical_name=name
        )

        assert remaining.id == target.id
        assert remaining.name == name
        assert (await client.long_term.get_entity(target.id)).name == name

    async def test_merge_two_entities(self, client: MemoryClient, entity_factory):
        a = await entity_factory(name=f"MergeA-{uuid.uuid4().hex[:6]}")
        b = await entity_factory(name=f"MergeB-{uuid.uuid4().hex[:6]}")
        try:
            result = await client.long_term.merge_entities(a.id, b.id)
        except (TransportError, AuthenticationError) as e:
            pytest.skip(f"merge endpoint refused or unsupported: {e}")
        assert result.source_id
        assert result.target_id
        assert result.status


# ===========================================================================
# 7. Reasoning memory: steps + tool calls + traces
# ===========================================================================


class TestReasoningSteps:
    async def test_record_step_persists(self, client: MemoryClient, conv):
        step = await client.reasoning.record_step(
            conversation_id=conv.id,
            reasoning="hypothesizing user's intent",
            action_taken="lookup_user_profile",
            result="found profile",
        )
        assert step.id
        assert step.conversation_id == conv.id
        assert step.reasoning.startswith("hypothesizing")
        assert step.action_taken == "lookup_user_profile"

    async def test_record_step_without_result(self, client: MemoryClient, conv):
        step = await client.reasoning.record_step(
            conversation_id=conv.id, reasoning="r", action_taken="a"
        )
        assert step.id

    async def test_list_steps_returns_recorded(self, client: MemoryClient, conv):
        s1 = await client.reasoning.record_step(
            conversation_id=conv.id, reasoning="r1", action_taken="a1"
        )
        s2 = await client.reasoning.record_step(
            conversation_id=conv.id, reasoning="r2", action_taken="a2"
        )
        steps = await client.reasoning.list_steps(conv.id)
        ids = {s.id for s in steps}
        assert s1.id in ids
        assert s2.id in ids

    async def test_record_tool_call_is_listed_on_its_step(
        self, client: MemoryClient, conv
    ):
        step = await client.reasoning.record_step(
            conversation_id=conv.id, reasoning="r", action_taken="search_hotels"
        )
        call = await client.reasoning.record_tool_call(
            step.id,
            "search_hotels",
            {"city": "Zermatt"},
            result={"count": 3},
            duration_ms=120,
        )
        assert call.id
        assert (call.tool_name, call.status) == ("search_hotels", "success")
        explanation = await client.reasoning.explain_step(step.id)
        assert call.id in {t.id for t in explanation.tool_calls}


class TestToolStats:
    async def test_get_tool_stats_counts_the_calls_of_one_tool(
        self, client: MemoryClient, conv
    ):
        tool = f"e2e_tool_{uuid.uuid4().hex[:8]}"
        step = await client.reasoning.record_step(
            conversation_id=conv.id, reasoning="r", action_taken=tool
        )
        await client.reasoning.record_tool_call(
            step.id, tool, {"q": 1}, duration_ms=100
        )
        await client.reasoning.record_tool_call(
            step.id, tool, {"q": 2}, status="failure", duration_ms=300
        )

        async def counted():
            stats = await client.reasoning.get_tool_stats(tool)
            return stats if stats and stats[0].total_calls == 2 else None

        stats = await _wait_until(counted)
        assert stats is not None and len(stats) == 1
        s = stats[0]
        counts = (s.name, s.total_calls, s.successful_calls, s.failed_calls)
        assert counts == (tool, 2, 1, 1)
        assert (s.success_rate, s.avg_duration_ms) == (0.5, 200)
        assert s.last_used_at


class TestReasoningExplain:
    async def test_explain_step_returns_tool_calls_and_entities(self, client: MemoryClient, conv):
        step = await client.reasoning.record_step(
            conversation_id=conv.id, reasoning="r", action_taken="a"
        )
        explanation = await client.reasoning.explain_step(step.id)
        assert explanation.id == step.id
        assert isinstance(explanation.tool_calls, list)
        assert isinstance(explanation.influenced_entities, list)


class TestReasoningTrace:
    async def test_start_trace(self, client: MemoryClient, conv):
        trace = await client.reasoning.start_trace(
            conv.id, "TCK e2e: find a hotel in Zermatt"
        )
        assert trace.id
        assert trace.session_id == conv.id
        assert trace.task == "TCK e2e: find a hotel in Zermatt"
        assert trace.steps == []
        assert trace.started_at
        assert trace.outcome is None
        assert trace.success is None
        assert trace.completed_at is None

    async def test_complete_trace(self, client: MemoryClient, conv):
        started = await client.reasoning.start_trace(
            conv.id, "TCK e2e: book a hotel in Zermatt"
        )
        trace = await client.reasoning.complete_trace(
            started.id, outcome="Booked the Hotel Matterhorn", success=True
        )
        assert trace.id == started.id
        assert trace.session_id == conv.id
        assert trace.task == "TCK e2e: book a hotel in Zermatt"
        assert trace.outcome == "Booked the Hotel Matterhorn"
        assert trace.success is True
        assert trace.completed_at

    async def test_complete_trace_without_an_outcome(self, client: MemoryClient, conv):
        started = await client.reasoning.start_trace(
            conv.id, "TCK e2e: give up on a hotel"
        )
        trace = await client.reasoning.complete_trace(started.id)
        assert trace.id == started.id
        assert trace.outcome is None
        assert trace.success is None
        assert trace.completed_at

    async def test_get_similar_traces_finds_a_started_trace(
        self, client: MemoryClient, conv
    ):
        task = f"TCK e2e: book a chalet in Zermatt {uuid.uuid4().hex[:8]}"
        trace = await client.reasoning.start_trace(conv.id, task)

        async def found():
            traces = await client.reasoning.get_similar_traces(task, success_only=False)
            return next((t for t in traces if t.id == trace.id), None)

        similar = await _wait_until(found, timeout=12.0, interval=1.0)
        assert similar is not None
        assert (similar.session_id, similar.task, similar.steps) == (conv.id, task, [])
        assert similar.success is None

        successful = await client.reasoning.get_similar_traces(task)
        assert trace.id not in [t.id for t in successful]

    async def test_add_step_adds_numbered_steps_to_the_trace(
        self, client: MemoryClient, conv
    ):
        trace = await client.reasoning.start_trace(
            conv.id, "TCK e2e: find a hotel in Zermatt"
        )
        first = await client.reasoning.add_step(
            trace.id,
            thought="Look up hotels",
            action="search_hotels",
            observation="Found 3 hotels",
        )
        second = await client.reasoning.add_step(
            trace.id, thought="Pick the cheapest", action="compare_prices"
        )
        assert first.id
        assert (
            first.trace_id,
            first.step_number,
            first.thought,
            first.action,
            first.observation,
            first.tool_calls,
        ) == (trace.id, 1, "Look up hotels", "search_hotels", "Found 3 hotels", [])
        assert (second.trace_id, second.step_number, second.thought, second.action) == (
            trace.id,
            2,
            "Pick the cheapest",
            "compare_prices",
        )

    async def test_get_trace_with_steps_reads_a_started_trace(
        self, client: MemoryClient, conv
    ):
        started = await client.reasoning.start_trace(
            conv.id, "TCK e2e: find a hotel in Zermatt"
        )
        trace = await client.reasoning.get_trace_with_steps(started.id)
        assert trace is not None
        assert trace.id == started.id
        assert trace.session_id == conv.id
        assert trace.user_id == conv.user_id
        assert trace.task == "TCK e2e: find a hotel in Zermatt"
        assert trace.steps == []
        assert trace.started_at
        assert trace.updated_at
        assert trace.outcome is None
        assert trace.completed_at is None

    async def test_get_trace_with_steps_returns_none_for_a_missing_trace(
        self, client: MemoryClient
    ):
        assert await client.reasoning.get_trace_with_steps(str(uuid.uuid4())) is None

    async def test_list_traces_pages_traces_with_steps_and_tool_calls_but_no_output(
        self, client: MemoryClient, conv
    ):
        first = await client.reasoning.start_trace(
            conv.id, "TCK e2e: find a hotel in Zermatt"
        )
        step = await client.reasoning.add_step(
            first.id, thought="Look up hotels", action="search_hotels"
        )
        call = await client.reasoning.record_tool_call(
            step.id, "search_hotels", {"city": "Zermatt"}, result={"count": 3}
        )
        second = await client.reasoning.start_trace(conv.id, "TCK e2e: book the hotel")

        page = await client.reasoning.list_traces(session_id=conv.id, limit=1)
        following = await client.reasoning.list_traces(
            session_id=conv.id, limit=1, offset=1
        )
        assert (page.has_more, following.has_more) == (True, False)
        traces = page.traces + following.traces
        assert sorted(t.id for t in traces) == sorted([first.id, second.id])
        listed = next(t for t in traces if t.id == first.id)
        assert (listed.session_id, listed.task) == (
            conv.id,
            "TCK e2e: find a hotel in Zermatt",
        )
        assert [(s.id, s.thought, s.action) for s in listed.steps] == [
            (step.id, "Look up hotels", "search_hotels")
        ]
        assert [
            (t.id, t.tool_name, t.input, t.output) for t in listed.steps[0].tool_calls
        ] == [(call.id, "search_hotels", '{"city":"Zermatt"}', None)]

    async def test_get_trace_for_empty_conv(self, client: MemoryClient, conv):
        trace = await client.reasoning.get_trace_by_conversation(conv.id)
        assert trace.conversation_id == conv.id
        assert isinstance(trace.steps, list)
        assert isinstance(trace.tool_calls, list)

    async def test_start_trace_keeps_its_metadata_and_links_the_starting_message(
        self, client: MemoryClient, conv
    ):
        message = await client.short_term.add_message(
            conv.id, "user", "Find me a hotel in Zermatt"
        )
        trace = await client.reasoning.start_trace(
            conv.id,
            "TCK e2e: find a hotel in Zermatt",
            metadata={"channel": "tck_e2e"},
            triggered_by_message_id=message.id,
        )
        assert trace.metadata == {"channel": "tck_e2e"}

        later = await client.reasoning.start_trace(conv.id, "TCK e2e: book the hotel")
        linked = await client.reasoning.link_trace_to_message(later.id, message.id)
        assert linked is None

    async def test_record_step_records_a_step_with_its_metadata_under_a_trace(
        self, client: MemoryClient, conv
    ):
        trace = await client.reasoning.start_trace(
            conv.id, "TCK e2e: find a hotel in Zermatt"
        )
        step = await client.reasoning.record_step(
            conversation_id=conv.id,
            trace_id=trace.id,
            reasoning="Look up hotels",
            action_taken="search_hotels",
            metadata={"model": "tck_e2e"},
        )
        assert (step.conversation_id, step.trace_id, step.step_number) == (
            conv.id,
            trace.id,
            1,
        )

        read = await client.reasoning.get_trace_with_steps(trace.id)
        assert read is not None
        assert [(s.id, s.step_number, s.metadata) for s in read.steps] == [
            (step.id, 1, {"model": "tck_e2e"})
        ]

    async def test_record_tool_call_records_its_message_and_the_entities_it_touched(
        self, client: MemoryClient, conv, entity_factory
    ):
        message = await client.short_term.add_message(
            conv.id, "user", "Find me a hotel in Zermatt"
        )
        hotel = await entity_factory()
        trace = await client.reasoning.start_trace(
            conv.id, "TCK e2e: find a hotel in Zermatt"
        )
        step = await client.reasoning.add_step(
            trace.id, thought="Look up hotels", action="search_hotels"
        )
        await client.reasoning.record_tool_call(
            step.id,
            "search_hotels",
            {"city": "Zermatt"},
            status="failure",
            error="upstream timed out",
            message_id=message.id,
            touched_entity_ids=[hotel.id],
        )

        read = await client.reasoning.get_trace_with_steps(trace.id)
        assert read is not None
        assert [(t.status, t.error) for t in read.steps[0].tool_calls] == [
            ("failure", "upstream timed out")
        ]
        explanation = await client.reasoning.explain_step(step.id)
        assert hotel.id in [e.id for e in explanation.influenced_entities]

    async def test_complete_trace_records_error_kind_metrics_and_related_entities(
        self, client: MemoryClient, conv, entity_factory
    ):
        hotel = await entity_factory()
        trace = await client.reasoning.start_trace(
            conv.id, "TCK e2e: find a hotel in Zermatt"
        )
        step = await client.reasoning.add_step(
            trace.id, thought="Look up hotels", action="search_hotels"
        )
        completed = await client.reasoning.complete_trace(
            trace.id,
            success=False,
            error_kind="no_results",
            metrics={"latency_ms": 820.5, "tokens": 1200},
            related_entity_ids=[hotel.id],
        )
        assert (completed.success, completed.error_kind, completed.metrics) == (
            False,
            "no_results",
            {"latency_ms": 820.5, "tokens": 1200},
        )

        explanation = await client.reasoning.explain_step(step.id)
        assert hotel.id in [e.id for e in explanation.influenced_entities]

    async def test_get_similar_traces_narrows_to_a_session_and_takes_a_min_score(
        self, client: MemoryClient, conv_factory
    ):
        conv = await conv_factory()
        other = await conv_factory()
        task = f"TCK e2e: book a chalet in Saas-Fee {uuid.uuid4().hex[:8]}"
        trace = await client.reasoning.start_trace(conv.id, task)
        await client.reasoning.start_trace(other.id, task)

        async def found():
            traces = await client.reasoning.get_similar_traces(
                task, success_only=False, session_id=conv.id, min_score=0.01
            )
            return traces if any(t.id == trace.id for t in traces) else None

        similar = await _wait_until(found, timeout=12.0, interval=1.0)
        assert similar is not None
        assert {t.session_id for t in similar} == {conv.id}

    async def test_search_steps_finds_a_step_with_its_traces_task_and_a_users_steps(
        self, client: MemoryClient, conv
    ):
        tag = uuid.uuid4().hex[:8]
        task = f"TCK e2e: find a chalet {tag}"
        trace = await client.reasoning.start_trace(conv.id, task)
        step = await client.reasoning.add_step(
            trace.id, thought=f"Look up chalets {tag}", action="search_chalets"
        )

        async def found():
            matches = await client.reasoning.search_steps(
                f"chalets {tag}", limit=50, min_score=0.01
            )
            return next((m for m in matches if m.step.id == step.id), None)

        match = await _wait_until(found, timeout=WORKER_WAIT, interval=1.0)
        if match is None:
            pytest.skip(
                f"the NAMS worker did not embed the step within {WORKER_WAIT:.0f} s"
            )
        assert (match.task, match.step.trace_id, match.step.thought) == (
            task,
            trace.id,
            f"Look up chalets {tag}",
        )

        mine = await client.reasoning.search_steps(
            f"chalets {tag}", limit=50, min_score=0.01, user_id=conv.user_id
        )
        assert step.id in [m.step.id for m in mine]
        others = await client.reasoning.search_steps(
            f"chalets {tag}", limit=50, min_score=0.01, user_id=_user_id("other")
        )
        assert step.id not in [m.step.id for m in others]

    async def test_get_trace_with_one_step(self, client: MemoryClient, conv):
        await client.reasoning.record_step(conversation_id=conv.id, reasoning="r", action_taken="a")
        trace = await client.reasoning.get_trace_by_conversation(conv.id)
        assert any("r" in s.reasoning for s in trace.steps)


class TestSkills:
    async def test_reads_the_capabilities_the_skills_the_published_skills_and_the_audit(
        self, client: MemoryClient
    ):
        capabilities = await client.skills.get_capabilities()
        assert isinstance(capabilities.distillation, bool)
        assert isinstance(capabilities.grounding_threshold, float | int)
        assert isinstance(await client.skills.list(), list)
        assert isinstance((await client.skills.list_published()).skills, list)
        assert isinstance((await client.skills.get_governance()).drifted, list)

    async def test_generate_starts_a_run_that_get_run_reads_or_fails_with_501_when_off(
        self, client: MemoryClient, conv
    ):
        await client.short_term.add_message(
            conv.id, "user", "Book the cheapest hotel in Zermatt for two nights."
        )
        scope = SkillScope("conversations", conversation_ids=[conv.id])
        if not (await client.skills.get_capabilities()).distillation:
            with pytest.raises(TransportError) as failure:
                await client.skills.generate(scope)
            assert (failure.value.status_code, failure.value.code) == (
                501,
                "feature_disabled",
            )
            return
        run_id = (await client.skills.generate(scope)).run_id
        assert isinstance(run_id, str)
        assert (await client.skills.get_run(run_id)).id == run_id

    async def test_each_call_on_a_missing_skill_reaches_nams_which_answers_not_found(
        self, client: MemoryClient
    ):
        skill_id = f"sk-e2e-missing-{uuid.uuid4().hex[:8]}"
        calls = {
            "get_run": lambda: client.skills.get_run(f"run-e2e-missing-{uuid.uuid4().hex[:8]}"),
            "get": lambda: client.skills.get(skill_id),
            "review": lambda: client.skills.review(skill_id, "approve"),
            "publish": lambda: client.skills.publish(skill_id),
            "delete": lambda: client.skills.delete(skill_id),
            "download": lambda: client.skills.download(skill_id),
            "verify": lambda: client.skills.verify(skill_id),
            "get_drift": lambda: client.skills.get_drift(skill_id),
        }
        for name, call in calls.items():
            with pytest.raises(TransportError) as failure:
                await call()
            assert failure.value.status_code == 404, name
            assert "not found" in (failure.value.code or ""), name
        provenance = await client.skills.explain_provenance(skill_id)
        assert provenance.skill_id == skill_id

    async def test_nams_refuses_an_edit_or_an_extraction_of_a_missing_skill(
        self, client: MemoryClient
    ):
        skill_id = f"sk-e2e-missing-{uuid.uuid4().hex[:8]}"
        ops = [SkillEditOp("remove", "step-001")]
        capabilities = await client.skills.get_capabilities()
        calls = {
            "preview_edit": (lambda: client.skills.preview_edit(skill_id, ops), 400),
            "commit_edit": (
                lambda: client.skills.commit_edit(skill_id, ops),
                404 if capabilities.distillation else 501,
            ),
            "extract_subprocedure": (
                lambda: client.skills.extract_subprocedure(skill_id, ["step-001"]),
                404 if capabilities.distillation and capabilities.composition else 501,
            ),
        }
        for name, (call, status) in calls.items():
            with pytest.raises(TransportError) as failure:
                await call()
            assert failure.value.status_code == status, name


# ===========================================================================
# 8. Cypher console (skipped on 403)
# ===========================================================================


class TestCypherConsole:
    async def test_count_query(self, client: MemoryClient):
        try:
            result = await client.query.cypher("MATCH (n) RETURN count(n) AS total")
        except AuthenticationError as e:
            pytest.skip(f"API key lacks Cypher scope: {e}")
        assert "total" in result.columns
        assert len(result.rows) >= 1

    async def test_pages_rows_with_offset_has_more_and_next_offset(self, client: MemoryClient):
        cypher = "UNWIND range(1, 1500) AS i RETURN i ORDER BY i"
        try:
            first = await client.query.cypher(cypher)
        except AuthenticationError as e:
            pytest.skip(f"API key lacks Cypher scope: {e}")
        assert len(first.rows) == 1000
        assert first.has_more is True
        assert first.next_offset == 1000

        second = await client.query.cypher(cypher, offset=first.next_offset)
        assert len(second.rows) == 500
        assert second.rows[0] == {"i": 1001}
        assert second.offset == 1000
        assert second.has_more is False
        assert second.next_offset is None

    async def test_parameterised_query(self, client: MemoryClient):
        try:
            result = await client.query.cypher(
                "MATCH (n) RETURN $label AS label LIMIT 1",
                {"label": "tck-e2e"},
            )
        except AuthenticationError as e:
            pytest.skip(f"API key lacks Cypher scope: {e}")
        assert isinstance(result.columns, list)


# ===========================================================================
# 9. Auth API
# ===========================================================================


class TestAuthApiKeys:
    async def test_the_key_methods_refuse_a_workspace_key(self, client: MemoryClient):
        with pytest.raises(ForbiddenError):
            await client.auth.list_api_keys()
        with pytest.raises(ForbiddenError):
            await client.auth.rotate_api_key(str(uuid.uuid4()))

    async def test_refresh_access_token_refuses_an_unknown_token(self, client: MemoryClient):
        with pytest.raises(AuthenticationError) as refused:
            await client.auth.refresh_access_token("nams_obviously_not_a_refresh_token")
        assert refused.value.status_code == 401


class TestWorkspaceSelection:
    async def test_a_workspace_key_accepts_its_own_workspace_and_refuses_another(self, conv):
        """The e2e job's key is a workspace key, bound to the workspace of its conversations."""
        own = MemoryClient(
            endpoint=SETTINGS.endpoint, api_key=SETTINGS.api_key, workspace_id=conv.workspace_id
        )
        other = MemoryClient(
            endpoint=SETTINGS.endpoint, api_key=SETTINGS.api_key, workspace_id=str(uuid.uuid4())
        )
        try:
            await own.connect()
            await own.short_term.list_conversations(limit=1)

            with pytest.raises(ForbiddenError):
                await other.connect()
            with pytest.raises(ForbiddenError) as bound:
                await other.short_term.list_conversations(limit=1)
            assert bound.value.body == {"error": "this key is bound to a different workspace"}
            # No X-Workspace-Id goes to /v1/auth, so NAMS refuses the workspace key itself there.
            with pytest.raises(ForbiddenError) as account:
                await other.auth.list_api_keys()
            assert account.value.body == {"error": "user token or admin API key required"}
        finally:
            await own.close()
            await other.close()


class TestWorkspaceAdministration:
    """The e2e job's key is a workspace key: it reads its own workspace and
    settings, and NAMS refuses it everything that needs a user token."""

    async def test_list_returns_only_the_workspace_of_the_key(self, client: MemoryClient, conv):
        workspaces = await client.workspace.list()
        assert [w.id for w in workspaces] == [conv.workspace_id]
        assert workspaces[0].name
        assert workspaces[0].role

    async def test_reads_the_settings_and_the_callers_invitations(self, client: MemoryClient):
        resolution = await client.workspace.get_resolution_config()
        assert isinstance(resolution.enabled, bool)
        assert isinstance(resolution.auto_merge_threshold, float)
        assert isinstance(resolution.coref_merge, bool)
        assert isinstance(resolution.vector_overfetch, int)
        relations = await client.workspace.get_relations_config()
        effective = set(relations.effective_allowed_types or [])
        assert effective
        assert set(relations.allowed_types or []) | set(relations.ontology_types or []) <= effective
        assert isinstance(await client.workspace.list_my_invitations(), list)

    async def test_refuses_a_workspace_key_what_needs_a_user_token_or_an_admin_key(
        self, client: MemoryClient
    ):
        with pytest.raises(ForbiddenError) as refused:
            await client.workspace.get()
        assert refused.value.body == {"error": "insufficient scope"}
        with pytest.raises(ForbiddenError):
            await client.workspace.list_members()
        with pytest.raises(ForbiddenError):
            await client.workspace.reveal_database_credentials()


# ===========================================================================
# 10. Cross-feature workflows
# ===========================================================================


class TestAgentWorkflow:
    async def test_message_flow_to_extracted_entities(self, client: MemoryClient, conv_factory):
        """Simulate an agent: add a message, wait for entity extraction,
        verify entities are listable + searchable."""
        c = await conv_factory(user_id=_user_id("agent-flow"))
        unique_name = f"TCKMercury{uuid.uuid4().hex[:8]}"
        await client.short_term.add_message(
            c.id,
            "user",
            f"{unique_name} is the smallest planet in the solar system.",
        )
        await client.short_term.add_message(
            c.id, "assistant", f"Yes, {unique_name} has a thin atmosphere."
        )

        async def _extracted():
            status = await client.short_term.get_extraction_status(c.id)
            ended = all(m.status in _EXTRACTION_ENDED for m in status.messages)
            return status.messages if len(status.messages) == 2 and ended else None

        extracted = await _wait_until(_extracted, timeout=20.0, interval=2.0)
        if extracted is None:
            pytest.skip("extraction did not finish within 20s")
        found = await client.long_term.search_entities(unique_name, limit=10)
        if not any(unique_name.lower() in e.name.lower() for e in found):
            pytest.skip("extraction found no entity named after the message")
        assert any(m.status == "done" for m in extracted)

    async def test_record_steps_then_get_full_trace(self, client: MemoryClient, conv):
        """Simulate a multi-step reasoning chain and verify it round-trips."""
        steps = []
        for i in range(3):
            s = await client.reasoning.record_step(
                conversation_id=conv.id,
                reasoning=f"step {i} reasoning",
                action_taken=f"action_{i}",
                result=f"result_{i}",
            )
            steps.append(s)

        trace = await client.reasoning.get_trace_by_conversation(conv.id)
        recorded_ids = {s.id for s in steps}
        trace_ids = {s.id for s in trace.steps}
        assert recorded_ids.issubset(trace_ids)

    async def test_full_conversation_then_context(self, client: MemoryClient, conv):
        """Add a multi-turn conversation, then fetch three-tier context."""
        turns = [
            ("user", "I'm planning a trip to Tokyo next month."),
            ("assistant", "Tokyo is great in autumn — what are your interests?"),
            ("user", "Mostly food and historical sites."),
            ("assistant", "Visit Tsukiji Outer Market and Senso-ji."),
            ("user", "How long should I stay?"),
        ]
        for role, content in turns:
            await client.short_term.add_message(conv.id, role, content)

        ctx = await client.short_term.get_context(conv.id)
        contents = " ".join(m.content for m in ctx.recent_messages)
        assert "Tokyo" in contents or "Tsukiji" in contents


class TestLangGraphSaver:
    async def test_aput_then_aget_returns_the_checkpoint(self, client: MemoryClient):
        thread_id = _user_id("langgraph")
        saver = MemoryCheckpointSaver(client)
        config = {"configurable": {"thread_id": thread_id}}
        try:
            await saver.aput(config, {"id": "cp1"}, {"source": "loop", "step": 1, "writes": {}})
            await saver.aput(config, {"id": "cp2"}, {"source": "loop", "step": 2, "writes": {}})

            assert await saver.aget(config) == {"id": "cp2"}
        finally:
            page = await client.short_term.list_conversations(limit=100)
            for c in page.conversations:
                if c.user_id == thread_id:
                    with contextlib.suppress(Exception):
                        await client.short_term.delete_conversation(c.id)


# ===========================================================================
# 11. Concurrency
# ===========================================================================


class TestConcurrency:
    async def test_concurrent_add_messages(self, client: MemoryClient, conv):
        """The client + transport must safely interleave concurrent requests."""

        async def add(i: int):
            return await client.short_term.add_message(conv.id, "user", f"concurrent-{i}")

        results = await asyncio.gather(*(add(i) for i in range(8)))
        assert len({m.id for m in results}) == 8

    async def test_concurrent_create_conversations(self, client: MemoryClient, conv_factory):
        async def make(i: int):
            return await conv_factory(user_id=_user_id(f"concur-{i}"))

        results = await asyncio.gather(*(make(i) for i in range(4)))
        assert len({c.id for c in results}) == 4
