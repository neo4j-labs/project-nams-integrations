"""One contract test per method that ``contract/coverage.json`` maps for
Python: the method is called through the REST transport against a local stub,
the captured request must be the manifest's operation and match the pinned
spec, and the operation's fixture must match the spec and be mapped by the SDK.

A case with ``gap`` is a known mismatch that a later plan item fixes. It is a
strict xfail, so the PR that fixes the mismatch must remove the marker.
"""

from __future__ import annotations

import dataclasses
from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any

import pytest
import respx

from neo4j_nams import (
    ActiveOntology,
    AgentStep,
    BulkEntitiesResult,
    BulkEntityOutcome,
    BulkRelationshipOutcome,
    BulkRelationshipsResult,
    DatabaseConnectionInput,
    DeleteSkillResult,
    DomainInfo,
    Entity,
    EntityGraph,
    EntityGraphEdge,
    EntityGraphNode,
    EntityPage,
    EntityTypeChange,
    EntityTypeDef,
    EntityTypeDiff,
    ExpandedEdge,
    ExpandedGraph,
    ExpandedNode,
    ExtractionStatus,
    ExtractSubprocedureResult,
    GenerateSkillResult,
    ImportWarning,
    MemoryClient,
    MessageExtractionStatus,
    MigrationJob,
    MigrationSpec,
    ModeChange,
    NewEntity,
    NewRelationship,
    Ontology,
    OntologyDiff,
    OntologyDocument,
    OntologyImportResult,
    OntologyRecord,
    OntologySummary,
    OntologyVersion,
    PendingType,
    PropertyDef,
    PublishSkillResult,
    ReasoningStep,
    ReasoningTrace,
    RelatedEntity,
    RelatedEntityList,
    RelationsConfig,
    RelationshipDef,
    RelationshipDiff,
    ReopenedReview,
    ResolutionConfig,
    ReviewConfidenceBucket,
    ReviewCounts,
    ReviewDecision,
    ReviewPair,
    ReviewSkillResult,
    ReviewTypeConflict,
    SkillEditOp,
    SkillRunStarted,
    SkillScope,
    StepMatch,
    ToolCall,
    TracePage,
    TransportError,
    TypeMapping,
    TypeRename,
    UserMemoryCounts,
    UserMemoryDeletion,
    ValidationError,
)
from tests.contract.harness import Contract, Stub, coverage, fixture

pytestmark = pytest.mark.contract


def _id(n: int) -> str:
    return f"3f2b8c1e-5d4a-4e7b-9c6f-0000000000{n:02d}"


CONV, MSG1, MSG2, ENT1, ENT2, ENT3, STEP, TOOL, TRACE, TOOL2 = (
    _id(1),
    _id(2),
    _id(3),
    _id(11),
    _id(12),
    _id(13),
    _id(21),
    _id(22),
    _id(23),
    _id(24),
)
ENT4, ENT15, ENT16, REL2, REL3 = _id(14), _id(15), _id(16), _id(62), _id(63)
OBS, REFL, REFL0, KEY, REL, WS = _id(31), _id(32), _id(33), _id(41), _id(61), _id(71)
ONT, VER, JOB, VER0, VER3 = _id(51), _id(52), _id(53), _id(54), _id(55)
WS2, INV, INV2 = _id(72), _id(91), _id(92)
ALICE, IVY = "auth0|65f1c2d4e5f6a7b8c9d0e1f1", "auth0|65f1c2d4e5f6a7b8c9d0e1f2"
RUN = f"run-{_id(81)}"
SKILL, SKILL_VERSION = f"sk-{RUN}", f"sv-{RUN}"
# The pairId that NAMS computes for the pair ENT4 → ENT1.
PAIR = "f7c863dea2d47dfe"
T1 = "2026-08-26T09:15:30Z"
T2 = "2026-08-26T09:16:00Z"
CURSOR = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI3VDEwOjAwOjAwWiJ9"
NEXT_CURSOR = "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI2VDA5OjE2OjAwWiJ9"
# The cursor of the entity page before the fixture's, and the one that NAMS
# computes for its last entity.
ENTITY_CURSOR = "eyJ2IjoiQWRhIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTAifQ"
NEXT_ENTITY_CURSOR = "eyJ2IjoiQm9iIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTUifQ"
ENDPOINT = "http://nams.stub/v1"

# User data that the SDK sends, and that NAMS returns, with its keys as written.
SENT_METADATA = {"trip_id": "t-1"}
RETURNED_METADATA = {"sourceApp": "docs"}
SENT_METRICS = {"latency_ms": 820.5, "tokens": 1200}
SENT_PROPERTIES = {"home_town": "Bern"}
# Relation types are user data: their keys go to NAMS and come back as written.
RELATION_DESCRIPTIONS = {"WORKS_AT": "Employment, current or past", "located-in": "Kept as written"}
EXTERNAL = DatabaseConnectionInput(
    uri="neo4j+s://db.example.com",
    username="nams",
    password="external-password",
    database="memory",
)


# The travel ontology of the ontology fixtures, and as NAMS spells it.
TRAVEL = OntologyDocument(
    domain=DomainInfo(
        id="travel",
        name="Travel",
        description="Trips and places",
        tagline="Go places",
        emoji="plane",
    ),
    entity_types=[
        EntityTypeDef(
            label="Hotel",
            pole_type="LOCATION",
            subtype="Lodging",
            description="A place to stay",
            color="#1f77b4",
            icon="hotel",
            pii_sensitive=False,
            properties=[
                PropertyDef(
                    name="rating",
                    type="string",
                    required=True,
                    unique=False,
                    enum=["budget", "standard", "luxury"],
                    pii=False,
                    default="standard",
                )
            ],
        ),
        EntityTypeDef(
            label="Guest",
            pole_type="PERSON",
            pii_sensitive=True,
            properties=[PropertyDef(name="email", type="string", unique=True, pii=True)],
        ),
    ],
    relationships=[
        RelationshipDef(
            type="STAYED_AT",
            source="Guest",
            target="Hotel",
            description="A guest's stay",
            cardinality="many_to_many",
            properties=[PropertyDef(name="since", type="date")],
        )
    ],
    extraction_aliases={"inn": "Hotel", "guesthouse": "Hotel"},
)
TRAVEL_WIRE = fixture("GET /v1/ontologies/active")["body"]["ontology"]

VERSION = OntologyVersion(
    id=VER,
    ontology_id=ONT,
    revision=2,
    validation_mode="strict",
    document=TRAVEL,
    schema_hash="sha256:1f2e",
    created_by="alice",
    created_at=T1,
    message="Add Guest",
)

# The pending types of the pending-type fixtures, the most often seen first.
LODGE = PendingType(
    id="pt_5e0c2a91d4b7",
    label="Lodge",
    status="rejected",
    count=3,
    version_id=VER,
    first_seen_entity_id=_id(11),
    first_seen_at="2026-08-26T09:15:30.482Z",
)
HOSTEL = PendingType(
    id="pt_1c9e4f7a2b6d",
    label="Hostel",
    status="mapped",
    count=2,
    version_id=VER0,
    first_seen_entity_id=_id(13),
    first_seen_at="2026-08-25T17:02:11.904Z",
)
CONCIERGE = PendingType(
    id="pt_8b3f6d1e0a2c",
    label="Concierge",
    status="rejected",
    count=1,
    version_id=VER,
    first_seen_entity_id=_id(12),
    first_seen_at="2026-08-26T09:16:00.107Z",
)
PORTER = PendingType(
    id="pt_e47a0d3c9b1f",
    label="Porter",
    status="pending",
    count=1,
    version_id=VER0,
    first_seen_entity_id=_id(14),
    first_seen_at="2026-08-25T17:05:42.319Z",
)

MIGRATION_SPEC = MigrationSpec(
    from_version_id=VER0,
    to_version_id=VER,
    type_mappings=[
        TypeMapping(from_="Lodging", to="Hotel", match_by="property", to_pole="Location")
    ],
    batch_size=500,
    dry_run=True,
    dedup_by_name=True,
)


@dataclass
class Case:
    call: Callable[[MemoryClient], Awaitable[Any]]
    maps: Callable[[Any], None] | None = None
    sent: Callable[[Any], None] | None = None
    # Asserts on the query of the first request, beyond the spec.
    query: Callable[[dict[str, str]], None] | None = None
    # The path of the first request, where the spec cannot tell its parameters apart.
    path: str | None = None
    gap: str | None = None


def _has(obj: Any, **expected: Any) -> None:
    """Each expected attribute is on the result, with the fixture's value."""
    actual = {name: getattr(obj, name, "<no such attribute>") for name in expected}
    assert actual == expected


def _maps_get_conversation(conv: Any) -> None:
    assert [m.id for m in conv.messages] == [MSG1, MSG2]
    _has(conv.messages[0], role="user", timestamp=T1, metadata=RETURNED_METADATA)
    assert conv.truncated is True


def _maps_context(ctx: Any) -> None:
    _has(ctx.reflections[0], id=REFL, source_obs_ids=[OBS], superseded_by_id=REFL0)
    _has(ctx.observations[0], id=OBS, source_msg_ids=[MSG1, MSG2])
    _has(ctx.recent_messages[0], id=MSG2, role="assistant")


def _maps_entity(entity: Any) -> None:
    _has(entity, id=ENT1, name="Alice")
    _has(
        entity.relationships[0],
        id=REL,
        type="VISITED",
        target_id=ENT2,
        target_name="Zermatt",
        direction="out",
    )


def _maps_history(history: Any) -> None:
    assert history.entity_id == ENT1
    _has(history.mentions[0], conversation_id=CONV, message_id=MSG1, timestamp=T1)


def _maps_graph(graph: Any) -> None:
    _equals(
        graph,
        EntityGraph(
            nodes=[
                EntityGraphNode(id=ENT16, name="Carol", type="PERSON"),
                EntityGraphNode(id=ENT1, name="Alice", type="PERSON"),
            ],
            edges=[EntityGraphEdge(id=REL3, source=ENT1, target=ENT16, type="KNOWS")],
            truncated=True,
        ),
    )


def _maps_tool_stats(stats: Any) -> None:
    assert len(stats) == 1
    _has(
        stats[0],
        name="search_hotels",
        total_calls=3,
        successful_calls=2,
        failed_calls=1,
        success_rate=0.6667,
        avg_duration_ms=120.5,
        last_used_at=T1,
    )


def _maps_explanation(step: Any) -> None:
    _has(step, id=STEP, conversation_id=CONV, action_taken="search_hotels")
    _has(step.tool_calls[0], id=TOOL, tool_name="search_hotels")
    _has(step.influenced_entities[0], id=ENT2, name="Zermatt")


def _maps_trace(trace: Any) -> None:
    assert trace.conversation_id == CONV
    _has(
        trace.steps[0],
        id=STEP,
        trace_id=TRACE,
        step_number=1,
        reasoning="Look up hotels",
    )
    _has(trace.tool_calls[0], id=TOOL, tool_name="search_hotels")


def _maps_provenance(provenance: Any) -> None:
    assert provenance.entity_id == ENT2
    _has(provenance.steps[0], id=STEP, conversation_id=CONV)


def _maps_similar_traces(traces: Any) -> None:
    assert traces == [
        ReasoningTrace(
            id=TRACE,
            session_id=CONV,
            user_id="alice",
            task="Find a hotel in Zermatt",
            outcome="Booked the Hotel Matterhorn",
            success=True,
            score=0.92,
            started_at=T1,
            completed_at="2026-08-26T09:20:00Z",
            updated_at="2026-08-26T09:20:00Z",
            steps=[
                ReasoningStep(
                    id=STEP,
                    trace_id=TRACE,
                    session_id=CONV,
                    step_number=1,
                    thought="Look up hotels",
                    action="search_hotels",
                    observation="Found 3 hotels",
                    created_at=T1,
                    tool_calls=[
                        ToolCall(
                            id=TOOL,
                            tool_name="search_hotels",
                            input='{"city":"Zermatt"}',
                            status="success",
                            duration_ms=120,
                            created_at=T1,
                        )
                    ],
                )
            ],
        )
    ]


def _maps_step_matches(matches: Any) -> None:
    assert matches == [
        StepMatch(
            step=ReasoningStep(
                id=STEP,
                trace_id=TRACE,
                session_id=CONV,
                step_number=1,
                thought="Look up hotels",
                action="search_hotels",
                observation="Found 3 hotels",
                metadata={"model": "gpt-4o"},
                created_at=T1,
                tool_calls=[
                    ToolCall(
                        id=TOOL,
                        tool_name="search_hotels",
                        input='{"city":"Zermatt"}',
                        status="success",
                        duration_ms=120,
                        created_at=T1,
                    )
                ],
            ),
            score=0.88,
            task="Find a hotel in Zermatt",
            outcome="Booked the Hotel Matterhorn",
            success=True,
        )
    ]


def _maps_trace_page(page: Any) -> None:
    assert page == TracePage(
        traces=[
            ReasoningTrace(
                id=TRACE,
                session_id=CONV,
                user_id="alice",
                task="Find a hotel in Zermatt",
                outcome="No hotel had a free room",
                success=False,
                error_kind="no_results",
                metrics={"latencyMs": 820.5, "tokens": 1200},
                metadata={"channel": "web"},
                started_at=T1,
                completed_at="2026-08-26T09:16:10Z",
                updated_at="2026-08-26T09:16:10Z",
                steps=[
                    ReasoningStep(
                        id=STEP,
                        trace_id=TRACE,
                        session_id=CONV,
                        step_number=1,
                        thought="Look up hotels",
                        action="search_hotels",
                        observation="No hotel has a free room",
                        metadata={"model": "gpt-4o"},
                        created_at=T1,
                        tool_calls=[
                            ToolCall(
                                id=TOOL,
                                tool_name="search_hotels",
                                input='{"city":"Zermatt"}',
                                status="timeout",
                                duration_ms=5000,
                                error="upstream timed out",
                                created_at="2026-08-26T09:15:31Z",
                            ),
                            ToolCall(
                                id=TOOL2,
                                tool_name="search_hotels",
                                input='{"city":"Zermatt"}',
                                status="success",
                                duration_ms=120,
                                created_at="2026-08-26T09:15:37Z",
                            ),
                        ],
                    )
                ],
            )
        ],
        has_more=True,
    )


def _maps_cypher(result: Any) -> None:
    assert result.columns == ["entityName"]
    assert result.rows[0] == {"entityName": "Alice"}
    _has(result, offset=1000, has_more=True, next_offset=1001)


def _maps_conversation_page(page: Any) -> None:
    _has(
        page.conversations[0],
        id=CONV,
        user_id="alice",
        title="Trip to Zermatt",
        metadata=RETURNED_METADATA,
    )
    assert page.next_cursor == NEXT_CURSOR


def _maps_entity_page(page: Any) -> None:
    _has(
        page.entities[0],
        id=ENT1,
        name="Alice",
        created_at=T1,
        source_stage="extraction",
        user_id="alice",
    )
    _equals(
        page,
        EntityPage(
            entities=[
                page.entities[0],
                Entity(
                    id=ENT15,
                    name="Bob",
                    type="PERSON",
                    description="",
                    created_at="2026-08-27T10:00:00Z",
                    updated_at="2026-08-27T10:00:00Z",
                ),
            ],
            next_cursor=NEXT_ENTITY_CURSOR,
        ),
    )


RESOLUTION = {
    "enabled": True,
    "auto_merge_threshold": 0.92,
    "embedding_weight": 0.6,
    "fuzzy_weight": 0.4,
    "fuzzy_min_score": 0.5,
    "semantic_min_score": 0.55,
    "top_k": 25,
    "type_strict": True,
}


def _maps_workspaces(workspaces: Any) -> None:
    assert [w.id for w in workspaces] == [WS, WS2]
    _has(workspaces[0], name="default", status="active", role="owner", db_mode="managed")
    _has(workspaces[1], name="travel-agents", status=None, role=None, db_mode="external")


def _maps_members(members: Any) -> None:
    _has(members[0], id=ALICE, email="alice@example.com", name="Alice", role="owner", joined_at=T1)
    _has(members[1], id=IVY, email=None, name=None, role="developer", joined_at=T2)
    _has(members[2], email="grace@example.com", name="Grace", role=None, joined_at=None)


def _maps_member_invite(invite: Any) -> None:
    _has(
        invite,
        status="invited",
        invite_token="inv_3f9a6c0d2b7e4f18a5c1",
        invite_url="https://memory.neo4jlabs.com/invite/inv_3f9a6c0d2b7e4f18a5c1",
    )
    _has(
        invite.invitation,
        id=INV,
        workspace_id=WS,
        workspace_name="default",
        email="ivy@example.com",
        invitee_user_id=None,
        role="developer",
        status="pending",
        invited_by=ALICE,
        invited_by_name="Alice",
        created_at="2026-10-16T12:00:00Z",
        expires_at="2026-10-23T12:00:00Z",
    )


def _maps_invitations(invitations: Any) -> None:
    assert [i.id for i in invitations] == [INV, INV2]
    _has(invitations[1], email=None, invitee_user_id=IVY, role="viewer", status="expired")


def _maps_managed_database(config: Any) -> None:
    _has(config, mode="managed", connection=None)
    _has(
        config.connections.rw,
        uri="neo4j+s://abc123.databases.neo4j.io",
        database="neo4j",
        username="ws_rw",
        password=None,
    )
    assert [f.name for f in dataclasses.fields(config.connections)] == ["rw"]
    assert "expires_at" not in [f.name for f in dataclasses.fields(config.connections.rw)]


def _maps_external_database(config: Any) -> None:
    _has(config, mode="external", connections=None)
    _has(
        config.connection,
        uri="neo4j+s://db.example.com",
        database="memory",
        username="nams",
        password="fixture-password",
    )


CASES: dict[str, Case] = {
    "clear_all_data": Case(call=lambda c: c.clear_all_data()),
    "delete_user_memory": Case(
        call=lambda c: c.delete_user_memory("alice"),
        query=lambda q: _equals(q, {"userId": "alice"}),
        maps=lambda r: _equals(
            r,
            UserMemoryDeletion(
                user_id="alice",
                deleted=UserMemoryCounts(
                    conversations=2,
                    messages=7,
                    entities=3,
                    relationships=1,
                    aliases=0,
                    observations=1,
                    reflections=1,
                    reasoning_traces=1,
                    agent_steps=2,
                    tool_calls=1,
                ),
            ),
        ),
    ),
    # Short-term memory
    "short_term.add_message": Case(
        call=lambda c: c.short_term.add_message(
            CONV, "user", "Find hotels in Zermatt", metadata=SENT_METADATA
        ),
        sent=lambda body: _has_key(body, "metadata", SENT_METADATA),
        maps=lambda m: _has(
            m,
            id=MSG1,
            role="user",
            content="Find hotels in Zermatt",
            conversation_id=CONV,
            metadata=RETURNED_METADATA,
        ),
    ),
    "short_term.get_conversation": Case(
        call=lambda c: c.short_term.get_conversation(CONV, limit=2),
        query=lambda q: _equals(q, {"limit": "2"}),
        maps=_maps_get_conversation,
    ),
    "short_term.search_messages (POST /v1/conversations/{id}/search)": Case(
        call=lambda c: c.short_term.search_messages(
            "hotels", session_id=CONV, limit=5, threshold=0.5
        ),
        maps=lambda messages: _has(messages[0], id=MSG1, metadata=RETURNED_METADATA),
    ),
    "short_term.search_messages (POST /v1/messages/search)": Case(
        call=lambda c: c.short_term.search_messages(
            "hotels", limit=5, threshold=0.5, user_id="alice"
        ),
        sent=lambda body: _equals(body, {"query": "hotels", "limit": 5, "userId": "alice"}),
        maps=lambda messages: _has(
            messages[0], id=MSG1, conversation_id=CONV, metadata=RETURNED_METADATA
        ),
    ),
    "short_term.create_conversation": Case(
        call=lambda c: c.short_term.create_conversation(
            user_id="alice", metadata=SENT_METADATA
        ),
        sent=lambda body: _has_key(body, "metadata", SENT_METADATA),
        maps=lambda conv: _has(
            conv, id=CONV, user_id="alice", workspace_id=WS, metadata=RETURNED_METADATA
        ),
    ),
    "short_term.list_conversations": Case(
        call=lambda c: c.short_term.list_conversations(
            limit=1, cursor=CURSOR, user_id="alice"
        ),
        query=lambda q: _equals(q, {"limit": "1", "cursor": CURSOR, "userId": "alice"}),
        maps=_maps_conversation_page,
    ),
    "short_term.get_conversation_metadata": Case(
        call=lambda c: c.short_term.get_conversation_metadata(CONV),
        maps=lambda conv: _has(
            conv,
            id=CONV,
            user_id="alice",
            workspace_id=WS,
            created_at=T1,
            metadata=RETURNED_METADATA,
        ),
    ),
    "short_term.delete_conversation": Case(
        call=lambda c: c.short_term.delete_conversation(CONV, purge="extracted"),
        query=lambda q: _equals(q, {"purge": "extracted"}),
        maps=lambda result: _has(result.purged, entities=4, relationships=6, aliases=2),
    ),
    "short_term.get_extraction_status": Case(
        call=lambda c: c.short_term.get_extraction_status(CONV),
        maps=lambda status: _equals(
            status,
            ExtractionStatus(
                messages=[
                    MessageExtractionStatus(
                        id=MSG1,
                        role="user",
                        status="done",
                        last_run_at="2026-08-26T09:15:42.517Z",
                        attempts=1,
                    ),
                    MessageExtractionStatus(
                        id=MSG2,
                        role="assistant",
                        status="error",
                        last_run_at="2026-08-26T09:16:05.031Z",
                        attempts=2,
                        error="extraction timed out",
                    ),
                ],
                summary={"done": 1, "error": 1},
            ),
        ),
    ),
    "short_term.get_context": Case(
        call=lambda c: c.short_term.get_context(CONV), maps=_maps_context
    ),
    "short_term.bulk_add_messages": Case(
        call=lambda c: c.short_term.bulk_add_messages(
            CONV,
            [
                {
                    "role": "user",
                    "content": "Find hotels in Zermatt",
                    "metadata": SENT_METADATA,
                },
                {"role": "assistant", "content": "Here are three hotels."},
            ],
        ),
        sent=lambda body: _has_key(body["messages"][0], "metadata", SENT_METADATA),
        maps=lambda messages: _has(messages[0], id=MSG1, metadata=RETURNED_METADATA),
    ),
    "short_term.get_observations": Case(
        call=lambda c: c.short_term.get_observations(CONV, limit=10),
        maps=lambda obs: _has(
            obs[0], id=OBS, conversation_id=CONV, source_msg_ids=[MSG1, MSG2]
        ),
    ),
    "short_term.get_reflections": Case(
        call=lambda c: c.short_term.get_reflections(CONV),
        maps=lambda refl: _has(
            refl[0],
            id=REFL,
            conversation_id=CONV,
            source_obs_ids=[OBS],
            superseded_by_id=REFL0,
        ),
    ),
    # Long-term memory
    "long_term.add_entity": Case(
        call=lambda c: c.long_term.add_entity(
            "Alice",
            "PERSON",
            description="A traveller",
            properties=SENT_PROPERTIES,
            user_id="alice",
        ),
        sent=lambda body: _equals(
            body,
            {
                "name": "Alice",
                "type": "PERSON",
                "description": "A traveller",
                "properties": SENT_PROPERTIES,
                "userId": "alice",
            },
        ),
        maps=lambda e: _has(
            e,
            id=ENT1,
            name="Alice",
            type="PERSON",
            description="A traveller",
            user_id="alice",
            resolution=None,
        ),
    ),
    "long_term.bulk_add_entities": Case(
        call=lambda c: c.long_term.bulk_add_entities(
            [
                NewEntity(
                    "Alice",
                    "PERSON",
                    description="A traveller",
                    properties=SENT_PROPERTIES,
                    user_id="alice",
                ),
                NewEntity("Alice Smith", "PERSON", user_id="alice"),
                NewEntity("Zermat", "LOCATION"),
                NewEntity("Matterhorn", "Peak"),
            ]
        ),
        sent=lambda body: _equals(
            body,
            {
                "entities": [
                    {
                        "name": "Alice",
                        "type": "PERSON",
                        "description": "A traveller",
                        "properties": SENT_PROPERTIES,
                        "userId": "alice",
                    },
                    {"name": "Alice Smith", "type": "PERSON", "userId": "alice"},
                    {"name": "Zermat", "type": "LOCATION"},
                    {"name": "Matterhorn", "type": "Peak"},
                ]
            },
        ),
        maps=lambda r: _equals(
            r,
            BulkEntitiesResult(
                created=1,
                merged=1,
                review_pending=1,
                failed=1,
                results=[
                    BulkEntityOutcome(
                        index=0,
                        name="Alice",
                        type="PERSON",
                        id=ENT1,
                        resolution="created",
                        user_id="alice",
                    ),
                    BulkEntityOutcome(
                        index=1,
                        name="Alice Smith",
                        type="PERSON",
                        id=ENT1,
                        resolution="merged",
                        merged_into=ENT1,
                        user_id="alice",
                    ),
                    BulkEntityOutcome(
                        index=2,
                        name="Zermat",
                        type="LOCATION",
                        id=ENT3,
                        resolution="review_pending",
                        duplicate_of=ENT2,
                    ),
                    BulkEntityOutcome(
                        index=3,
                        name="Matterhorn",
                        type="Peak",
                        error='Type "Peak" is not declared in the active ontology (revision 2)',
                    ),
                ],
            ),
        ),
    ),
    "long_term.search_entities": Case(
        call=lambda c: c.long_term.search_entities(
            "Alice", limit=5, type="PERSON", user_id="alice"
        ),
        sent=lambda body: _equals(
            body, {"query": "Alice", "limit": 5, "type": "PERSON", "userId": "alice"}
        ),
        maps=lambda es: _has(
            es[0], id=ENT1, name="Alice", type="PERSON", confidence=0.9, user_id="alice"
        ),
    ),
    "long_term.get_entity_by_name": Case(
        call=lambda c: c.long_term.get_entity_by_name(
            "Alice", type="PERSON", user_id="alice"
        ),
        query=lambda q: _equals(q, {"name": "Alice", "type": "PERSON", "userId": "alice"}),
        maps=lambda e: _has(
            e, id=ENT1, name="Alice", type="PERSON", source_stage="extraction"
        ),
    ),
    "long_term.list_entities": Case(
        call=lambda c: c.long_term.list_entities(
            type="PERSON",
            limit=2,
            sort="name",
            order="asc",
            cursor=ENTITY_CURSOR,
            from_=datetime(2026, 8, 1, tzinfo=timezone.utc),
            to=datetime(2026, 9, 1, 1, 59, 59, 500000, tzinfo=timezone(timedelta(hours=2))),
        ),
        query=lambda q: _equals(
            q,
            {
                "type": "PERSON",
                "limit": "2",
                "sort": "name",
                "order": "asc",
                "cursor": ENTITY_CURSOR,
                "from": "2026-08-01T00:00:00Z",
                "to": "2026-08-31T23:59:59.500000Z",
            },
        ),
        maps=_maps_entity_page,
    ),
    "long_term.get_related_entities": Case(
        call=lambda c: c.long_term.get_related_entities(
            ENT1, relationship_type="knows", depth=3, limit=2, user_id="alice"
        ),
        query=lambda q: _equals(
            q,
            {
                "depth": "3",
                "relationshipType": "knows",
                "limit": "2",
                "userId": "alice",
            },
        ),
        maps=lambda r: _equals(
            r,
            RelatedEntityList(
                entities=[
                    RelatedEntity(
                        id=ENT2,
                        name="Zermatt",
                        type="LOCATION",
                        description="A village below the Matterhorn",
                        created_at=T1,
                        updated_at=T2,
                        confidence=0.8,
                        source_stage="extraction",
                        user_id="alice",
                        hops=1,
                    ),
                    RelatedEntity(
                        id=ENT3,
                        name="Gornergrat",
                        type="LOCATION",
                        description="",
                        created_at=T2,
                        user_id="alice",
                        hops=2,
                    ),
                ],
                truncated=True,
            ),
        ),
    ),
    "long_term.get_entity": Case(
        call=lambda c: c.long_term.get_entity(ENT1, user_id="alice"),
        query=lambda q: _equals(q, {"userId": "alice"}),
        maps=_maps_entity,
    ),
    "long_term.update_entity": Case(
        call=lambda c: c.long_term.update_entity(
            ENT1, name="Alice Smith", description="A frequent traveller"
        ),
        sent=lambda body: _equals(
            body, {"name": "Alice Smith", "description": "A frequent traveller"}
        ),
        maps=lambda e: _has(
            e, id=ENT1, name="Alice Smith", description="A frequent traveller"
        ),
    ),
    "long_term.delete_entity": Case(call=lambda c: c.long_term.delete_entity(ENT1)),
    "long_term.set_entity_feedback": Case(
        call=lambda c: c.long_term.set_entity_feedback(
            ENT1, user_score=0.9, confirmed=True
        ),
        maps=lambda r: _has(r, id=ENT1, updated=True),
    ),
    "long_term.get_entity_history": Case(
        call=lambda c: c.long_term.get_entity_history(ENT1, user_id="alice"),
        query=lambda q: _equals(q, {"userId": "alice"}),
        maps=_maps_history,
    ),
    "long_term.merge_entities": Case(
        call=lambda c: c.long_term.merge_entities(ENT2, ENT1),
        maps=lambda r: _has(r, source_id=ENT2, target_id=ENT1, status="merged"),
    ),
    "long_term.get_entity_graph": Case(
        call=lambda c: c.long_term.get_entity_graph(
            limit=2,
            user_id="alice",
            type="PERSON",
            from_=datetime(2026, 8, 1, tzinfo=timezone.utc),
            to=datetime(2026, 8, 31, 23, 59, 59, tzinfo=timezone.utc),
        ),
        query=lambda q: _equals(
            q,
            {
                "limit": "2",
                "userId": "alice",
                "type": "PERSON",
                "from": "2026-08-01T00:00:00Z",
                "to": "2026-08-31T23:59:59Z",
            },
        ),
        maps=_maps_graph,
    ),
    "long_term.count_entities": Case(
        call=lambda c: c.long_term.count_entities(user_id="alice"),
        query=lambda q: _equals(q, {"userId": "alice"}),
        maps=lambda count: _equals(count, 3),
    ),
    "long_term.add_relationship": Case(
        call=lambda c: c.long_term.add_relationship(
            ENT1, ENT2, "VISITED", confidence=0.8, properties=SENT_METADATA, user_id="alice"
        ),
        sent=lambda body: _equals(
            body,
            {
                "sourceId": ENT1,
                "targetId": ENT2,
                "relationshipType": "VISITED",
                "confidence": 0.8,
                "properties": SENT_METADATA,
                "userId": "alice",
            },
        ),
        maps=lambda r: _has(
            r,
            id=REL,
            source_id=ENT1,
            target_id=ENT2,
            relationship_type="VISITED",
            predicate="visited",
            confidence=0.8,
            created=True,
        ),
    ),
    "long_term.bulk_add_relationships": Case(
        call=lambda c: c.long_term.bulk_add_relationships(
            [
                NewRelationship(
                    ENT1,
                    ENT2,
                    "VISITED",
                    confidence=0.8,
                    properties=SENT_METADATA,
                    user_id="alice",
                ),
                NewRelationship(ENT1, ENT3, "admires"),
                NewRelationship(ENT2, ENT4, "NEAR"),
            ]
        ),
        sent=lambda body: _equals(
            body,
            {
                "relationships": [
                    {
                        "sourceId": ENT1,
                        "targetId": ENT2,
                        "relationshipType": "VISITED",
                        "confidence": 0.8,
                        "properties": SENT_METADATA,
                        "userId": "alice",
                    },
                    {"sourceId": ENT1, "targetId": ENT3, "relationshipType": "admires"},
                    {"sourceId": ENT2, "targetId": ENT4, "relationshipType": "NEAR"},
                ]
            },
        ),
        maps=lambda r: _equals(
            r,
            BulkRelationshipsResult(
                created=1,
                reasserted=1,
                failed=1,
                results=[
                    BulkRelationshipOutcome(
                        index=0,
                        source_id=ENT1,
                        target_id=ENT2,
                        id=REL,
                        relationship_type="VISITED",
                        predicate="visited",
                        confidence=0.8,
                        created=True,
                    ),
                    BulkRelationshipOutcome(
                        index=1,
                        source_id=ENT1,
                        target_id=ENT3,
                        id=REL2,
                        relationship_type="RELATED_TO",
                        predicate="admires",
                        confidence=0.9,
                    ),
                    BulkRelationshipOutcome(
                        index=2,
                        source_id=ENT2,
                        target_id=ENT4,
                        error="source or target entity not found in this workspace",
                    ),
                ],
            ),
        ),
    ),
    "long_term.expand_graph": Case(
        call=lambda c: c.long_term.expand_graph(
            ENT1, loaded_ids=[ENT3], depth=2, user_id="alice"
        ),
        sent=lambda body: _equals(
            body, {"nodeId": ENT1, "loadedIds": [ENT3], "depth": 2, "userId": "alice"}
        ),
        maps=lambda g: _equals(
            g,
            ExpandedGraph(
                nodes=[
                    ExpandedNode(
                        id=ENT2,
                        labels=["Entity", "LOCATION"],
                        properties={
                            "id": ENT2,
                            "name": "Zermatt",
                            "type": "LOCATION",
                            "aliases": ["Zermatt VS"],
                            "mention_count": 3,
                        },
                    ),
                    ExpandedNode(
                        id=MSG1,
                        labels=["Message"],
                        properties={
                            "id": MSG1,
                            "role": "user",
                            "content": "Alice is planning a trip to Zermatt.",
                        },
                    ),
                ],
                edges=[
                    ExpandedEdge(
                        id=f"{ENT1}|VISITED|{ENT2}",
                        source_id=ENT1,
                        target_id=ENT2,
                        type="VISITED",
                        legacy_type="",
                        confidence=0.8,
                        method="api",
                        predicate="visited",
                        source_message_count=0,
                    ),
                    ExpandedEdge(
                        id=f"{MSG1}|MENTIONS|{ENT1}",
                        source_id=MSG1,
                        target_id=ENT1,
                        type="MENTIONS",
                        legacy_type="",
                        confidence=0.95,
                        method="llm",
                        predicate="",
                        source_message_count=1,
                    ),
                ],
                truncated=True,
                total=5,
                shown=2,
            ),
        ),
    ),
    # Reasoning memory
    "reasoning.start_trace": Case(
        call=lambda c: c.reasoning.start_trace(
            CONV,
            "Find a hotel in Zermatt",
            metadata=SENT_METADATA,
            triggered_by_message_id=MSG1,
        ),
        sent=lambda body: _equals(
            body,
            {
                "conversationId": CONV,
                "task": "Find a hotel in Zermatt",
                "metadata": SENT_METADATA,
                "triggeredByMessageId": MSG1,
            },
        ),
        maps=lambda t: _has(
            t,
            id=TRACE,
            session_id=CONV,
            task="Find a hotel in Zermatt",
            steps=[],
            outcome=None,
            success=None,
            started_at=T1,
            completed_at=None,
        ),
    ),
    "reasoning.complete_trace": Case(
        call=lambda c: c.reasoning.complete_trace(
            TRACE,
            outcome="Booked the Hotel Matterhorn",
            success=True,
            error_kind="none",
            metrics=SENT_METRICS,
            related_entity_ids=[ENT2],
        ),
        sent=lambda body: _equals(
            body,
            {
                "outcome": "Booked the Hotel Matterhorn",
                "success": True,
                "errorKind": "none",
                "metrics": SENT_METRICS,
                "relatedEntityIds": [ENT2],
            },
        ),
        maps=lambda t: _has(
            t,
            id=TRACE,
            session_id=CONV,
            task="Find a hotel in Zermatt",
            steps=[],
            outcome="Booked the Hotel Matterhorn",
            success=True,
            started_at=T1,
            completed_at=T2,
        ),
    ),
    "reasoning.get_trace_with_steps": Case(
        call=lambda c: c.reasoning.get_trace_with_steps(TRACE),
        maps=lambda t: _equals(
            t,
            ReasoningTrace(
                id=TRACE,
                session_id=CONV,
                user_id="alice",
                task="Find a hotel in Zermatt",
                outcome="No hotel had a free room",
                success=False,
                error_kind="no_results",
                metrics={"latencyMs": 820.5, "tokens": 1200},
                metadata={"channel": "web"},
                started_at=T1,
                completed_at="2026-08-26T09:16:10Z",
                updated_at="2026-08-26T09:16:10Z",
                steps=[
                    ReasoningStep(
                        id=STEP,
                        trace_id=TRACE,
                        session_id=CONV,
                        step_number=1,
                        thought="Look up hotels",
                        action="search_hotels",
                        observation="No hotel has a free room",
                        metadata={"model": "gpt-4o"},
                        created_at=T1,
                        tool_calls=[
                            ToolCall(
                                id=TOOL,
                                tool_name="search_hotels",
                                input='{"city":"Zermatt"}',
                                status="timeout",
                                duration_ms=5000,
                                error="upstream timed out",
                                created_at="2026-08-26T09:15:31Z",
                            ),
                            ToolCall(
                                id=TOOL2,
                                tool_name="search_hotels",
                                input='{"city":"Zermatt"}',
                                output='{"hotels":[]}',
                                status="success",
                                duration_ms=120,
                                created_at="2026-08-26T09:15:37Z",
                            ),
                        ],
                    )
                ],
            ),
        ),
    ),
    "reasoning.list_traces": Case(
        call=lambda c: c.reasoning.list_traces(
            session_id=CONV, limit=1, offset=2, user_id="alice"
        ),
        query=lambda q: _equals(
            q, {"conversationId": CONV, "limit": "1", "offset": "2", "userId": "alice"}
        ),
        maps=_maps_trace_page,
    ),
    "reasoning.record_step": Case(
        call=lambda c: c.reasoning.record_step(
            conversation_id=CONV,
            trace_id=TRACE,
            reasoning="Look up hotels",
            action_taken="search_hotels",
            result="Found 3 hotels",
            metadata=SENT_METADATA,
        ),
        sent=lambda body: _equals(
            body,
            {
                "conversationId": CONV,
                "traceId": TRACE,
                "reasoning": "Look up hotels",
                "actionTaken": "search_hotels",
                "result": "Found 3 hotels",
                "metadata": SENT_METADATA,
            },
        ),
        maps=lambda s: _equals(
            s,
            AgentStep(
                id=STEP,
                conversation_id=CONV,
                trace_id=TRACE,
                step_number=1,
                reasoning="Look up hotels",
                action_taken="search_hotels",
                result="Found 3 hotels",
            ),
        ),
    ),
    "reasoning.record_tool_call": Case(
        call=lambda c: c.reasoning.record_tool_call(
            STEP,
            "search_hotels",
            {"city": "Zermatt"},
            result='{"count":3}',
            duration_ms=120,
            message_id=MSG1,
            touched_entity_ids=[ENT2],
        ),
        sent=lambda body: _equals(
            body,
            {
                "stepId": STEP,
                "toolName": "search_hotels",
                "input": '{"city":"Zermatt"}',
                "output": '{"count":3}',
                "status": "success",
                "durationMs": 120,
                "messageId": MSG1,
                "touchedEntityIds": [ENT2],
            },
        ),
        maps=lambda t: _has(t, id=TOOL, tool_name="search_hotels", status="success"),
    ),
    "reasoning.get_tool_stats": Case(
        call=lambda c: c.reasoning.get_tool_stats("search_hotels"),
        query=lambda q: _equals(q, {"toolName": "search_hotels"}),
        maps=_maps_tool_stats,
    ),
    "reasoning.get_similar_traces": Case(
        call=lambda c: c.reasoning.get_similar_traces(
            "Find a hotel in Zermatt",
            limit=3,
            success_only=False,
            min_score=0.5,
            session_id=CONV,
            user_id="alice",
        ),
        sent=lambda body: _equals(
            body,
            {
                "query": "Find a hotel in Zermatt",
                "limit": 3,
                "successOnly": False,
                "minScore": 0.5,
                "conversationId": CONV,
                "userId": "alice",
            },
        ),
        maps=_maps_similar_traces,
    ),
    "reasoning.search_steps": Case(
        call=lambda c: c.reasoning.search_steps(
            "hotels in Zermatt",
            limit=5,
            success_only=True,
            min_score=0.5,
            user_id="alice",
        ),
        sent=lambda body: _equals(
            body,
            {
                "query": "hotels in Zermatt",
                "limit": 5,
                "successOnly": True,
                "minScore": 0.5,
                "userId": "alice",
            },
        ),
        maps=_maps_step_matches,
    ),
    "reasoning.link_trace_to_message": Case(
        call=lambda c: c.reasoning.link_trace_to_message(TRACE, MSG1),
        sent=lambda body: _equals(body, {"messageId": MSG1}),
        maps=lambda result: _equals(result, None),
    ),
    "reasoning.list_steps": Case(
        call=lambda c: c.reasoning.list_steps(CONV),
        maps=lambda steps: _has(
            steps[0],
            id=STEP,
            trace_id=TRACE,
            step_number=1,
            reasoning="Look up hotels",
            action_taken="search_hotels",
        ),
    ),
    "reasoning.explain_step": Case(
        call=lambda c: c.reasoning.explain_step(STEP), maps=_maps_explanation
    ),
    "reasoning.get_trace_by_conversation": Case(
        call=lambda c: c.reasoning.get_trace_by_conversation(CONV), maps=_maps_trace
    ),
    "reasoning.get_entity_provenance": Case(
        call=lambda c: c.reasoning.get_entity_provenance(ENT2), maps=_maps_provenance
    ),
    # Query console
    "query.cypher": Case(
        call=lambda c: c.query.cypher(
            "MATCH (e:Entity {userId: $user_id}) RETURN e.name AS entityName"
            " ORDER BY entityName",
            {"user_id": "alice"},
            offset=1000,
        ),
        sent=lambda body: (
            _has_key(body, "params", {"user_id": "alice"}),
            _has_key(body, "offset", 1000),
        ),
        maps=_maps_cypher,
    ),
    # Auth
    "auth.list_api_keys": Case(
        call=lambda c: c.auth.list_api_keys(),
        maps=lambda keys: _has(
            keys[0],
            id=KEY,
            label="ci",
            workspace_id=WS,
            scopes=["memory:read", "memory:write"],
            created_at=T1,
            expires_at="2026-11-24T09:15:30Z",
        ),
    ),
    "auth.create_api_key": Case(
        call=lambda c: c.auth.create_api_key(
            "ci",
            "workspace",
            workspace_id=WS,
            allow_provision=True,
            expires_in_minutes=60,
        ),
        sent=lambda body: _equals(
            body,
            {
                "label": "ci",
                "category": "workspace",
                "workspaceId": WS,
                "allowProvision": True,
                "expiresInMinutes": 60,
            },
        ),
        maps=lambda k: _has(
            k,
            id=KEY,
            key="nams_contract-created",
            label="ci",
            category="workspace",
            workspace_id=WS,
            expires_at="2026-08-26T10:15:30Z",
        ),
    ),
    "auth.revoke_api_key": Case(call=lambda c: c.auth.revoke_api_key(KEY)),
    "auth.rotate_api_key": Case(
        call=lambda c: c.auth.rotate_api_key(KEY),
        maps=lambda k: _has(
            k,
            id=KEY,
            key="nams_contract-rotated",
            label="ci",
            expires_at="2026-08-26T10:45:30Z",
        ),
    ),
    "auth.reveal_api_key": Case(
        call=lambda c: c.auth.reveal_api_key(KEY),
        maps=lambda k: _has(k, id=KEY, key="nams_contract-revealed"),
    ),
    "auth.refresh_access_token": Case(
        call=lambda c: c.auth.refresh_access_token("contract-refresh"),
        maps=lambda t: _has(
            t,
            access_token="contract-access-token",
            refresh_token="contract-refresh-token",
            expires_in=None,
        ),
        sent=lambda body: _equals(body, {"refresh_token": "contract-refresh"}),
    ),
    # Skills: each NAMS field under its snake_case name, and a null is None.
    "skills.get_capabilities": Case(
        call=lambda c: c.skills.get_capabilities(),
        maps=lambda r: _equals(_set(r), _skill_body("GET /v1/skills/capabilities")),
    ),
    "skills.generate": Case(
        call=lambda c: c.skills.generate(
            SkillScope(
                "traces", trace_ids=[TRACE], user_id="alice", focus_entity_ids=[ENT1]
            ),
            name_hint="book-a-hotel",
            skill_id=SKILL,
            procedure_format="graph",
        ),
        sent=lambda body: _equals(
            body,
            {
                "scope": {
                    "type": "traces",
                    "traceIds": [TRACE],
                    "userId": "alice",
                    "focusEntityIds": [ENT1],
                },
                "nameHint": "book-a-hotel",
                "skillId": SKILL,
                "procedureFormat": "graph",
            },
        ),
        maps=lambda r: _equals(
            r, GenerateSkillResult(run_id=RUN, status="extracting", deduplicated=True)
        ),
    ),
    "skills.get_run": Case(
        call=lambda c: c.skills.get_run(RUN),
        maps=lambda r: (
            _equals(_set(r), _skill_body("GET /v1/skills/runs/{id}")),
            _has(r, skill_version_id=None, completed_at=None),
        ),
    ),
    "skills.list": Case(
        call=lambda c: c.skills.list(),
        maps=lambda r: (
            _equals([_set(s) for s in r], _skill_body("GET /v1/skills")["skills"]),
            _has(r[1], drift_stale_claims=None, drift_checked_at=None),
            _has(
                r[2],
                latest_version=None,
                grounding_score=None,
                review_status=None,
                drift_stale_claims=None,
                drift_checked_at=None,
            ),
        ),
    ),
    "skills.get": Case(
        call=lambda c: c.skills.get(SKILL),
        maps=lambda r: (
            _equals(_set(r), _skill_body("GET /v1/skills/{id}")),
            _has(r.versions[0], review_feedback=None, published_at=None),
        ),
    ),
    "skills.review": Case(
        call=lambda c: c.skills.review(SKILL, "approve", feedback="Clear and grounded."),
        sent=lambda body: _equals(
            body, {"decision": "approve", "feedback": "Clear and grounded."}
        ),
        maps=lambda r: _equals(r, ReviewSkillResult(review_status="approved", skill_id=SKILL)),
    ),
    "skills.publish": Case(
        call=lambda c: c.skills.publish(SKILL),
        maps=lambda r: _equals(
            r, PublishSkillResult(status="published", skill_id=SKILL, attested=True)
        ),
    ),
    "skills.delete": Case(
        call=lambda c: c.skills.delete(SKILL),
        maps=lambda r: _equals(r, DeleteSkillResult(status="deleted", skill_id=SKILL)),
    ),
    "skills.list_published": Case(
        call=lambda c: c.skills.list_published(),
        maps=lambda r: _equals(_set(r), _skill_body("GET /v1/skills/published")),
    ),
    # The fixture has no body: the zip's bytes are checked in the REST transport tests.
    "skills.download": Case(
        call=lambda c: c.skills.download(SKILL, version=SKILL_VERSION),
        query=lambda q: _equals(q, {"version": SKILL_VERSION}),
        maps=lambda r: _equals(r, b""),
    ),
    "skills.verify": Case(
        call=lambda c: c.skills.verify(SKILL, version=SKILL_VERSION),
        query=lambda q: _equals(q, {"version": SKILL_VERSION}),
        maps=lambda r: _equals(_set(r), _skill_body("GET /v1/skills/{id}/verify")),
    ),
    "skills.explain_provenance": Case(
        call=lambda c: c.skills.explain_provenance(SKILL, version=SKILL_VERSION),
        query=lambda q: _equals(q, {"version": SKILL_VERSION}),
        maps=lambda r: _equals(
            _set(r), _skill_body("GET /v1/skills/{id}/explain-provenance")
        ),
    ),
    "skills.get_drift": Case(
        call=lambda c: c.skills.get_drift(SKILL, version=SKILL_VERSION),
        query=lambda q: _equals(q, {"version": SKILL_VERSION}),
        maps=lambda r: _equals(_set(r), _skill_body("GET /v1/skills/{id}/drift")),
    ),
    "skills.get_governance": Case(
        call=lambda c: c.skills.get_governance(),
        maps=lambda r: _equals(_set(r), _skill_body("GET /v1/skills/governance")),
    ),
    "skills.preview_edit": Case(
        call=lambda c: c.skills.preview_edit(
            SKILL,
            [
                SkillEditOp(
                    "edit_criterion",
                    "step-001",
                    criterion="At least three hotels are found.",
                ),
                SkillEditOp("reorder", "step-002", position=2),
                SkillEditOp("retype", "step-002", kind="description"),
                SkillEditOp("remove", "step-003"),
            ],
            version=SKILL_VERSION,
        ),
        sent=lambda body: _equals(
            body,
            {
                "ops": [
                    {
                        "op": "edit_criterion",
                        "stepId": "step-001",
                        "criterion": "At least three hotels are found.",
                    },
                    {"op": "reorder", "stepId": "step-002", "position": 2},
                    {"op": "retype", "stepId": "step-002", "kind": "description"},
                    {"op": "remove", "stepId": "step-003"},
                ],
                "version": SKILL_VERSION,
            },
        ),
        maps=lambda r: (
            _equals(_set(r), _skill_body("POST /v1/skills/{id}/edit")),
            _has(r, errors=None),
            _has(r.steps[0], depends_on=None),
        ),
    ),
    "skills.commit_edit": Case(
        call=lambda c: c.skills.commit_edit(SKILL, [SkillEditOp("remove", "step-003")]),
        sent=lambda body: _equals(body, {"ops": [{"op": "remove", "stepId": "step-003"}]}),
        maps=lambda r: _equals(r, SkillRunStarted(run_id=f"run-{_id(84)}", status="queued")),
    ),
    "skills.extract_subprocedure": Case(
        call=lambda c: c.skills.extract_subprocedure(
            SKILL, ["step-001", "step-002"], name="search-and-book"
        ),
        sent=lambda body: _equals(
            body, {"stepIds": ["step-001", "step-002"], "name": "search-and-book"}
        ),
        maps=lambda r: _equals(
            r,
            ExtractSubprocedureResult(
                run_id=f"run-{_id(85)}",
                status="queued",
                compose_step_ids=["step-001", "step-002"],
            ),
        ),
    ),
    # Ontologies
    "ontology.list": Case(
        call=lambda c: c.ontology.list(),
        maps=lambda items: _equals(
            items,
            [
                OntologySummary(
                    id=ONT,
                    name="travel",
                    display_name="Travel",
                    description="Trips and places",
                    emoji="plane",
                    tagline="Go places",
                    is_system=False,
                    current_revision=2,
                    is_active=True,
                )
            ],
        ),
    ),
    "ontology.get_version": Case(
        call=lambda c: c.ontology.get_version(ONT, 2),
        maps=lambda v: _equals(v, VERSION),
    ),
    "ontology.get": Case(
        call=lambda c: c.ontology.get(ONT),
        maps=lambda o: _equals(
            o,
            Ontology(
                record=OntologyRecord(
                    id=ONT,
                    name="travel",
                    description="Trips and places",
                    workspace_id=WS,
                    is_system=False,
                    source_sha="9c1d2e3",
                    created_by="alice",
                    created_at=T1,
                ),
                versions=[VERSION],
            ),
        ),
    ),
    "ontology.get_active": Case(
        call=lambda c: c.ontology.get_active(),
        maps=lambda a: _equals(
            a,
            ActiveOntology(
                document=TRAVEL,
                validation_mode="strict",
                revision=2,
                ontology_id=ONT,
                version_id=VER,
                schema_hash="sha256:1f2e",
            ),
        ),
    ),
    "ontology.clone_template": Case(
        call=lambda c: c.ontology.clone_template("travel"),
        maps=lambda v: _equals(v, dataclasses.replace(VERSION, revision=1)),
    ),
    "ontology.create": Case(
        call=lambda c: c.ontology.create(
            TRAVEL, validation_mode="strict", message="Add Guest"
        ),
        sent=lambda body: _equals(
            body,
            {"ontology": TRAVEL_WIRE, "validation_mode": "strict", "message": "Add Guest"},
        ),
        maps=lambda v: _equals(v, VERSION),
    ),
    "ontology.update": Case(
        call=lambda c: c.ontology.update(
            ONT, TRAVEL, validation_mode="strict", message="Add Guest"
        ),
        sent=lambda body: _equals(
            body,
            {"ontology": TRAVEL_WIRE, "validation_mode": "strict", "message": "Add Guest"},
        ),
        maps=lambda v: _equals(v, VERSION),
    ),
    "ontology.activate": Case(
        call=lambda c: c.ontology.activate(VER),
        sent=lambda body: _equals(body, {"version_id": VER}),
        maps=lambda v: _equals(v, VERSION),
    ),
    "ontology.delete": Case(call=lambda c: c.ontology.delete(ONT)),
    "ontology.import_document": Case(
        call=lambda c: c.ontology.import_document(
            content='{"nodes":[{"id":"n0","labels":["Hotel"]}]}', format="arrows"
        ),
        sent=lambda body: _equals(
            body,
            {"content": '{"nodes":[{"id":"n0","labels":["Hotel"]}]}', "format": "arrows"},
        ),
        maps=lambda r: _equals(
            r,
            OntologyImportResult(
                document=TRAVEL,
                warnings=[
                    ImportWarning(
                        code="unknown_field",
                        message="Ignored field colour",
                        path="entity_types[0].colour",
                    )
                ],
                detected_format="arrows",
                suggested_name="travel",
            ),
        ),
    ),
    "ontology.diff": Case(
        call=lambda c: c.ontology.diff(ONT, 1, 2),
        query=lambda q: _equals(q, {"from": "1", "to": "2"}),
        maps=lambda d: _equals(
            d,
            OntologyDiff(
                from_revision=1,
                to_revision=2,
                entity_types=EntityTypeDiff(
                    added=[TRAVEL.entity_types[1]],
                    removed=[EntityTypeDef(label="Lodging", pole_type="LOCATION")],
                    modified=[
                        EntityTypeChange(label="Hotel", fields=["description", "properties"])
                    ],
                    renamed=[TypeRename(from_="Inn", to="Hotel")],
                ),
                relationships=RelationshipDiff(
                    added=[TRAVEL.relationships[0]],
                    removed=[RelationshipDef(type="LOCATED_IN", source="Hotel", target="City")],
                ),
                mode_change=ModeChange(from_="permissive", to="strict"),
            ),
        ),
    ),
    "ontology.migrate": Case(
        call=lambda c: c.ontology.migrate(
            ONT,
            VER0,
            VER,
            [TypeMapping(from_="Lodging", to="Hotel", match_by="property", to_pole="Location")],
            dry_run=True,
            batch_size=500,
            dedup_by_name=True,
        ),
        sent=lambda body: _equals(
            body,
            {
                "spec": {
                    "from_version_id": VER0,
                    "to_version_id": VER,
                    "type_mappings": [
                        {"from": "Lodging", "to": "Hotel", "match_by": "property", "to_pole": "Location"}
                    ],
                    "batch_size": 500,
                    "dry_run": True,
                    "dedup_by_name": True,
                }
            },
        ),
        maps=lambda j: _equals(
            j,
            MigrationJob(
                id=JOB,
                ontology_id=ONT,
                workspace_id=WS,
                status="pending",
                total=10,
                processed=0,
                errored=0,
                spec=MIGRATION_SPEC,
                created_by="alice",
                created_at=T1,
                updated_at="2026-08-26T09:16:00Z",
            ),
        ),
    ),
    "ontology.get_migration": Case(
        call=lambda c: c.ontology.get_migration(JOB),
        maps=lambda j: _equals(
            j,
            MigrationJob(
                id=JOB,
                ontology_id=ONT,
                workspace_id=WS,
                status="failed",
                total=10,
                processed=10,
                errored=1,
                error_message="batch 2: constraint violation",
                spec=MIGRATION_SPEC,
                created_by="alice",
                created_at=T1,
                updated_at="2026-08-26T09:16:00Z",
                started_at="2026-08-26T09:15:31Z",
                completed_at="2026-08-26T09:16:00Z",
            ),
        ),
    ),
    "ontology.list_pending_types (GET /v1/ontologies/pending-types)": Case(
        call=lambda c: c.ontology.list_pending_types(),
        maps=lambda items: _equals(items, [LODGE, CONCIERGE]),
    ),
    "ontology.list_pending_types (GET /v1/ontologies/{id}/pending-types)": Case(
        call=lambda c: c.ontology.list_pending_types(ontology_id=ONT),
        path=f"/v1/ontologies/{ONT}/pending-types",
        maps=lambda items: _equals(items, [LODGE, HOSTEL, CONCIERGE, PORTER]),
    ),
    "ontology.map_pending_type": Case(
        call=lambda c: c.ontology.map_pending_type(ONT, LODGE.id, "Hotel"),
        path=f"/v1/ontologies/{ONT}/pending-types/{LODGE.id}/map",
        sent=lambda body: _equals(body, {"target": "Hotel"}),
        maps=lambda v: _equals(
            v,
            dataclasses.replace(
                VERSION,
                id=VER3,
                revision=3,
                message='Mapped "Lodge" -> Hotel',
                schema_hash="sha256:7a9c",
                created_at="2026-08-26T09:16:00Z",
                document=dataclasses.replace(
                    TRAVEL,
                    extraction_aliases={**TRAVEL.extraction_aliases, "Lodge": "Hotel"},
                ),
            ),
        ),
    ),
    # Workspace
    "workspace.create": Case(
        call=lambda c: c.workspace.create("travel-agents", delete_after_minutes=60),
        sent=lambda body: _equals(
            body, {"name": "travel-agents", "deleteAfterMinutes": 60}
        ),
        maps=lambda w: _has(
            w,
            id=WS2,
            name="travel-agents",
            status="pending",
            delete_at="2026-08-26T10:15:30Z",
        ),
    ),
    "workspace.list": Case(
        call=lambda c: c.workspace.list(),
        maps=_maps_workspaces,
    ),
    "workspace.get": Case(
        call=lambda c: c.workspace.get(),
        maps=lambda w: _has(
            w,
            id=WS,
            name="default",
            status="error",
            status_message="The database did not answer.",
            db_mode="managed",
            created_at=T1,
            delete_at="2026-08-26T10:15:30Z",
            plan=None,
            managed_db_inactivity_days=30,
        ),
    ),
    "workspace.rename": Case(
        call=lambda c: c.workspace.rename("travel"),
        sent=lambda body: _equals(body, {"name": "travel"}),
        maps=lambda r: _equals(r, None),
    ),
    "workspace.delete": Case(
        call=lambda c: c.workspace.delete(),
        maps=lambda r: _equals(r, None),
    ),
    "workspace.provision": Case(
        call=lambda c: c.workspace.provision(restore_from_archive="Jm9xk2Lr0a8Q"),
        sent=lambda body: _equals(body, {"restoreFromArchive": "Jm9xk2Lr0a8Q"}),
        maps=lambda r: _has(r, status="restoring", adopted=False, retry=None),
    ),
    "workspace.reprovision": Case(
        call=lambda c: c.workspace.reprovision(restore_from_archive="Jm9xk2Lr0a8Q"),
        sent=lambda body: _equals(body, {"restoreFromArchive": "Jm9xk2Lr0a8Q"}),
        maps=lambda r: _has(
            r,
            status="provisioning",
            retry=True,
            message="The database is still starting. Call again to continue.",
        ),
    ),
    "workspace.list_archives": Case(
        call=lambda c: c.workspace.list_archives(),
        maps=lambda archives: _has(
            archives[0],
            id="Jm9xk2Lr0a8Q",
            created_at="2026-10-01T03:00:00Z",
            expires_at="2026-10-31T03:00:00Z",
            nodes=1520,
            relationships=3410,
        ),
    ),
    "workspace.list_members": Case(
        call=lambda c: c.workspace.list_members(),
        maps=_maps_members,
    ),
    "workspace.invite_member": Case(
        call=lambda c: c.workspace.invite_member("developer", email="ivy@example.com"),
        sent=lambda body: _equals(body, {"email": "ivy@example.com", "role": "developer"}),
        maps=_maps_member_invite,
    ),
    "workspace.remove_member": Case(
        call=lambda c: c.workspace.remove_member(IVY),
        maps=lambda r: _equals(r, None),
    ),
    "workspace.list_invitations": Case(
        call=lambda c: c.workspace.list_invitations(),
        maps=_maps_invitations,
    ),
    "workspace.revoke_invitation": Case(
        call=lambda c: c.workspace.revoke_invitation(INV),
        maps=lambda r: _equals(r, None),
    ),
    "workspace.list_my_invitations": Case(
        call=lambda c: c.workspace.list_my_invitations(),
        maps=lambda invitations: _has(
            invitations[0],
            id=INV,
            workspace_id=WS2,
            workspace_name="travel-agents",
            status="pending",
        ),
    ),
    "workspace.accept_invitation": Case(
        call=lambda c: c.workspace.accept_invitation(INV),
        maps=lambda i: _has(i, id=INV, workspace_id=WS2, status="accepted", role="developer"),
    ),
    "workspace.decline_invitation": Case(
        call=lambda c: c.workspace.decline_invitation(INV),
        maps=lambda r: _equals(r, None),
    ),
    "workspace.leave": Case(
        call=lambda c: c.workspace.leave(WS2),
        maps=lambda r: _equals(r, None),
    ),
    "workspace.get_database": Case(
        call=lambda c: c.workspace.get_database(),
        maps=_maps_managed_database,
    ),
    "workspace.switch_database": Case(
        call=lambda c: c.workspace.switch_database("external", connection=EXTERNAL),
        sent=lambda body: _equals(
            body,
            {
                "mode": "external",
                "connection": {
                    "uri": "neo4j+s://db.example.com",
                    "username": "nams",
                    "password": "external-password",
                    "database": "memory",
                },
            },
        ),
        maps=lambda r: _has(r, mode="managed", status="active", reused=True),
    ),
    "workspace.test_database_connection": Case(
        call=lambda c: c.workspace.test_database_connection(
            DatabaseConnectionInput(
                uri="neo4j+s://db.example.com", username="nams", password="external-password"
            )
        ),
        sent=lambda body: _equals(
            body,
            {"uri": "neo4j+s://db.example.com", "username": "nams", "password": "external-password"},
        ),
        maps=lambda r: _has(r, success=False, error="connection failed"),
    ),
    "workspace.reveal_database_credentials": Case(
        call=lambda c: c.workspace.reveal_database_credentials(),
        maps=_maps_external_database,
    ),
    "workspace.get_resolution_config": Case(
        call=lambda c: c.workspace.get_resolution_config(),
        maps=lambda r: _equals(
            r,
            ResolutionConfig(
                **{**RESOLUTION, "review_threshold": 0.78, "coref_merge": True, "vector_overfetch": 4}
            ),
        ),
    ),
    "workspace.set_resolution_config": Case(
        call=lambda c: c.workspace.set_resolution_config(
            ResolutionConfig(review_threshold=0.8, top_k=25, coref_merge=False, vector_overfetch=6)
        ),
        sent=lambda body: _equals(
            body,
            {"review_threshold": 0.8, "top_k": 25, "coref_merge": False, "vector_overfetch": 6},
        ),
        maps=lambda r: _equals(
            r,
            ResolutionConfig(
                **{**RESOLUTION, "review_threshold": 0.8, "coref_merge": False, "vector_overfetch": 6}
            ),
        ),
    ),
    "workspace.get_relations_config": Case(
        call=lambda c: c.workspace.get_relations_config(),
        maps=lambda r: _equals(
            r,
            RelationsConfig(
                enabled=True,
                allowed_types=["WORKS_AT", "LOCATED_IN"],
                fallback_type="RELATED_TO",
                min_confidence=0.5,
                custom_descriptions=RELATION_DESCRIPTIONS,
                ontology_types=["STAYS_AT"],
                effective_allowed_types=["WORKS_AT", "LOCATED_IN", "STAYS_AT"],
            ),
        ),
    ),
    "workspace.set_relations_config": Case(
        call=lambda c: c.workspace.set_relations_config(
            RelationsConfig(
                allowed_types=["WORKS_AT"],
                custom_descriptions=RELATION_DESCRIPTIONS,
                ontology_types=["STAYS_AT"],
                effective_allowed_types=["WORKS_AT", "STAYS_AT"],
            )
        ),
        sent=lambda body: _equals(
            body, {"allowed_types": ["WORKS_AT"], "custom_descriptions": RELATION_DESCRIPTIONS}
        ),
        maps=lambda r: _has(
            r, allowed_types=["WORKS_AT"], effective_allowed_types=["WORKS_AT", "STAYS_AT"]
        ),
    ),
    "reviews.list": Case(
        call=lambda c: c.reviews.list(status="pending", band="similarity", limit=2, offset=4),
        query=lambda q: _equals(
            q, {"status": "pending", "band": "similarity", "limit": "2", "offset": "4"}
        ),
        maps=lambda page: (
            _equals(len(page.pairs), 2),
            _equals(
                page.pairs[0],
                ReviewPair(
                    pair_id=PAIR,
                    source_id=ENT4,
                    source_name="Alice Smith",
                    source_type="PERSON",
                    target_id=ENT1,
                    target_name="Alice",
                    target_type="PERSON",
                    confidence=0.86,
                    method="fuzzy",
                    evidence="Same first name, same trip",
                    created_at=T1,
                    status="pending",
                    related_pairs=1,
                    merge_rel_count=2,
                ),
            ),
            _equals(page.truncated, True),
        ),
    ),
    "reviews.get_stats": Case(
        call=lambda c: c.reviews.get_stats(),
        maps=lambda s: (
            _equals(
                s.counts,
                ReviewCounts(
                    pending=2,
                    confirmed=3,
                    rejected=1,
                    skipped=1,
                    pending_type_conflict=1,
                    pending_similarity=1,
                ),
            ),
            _equals(
                s.top_type_conflicts,
                [ReviewTypeConflict(source_type="PERSON", target_type="ORGANIZATION", count=1)],
            ),
            _equals(len(s.confidence_distribution), 7),
            _equals(
                s.confidence_distribution[0], ReviewConfidenceBucket(threshold=0.99, at_or_above=1)
            ),
        ),
    ),
    "reviews.decide": Case(
        call=lambda c: c.reviews.decide(ENT4, ENT1, "confirm", resolved_type="PERSON"),
        path=f"/v1/reviews/{PAIR}/decision",
        sent=lambda body: _equals(
            body,
            {"sourceId": ENT4, "targetId": ENT1, "action": "confirm", "resolvedType": "PERSON"},
        ),
        maps=lambda d: _equals(
            d,
            ReviewDecision(
                status="confirmed",
                source_id=ENT4,
                target_id=ENT1,
                merged_into=ENT1,
                resolved_type="PERSON",
                reviewed_by=ALICE,
            ),
        ),
    ),
    "reviews.reopen": Case(
        call=lambda c: c.reviews.reopen(ENT4, ENT1),
        path=f"/v1/reviews/{PAIR}/reopen",
        sent=lambda body: _equals(body, {"sourceId": ENT4, "targetId": ENT1}),
        maps=lambda r: _equals(
            r, ReopenedReview(status="pending", source_id=ENT4, target_id=ENT1, reversed_merge=True)
        ),
    ),
}


def _body(operation: str) -> Any:
    return fixture(operation)["body"]


def _snake(name: str) -> str:
    if name == "$schema":
        return "schema"
    return "".join(f"_{c.lower()}" if c.isupper() else c for c in name)


def _without_none(value: Any, key: Callable[[str], str] = str) -> Any:
    if isinstance(value, list):
        return [_without_none(item, key) for item in value]
    if isinstance(value, dict):
        return {key(k): _without_none(v, key) for k, v in value.items() if v is not None}
    return value


def _skill_body(operation: str) -> Any:
    """A Skills fixture as the SDK names its fields, without its nulls."""
    return _without_none(_body(operation), _snake)


def _set(result: Any) -> Any:
    """The fields of a result that are not None."""
    return _without_none(dataclasses.asdict(result))


def _has_key(body: Any, key: str, expected: Any) -> None:
    assert body[key] == expected


def _has_keys(body: Any, **expected: Any) -> None:
    assert {key: body.get(key) for key in expected} == expected


def _equals(body: Any, expected: Any) -> None:
    assert body == expected


MAPPED = coverage("python")


def _params() -> list[Any]:
    return [
        pytest.param(
            name,
            marks=pytest.mark.xfail(
                strict=True, reason=f"expected to fail until {case.gap}"
            ),
        )
        if case.gap
        else name
        for name, case in CASES.items()
    ]


@pytest.fixture(scope="module")
def contract() -> Contract:
    return Contract.load()


def test_each_method_that_coverage_maps_for_python_has_a_contract_test() -> None:
    assert sorted(CASES) == sorted(MAPPED)


async def test_no_ontology_method_is_one_that_coverage_does_not_map_for_python() -> None:
    client = MemoryClient(endpoint=ENDPOINT, transport_mode="rest")
    try:
        methods = [n for n in dir(type(client.ontology)) if not n.startswith("_")]
    finally:
        await client.close()
    assert "get" in methods
    # A method that sends two operations has an entry for each, named after its operation.
    mapped = {name.split(" (")[0] for name in MAPPED}
    assert [m for m in methods if f"ontology.{m}" not in mapped] == []


@pytest.mark.parametrize("method", _params())
async def test_contract(method: str, contract: Contract) -> None:
    case = CASES[method]
    operation = MAPPED[method]
    stub = Stub(contract)
    client = MemoryClient(
        endpoint=ENDPOINT, api_key="nams_contract-test", transport_mode="rest"
    )
    try:
        with respx.mock(assert_all_called=False) as router:
            router.route().mock(side_effect=stub)
            result = await case.call(client)
    finally:
        await client.close()

    assert stub.requests, f"{method} sent no request"
    first = stub.requests[0]
    assert contract.operation_of(first) == operation
    for request in stub.requests:
        assert contract.validate_request(request) == [], (
            f"{request.method} {request.path}"
        )
    if case.sent:
        case.sent(first.body)
    if case.query:
        case.query(first.query)
    if case.path:
        assert first.path == case.path

    reply = fixture(operation)
    assert contract.validate_response(operation, reply["status"], reply["body"]) == []
    if case.maps:
        case.maps(result)


async def _called(call: Callable[[MemoryClient], Awaitable[Any]]) -> tuple[Any, Any]:
    stub = Stub(Contract.load())
    client = MemoryClient(
        endpoint=ENDPOINT, api_key="nams_contract-test", transport_mode="rest"
    )
    try:
        with respx.mock(assert_all_called=False) as router:
            router.route().mock(side_effect=stub)
            result = await call(client)
    finally:
        await client.close()
    return result, stub.requests


async def test_get_conversation_without_a_limit_is_not_truncated_below_the_default() -> None:
    conv, requests = await _called(lambda c: c.short_term.get_conversation(CONV))
    assert requests[0].query == {}
    assert conv.truncated is False


async def test_reviews_list_without_a_limit_is_not_truncated_below_the_default() -> None:
    page, requests = await _called(lambda c: c.reviews.list())
    assert requests[0].query == {}
    assert len(page.pairs) == 2
    assert page.truncated is False


@pytest.mark.parametrize(
    ("action", "options", "sent"),
    [
        ("merge_into", {"merge_into": ENT3}, {"mergeInto": ENT3}),
        ("skip", {"skip_reason": "Could be either"}, {"skipReason": "Could be either"}),
    ],
)
async def test_reviews_decide_sends_each_action_with_its_own_field(
    action: str, options: dict[str, str], sent: dict[str, str]
) -> None:
    _, requests = await _called(lambda c: c.reviews.decide(ENT4, ENT1, action, **options))
    assert requests[0].path == f"/v1/reviews/{PAIR}/decision"
    assert requests[0].body == {"sourceId": ENT4, "targetId": ENT1, "action": action, **sent}
    assert Contract.load().validate_request(requests[0]) == []


async def test_list_entities_sends_a_naive_datetime_with_no_offset() -> None:
    _, requests = await _called(
        lambda c: c.long_term.list_entities(
            from_=datetime(2026, 8, 1, 9, 0), to=datetime(2026, 8, 2)
        )
    )
    assert requests[0].query == {"from": "2026-08-01T09:00:00", "to": "2026-08-02T00:00:00"}
    assert Contract.load().validate_request(requests[0]) == []


async def test_get_entity_graph_reads_the_truncated_that_nams_sends() -> None:
    # Two nodes are below NAMS's default limit of 250, and NAMS says truncated.
    graph, requests = await _called(lambda c: c.long_term.get_entity_graph())
    assert requests[0].query == {}
    assert len(graph.nodes) == 2
    assert graph.truncated is True


async def test_list_conversations_without_a_limit_reads_one_page() -> None:
    page, requests = await _called(lambda c: c.short_term.list_conversations())
    assert len(requests) == 1
    assert requests[0].query == {}
    assert len(page.conversations) == 1


async def test_list_traces_without_a_limit_sends_none() -> None:
    page, requests = await _called(lambda c: c.reasoning.list_traces())
    assert len(requests) == 1
    assert requests[0].query == {}
    assert len(page.traces) == 1


async def test_search_messages_with_a_session_and_a_user_searches_through_messages_search() -> None:
    # The session's route takes no user; POST /v1/messages/search takes both.
    messages, requests = await _called(
        lambda c: c.short_term.search_messages(
            "hotels", session_id=CONV, limit=5, user_id="alice"
        )
    )
    contract = Contract.load()
    assert [contract.operation_of(r) for r in requests] == ["POST /v1/messages/search"]
    assert contract.validate_request(requests[0]) == []
    assert requests[0].body == {
        "query": "hotels",
        "limit": 5,
        "conversationId": CONV,
        "userId": "alice",
    }
    _has(messages[0], id=MSG1, conversation_id=CONV)


@pytest.mark.parametrize("minutes", [0, 4, 1441, 60.5, "60", True])
@pytest.mark.parametrize(
    ("call", "param"),
    [
        pytest.param(
            lambda c, minutes: c.auth.create_api_key(
                "ci", "admin", expires_in_minutes=minutes
            ),
            "expires_in_minutes",
            id="auth.create_api_key",
        ),
        pytest.param(
            lambda c, minutes: c.workspace.create(
                "travel", delete_after_minutes=minutes
            ),
            "delete_after_minutes",
            id="workspace.create",
        ),
    ],
)
async def test_minutes_that_nams_does_not_serve_are_refused_before_any_request(
    call: Callable[[MemoryClient, Any], Awaitable[Any]], param: str, minutes: Any
) -> None:
    client = MemoryClient(
        endpoint=ENDPOINT, api_key="nams_contract-test", transport_mode="rest"
    )
    try:
        with respx.mock(assert_all_called=False) as router:
            route = router.route()
            with pytest.raises(ValidationError, match=f"'{param}' from 5 to 1440"):
                await call(client, minutes)
            assert not route.called
    finally:
        await client.close()


@pytest.mark.parametrize(
    ("call", "body"),
    [
        pytest.param(
            lambda c: c.auth.create_api_key("ci", "admin", expires_in_minutes=5),
            {"label": "ci", "category": "admin", "expiresInMinutes": 5},
            id="auth.create_api_key, the shortest",
        ),
        pytest.param(
            lambda c: c.auth.create_api_key("ci", "admin", expires_in_minutes=1440),
            {"label": "ci", "category": "admin", "expiresInMinutes": 1440},
            id="auth.create_api_key, the longest",
        ),
        pytest.param(
            lambda c: c.auth.create_api_key("ci", "lifecycle"),
            {"label": "ci", "category": "lifecycle"},
            id="auth.create_api_key, none",
        ),
        pytest.param(
            lambda c: c.workspace.create("travel", delete_after_minutes=5),
            {"name": "travel", "deleteAfterMinutes": 5},
            id="workspace.create, the shortest",
        ),
        pytest.param(
            lambda c: c.workspace.create("travel", delete_after_minutes=1440),
            {"name": "travel", "deleteAfterMinutes": 1440},
            id="workspace.create, the longest",
        ),
        pytest.param(
            lambda c: c.workspace.create("travel"),
            {"name": "travel"},
            id="workspace.create, none",
        ),
    ],
)
async def test_minutes_are_sent_only_when_they_are_given(
    call: Callable[[MemoryClient], Awaitable[Any]], body: dict[str, Any]
) -> None:
    _, requests = await _called(call)
    assert requests[0].body == body
    assert Contract.load().validate_request(requests[0]) == []


@pytest.mark.parametrize("depth", [0, 4, 1.5])
async def test_get_related_entities_refuses_a_depth_that_nams_does_not_serve(
    depth: Any,
) -> None:
    with pytest.raises(ValidationError, match="'depth' from 1 to 3"):
        await _called(lambda c: c.long_term.get_related_entities(ENT1, depth=depth))


@pytest.mark.parametrize("depth", [0, 4, 1.5])
async def test_expand_graph_refuses_a_depth_that_nams_does_not_serve(depth: Any) -> None:
    with pytest.raises(ValidationError, match="'depth' from 1 to 3"):
        await _called(lambda c: c.long_term.expand_graph(ENT1, depth=depth))


async def test_expand_graph_sends_no_depth_when_none_is_given() -> None:
    _, requests = await _called(lambda c: c.long_term.expand_graph(ENT1))
    assert requests[0].body == {"nodeId": ENT1, "loadedIds": []}
    assert Contract.load().validate_request(requests[0]) == []


async def test_get_related_entities_sends_depth_1_when_none_is_given() -> None:
    _, requests = await _called(lambda c: c.long_term.get_related_entities(ENT1))
    assert requests[0].query == {"depth": "1"}
    assert Contract.load().validate_request(requests[0]) == []


async def test_get_related_entities_fails_with_the_404_of_nams() -> None:
    # NAMS answers 404 for an unknown entity, or one outside the user's memory.
    not_found = {"error": "entity not found"}
    contract = Contract.load()
    operation = "GET /v1/entities/{id}/related"
    assert contract.validate_response(operation, 404, not_found) == []
    client = MemoryClient(
        endpoint=ENDPOINT, api_key="nams_contract-test", transport_mode="rest"
    )
    try:
        with respx.mock(assert_all_called=False) as router:
            router.route().respond(404, json=not_found)
            with pytest.raises(TransportError) as raised:
                await client.long_term.get_related_entities(ENT1, user_id="alice")
    finally:
        await client.close()
    assert (raised.value.status_code, raised.value.code) == (404, "entity not found")


MERGE, PUT_ENTITY = "POST /v1/entities/{id}/merge", "PUT /v1/entities/{id}"


async def test_merge_duplicate_entities_merges_and_returns_the_entity_that_remains() -> None:
    contract = Contract.load()
    entity, requests = await _called(
        lambda c: c.long_term.merge_duplicate_entities(ENT2, ENT1)
    )
    assert [contract.operation_of(r) for r in requests] == [MERGE]
    assert requests[0].path == f"/v1/entities/{ENT2}/merge"
    assert requests[0].body == {"targetId": ENT1}
    assert contract.validate_request(requests[0]) == []
    _has(entity, id=ENT1, name="Alice", type="PERSON")


async def test_merge_duplicate_entities_names_the_entity_that_remains_with_a_put() -> None:
    contract = Contract.load()
    target = ENT3
    entity, requests = await _called(
        lambda c: c.long_term.merge_duplicate_entities(
            ENT2, target, canonical_name="Alice Smith"
        )
    )
    assert [contract.operation_of(r) for r in requests] == [MERGE, PUT_ENTITY]
    assert requests[0].body == {"targetId": target}
    # NAMS may resolve the target to its canonical entity: the PUT names that one.
    assert requests[1].path == f"/v1/entities/{ENT1}"
    assert requests[1].body == {"name": "Alice Smith"}
    for request in requests:
        assert contract.validate_request(request) == []
    _has(entity, id=ENT1, name="Alice Smith")


# The coverage manifest maps POST /v1/reasoning/steps to reasoning.record_step.
RECORD_STEP = "POST /v1/reasoning/steps"


async def test_add_step_sends_the_step_under_its_trace_and_reads_the_step() -> None:
    contract = Contract.load()
    step, requests = await _called(
        lambda c: c.reasoning.add_step(
            TRACE,
            thought="Look up hotels",
            action="search_hotels",
            observation="Found 3 hotels",
        )
    )
    assert [contract.operation_of(r) for r in requests] == [RECORD_STEP]
    assert contract.validate_request(requests[0]) == []
    assert requests[0].body == {
        "traceId": TRACE,
        "reasoning": "Look up hotels",
        "actionTaken": "search_hotels",
        "result": "Found 3 hotels",
    }
    _has(
        step,
        id=STEP,
        trace_id=TRACE,
        step_number=1,
        thought="Look up hotels",
        action="search_hotels",
        observation="Found 3 hotels",
        tool_calls=[],
    )


@pytest.mark.parametrize(
    ("missing", "step"),
    [
        ("thought", {"action": "search_hotels"}),
        ("thought", {"thought": "", "action": "search_hotels"}),
        ("action", {"thought": "Look up hotels"}),
        ("action", {"thought": "Look up hotels", "action": ""}),
    ],
)
async def test_add_step_refuses_a_step_with_no_thought_or_action_before_any_request(
    missing: str, step: dict[str, str]
) -> None:
    stub = Stub(Contract.load())
    client = MemoryClient(
        endpoint=ENDPOINT, api_key="nams_contract-test", transport_mode="rest"
    )
    try:
        with respx.mock(assert_all_called=False) as router:
            router.route().mock(side_effect=stub)
            with pytest.raises(ValidationError, match=missing):
                await client.reasoning.add_step(TRACE, **step)
    finally:
        await client.close()
    assert stub.requests == []


async def _refused(call: Callable[[MemoryClient], Awaitable[Any]], match: str) -> None:
    stub = Stub(Contract.load())
    client = MemoryClient(
        endpoint=ENDPOINT, api_key="nams_contract-test", transport_mode="rest"
    )
    try:
        with respx.mock(assert_all_called=False) as router:
            router.route().mock(side_effect=stub)
            with pytest.raises(ValidationError, match=match):
                await call(client)
    finally:
        await client.close()
    assert stub.requests == []


@pytest.mark.parametrize("confidence", [0, -0.5, 1.5])
async def test_add_relationship_refuses_a_confidence_outside_the_range_of_nams_before_any_request(
    confidence: float,
) -> None:
    await _refused(
        lambda c: c.long_term.add_relationship(ENT1, ENT2, "VISITED", confidence=confidence),
        "confidence must be above 0 and at most 1",
    )


@pytest.mark.parametrize("confidence", [0, -0.5, 1.5])
async def test_bulk_add_relationships_refuses_an_item_with_a_confidence_outside_the_range_of_nams(
    confidence: float,
) -> None:
    await _refused(
        lambda c: c.long_term.bulk_add_relationships(
            [
                NewRelationship(ENT1, ENT2, "VISITED", confidence=0.8),
                NewRelationship(ENT1, ENT3, "admires", confidence=confidence),
            ]
        ),
        "confidence must be above 0 and at most 1",
    )


async def test_a_confidence_of_1_and_one_just_above_0_are_sent() -> None:
    async def add_both(c: MemoryClient) -> None:
        await c.long_term.add_relationship(ENT1, ENT2, "VISITED", confidence=1)
        await c.long_term.bulk_add_relationships(
            [
                NewRelationship(ENT1, ENT2, "VISITED", confidence=1),
                NewRelationship(ENT1, ENT3, "admires", confidence=0.001),
            ]
        )

    _, requests = await _called(add_both)
    assert [r.body for r in requests] == [
        {"sourceId": ENT1, "targetId": ENT2, "relationshipType": "VISITED", "confidence": 1},
        {
            "relationships": [
                {"sourceId": ENT1, "targetId": ENT2, "relationshipType": "VISITED", "confidence": 1},
                {"sourceId": ENT1, "targetId": ENT3, "relationshipType": "admires", "confidence": 0.001},
            ]
        },
    ]
    contract = Contract.load()
    assert [e for r in requests for e in contract.validate_request(r)] == []


@pytest.mark.parametrize(
    "invitee",
    [{}, {"email": ""}, {"email": "ivy@example.com", "user_id": IVY}],
    ids=["neither", "an empty email", "both"],
)
async def test_invite_member_refuses_other_than_one_of_email_or_user_id_before_any_request(
    invitee: dict[str, str],
) -> None:
    await _refused(lambda c: c.workspace.invite_member("developer", **invitee), "user_id")


async def test_invite_member_invites_by_user_id() -> None:
    _, requests = await _called(lambda c: c.workspace.invite_member("viewer", user_id=IVY))
    assert requests[0].body == {"user_id": IVY, "role": "viewer"}
    assert Contract.load().validate_request(requests[0]) == []


async def test_switch_database_refuses_external_without_its_connection_before_any_request() -> None:
    await _refused(lambda c: c.workspace.switch_database("external"), "connection")


async def test_switch_database_to_managed_sends_no_connection() -> None:
    _, requests = await _called(lambda c: c.workspace.switch_database("managed"))
    assert requests[0].body == {"mode": "managed"}
    assert Contract.load().validate_request(requests[0]) == []


async def test_switch_database_reads_the_202_of_a_managed_database_that_is_still_starting() -> None:
    accepted = {
        "mode": "managed",
        "status": "provisioning",
        "retry": True,
        "message": "Switched to managed; the database is still starting. "
        "Call POST /v1/workspace/provision to continue.",
    }
    assert Contract.load().validate_response("PUT /v1/workspace/database", 202, accepted) == []
    client = MemoryClient(endpoint=ENDPOINT, api_key="nams_contract-test", transport_mode="rest")
    try:
        with respx.mock(assert_all_called=False) as router:
            router.put(f"{ENDPOINT}/workspace/database").respond(202, json=accepted)
            result = await client.workspace.switch_database("managed")
    finally:
        await client.close()
    _has(result, mode="managed", status="provisioning", reused=None, retry=True, message=accepted["message"])


async def test_provision_without_a_snapshot_sends_an_empty_body() -> None:
    _, requests = await _called(lambda c: c.workspace.provision())
    assert requests[0].body == {}
    assert Contract.load().validate_request(requests[0]) == []
