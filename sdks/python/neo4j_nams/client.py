"""MemoryClient root + sub-clients."""

from __future__ import annotations

import contextlib
import dataclasses
import hashlib
import math
import os
import re
from collections.abc import Sequence
from datetime import datetime, timezone
from typing import Any

from . import _parse as P
from .errors import TransportError, ValidationError
from .transport import BridgeTransport, RestTransport, TokenProvider, Transport
from .types import (
    AccessTokenPair,
    ActiveOntology,
    MigrationJob,
    Ontology,
    OntologyDiff,
    OntologyDocument,
    OntologyImportResult,
    OntologySummary,
    OntologyVersion,
    PendingType,
    TypeMapping,
    AgentStep,
    AgentStepExplanation,
    ApiKey,
    ApiKeyCategory,
    BulkEntitiesResult,
    BulkMessageInput,
    BulkRelationshipsResult,
    Conversation,
    ConversationContext,
    ConversationPage,
    ConversationPurge,
    ConversationTrace,
    CypherResult,
    DatabaseConfig,
    DatabaseConnectionInput,
    DatabaseConnectionTest,
    DatabaseMode,
    DatabaseSwitch,
    DeleteConversationResult,
    Entity,
    EntityFeedbackResult,
    EntityGraph,
    EntityHistory,
    EntityPage,
    EntitySort,
    EntityMergeResult,
    EntityProvenance,
    EntityResolution,
    ExpandedGraph,
    ExtractionStatus,
    Fact,
    InviteRole,
    MemberInvite,
    Message,
    NewEntity,
    NewRelationship,
    Preference,
    ProvisionResult,
    ReasoningStep,
    ReasoningTrace,
    Reflection,
    RelatedEntityList,
    RelationsConfig,
    Relationship,
    ReopenedReview,
    ResolutionConfig,
    ReviewAction,
    ReviewBand,
    ReviewDecision,
    ReviewListStatus,
    ReviewPage,
    ReviewStats,
    SessionInfo,
    SkillProcedureFormat,
    SortOrder,
    SkillReviewDecision,
    SkillScope,
    DeleteSkillResult,
    ExtractSubprocedureResult,
    GenerateSkillResult,
    PublishedSkills,
    PublishSkillResult,
    ReviewSkillResult,
    SkillCapabilities,
    SkillDetail,
    SkillDriftReport,
    SkillEditOp,
    SkillEditPreview,
    SkillGovernance,
    SkillProvenance,
    SkillRun,
    SkillRunStarted,
    SkillSummary,
    SkillVerification,
    StepMatch,
    ToolCall,
    ToolStats,
    TracePage,
    UserMemoryCounts,
    UserMemoryDeletion,
    Workspace,
    WorkspaceArchive,
    WorkspaceInvitation,
    WorkspaceMember,
)
from .types import Observation as Observation


_REST_ENDPOINT_RE = re.compile(r"/v\d+(?:/|$)")


def _user(method: str, user_id: str | None) -> str | None:
    # NAMS reads an empty user as none, which widens a read to every user's memory.
    if user_id is not None and not user_id.strip():
        raise ValidationError(f"{method}: user_id must not be blank")
    return user_id


def _time(method: str, name: str, value: datetime | None) -> str | None:
    # A naive datetime goes as written: NAMS reads a date-time with no offset in
    # the database's time zone.
    if value is None:
        return None
    if not isinstance(value, datetime):
        raise ValidationError(f"{method}: {name} must be a datetime")
    if value.utcoffset() is None:
        return value.isoformat()
    return value.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")


def _string_metadata(method: str, metadata: dict[str, str] | None) -> dict[str, str] | None:
    for key, value in (metadata or {}).items():
        if not isinstance(value, str):
            raise ValidationError(f'{method}: metadata "{key}" must be a string')
    return metadata


def _string_properties(
    method: str, properties: dict[str, str] | None
) -> dict[str, str] | None:
    # NAMS stores entity properties as strings.
    for key, value in (properties or {}).items():
        if not isinstance(value, str):
            raise ValidationError(f'{method}: property "{key}" must be a string')
    return properties


def _number_metrics(
    method: str, metrics: dict[str, float] | None
) -> dict[str, float] | None:
    # NAMS stores numbers only, and JSON has no NaN or Infinity; a bool is an
    # int in Python but true or false in JSON.
    for key, value in (metrics or {}).items():
        if (
            isinstance(value, bool)
            or not isinstance(value, (int, float))
            or not math.isfinite(value)
        ):
            raise ValidationError(f'{method}: metric "{key}" must be a finite number')
    return metrics


def _relationship_confidence(method: str, confidence: float | None) -> float | None:
    # NAMS refuses a confidence of 0 or below or above 1, and JSON has no NaN
    # or Infinity; a bool is an int in Python but true or false in JSON.
    if confidence is None:
        return None
    if (
        isinstance(confidence, bool)
        or not isinstance(confidence, (int, float))
        or not math.isfinite(confidence)
        or not 0 < confidence <= 1
    ):
        raise ValidationError(f"{method}: confidence must be above 0 and at most 1")
    return confidence


class _ShortTerm:
    def __init__(self, transport: Transport):
        self._t = transport

    async def add_message(
        self, session_id: str, role: str, content: str, *, metadata: dict[str, str] | None = None
    ) -> Message:
        d = await self._t.request(
            "add_message",
            {
                "session_id": session_id,
                "role": role,
                "content": content,
                "metadata": _string_metadata("add_message", metadata),
            },
        )
        return P.parse_message(d)  # type: ignore[return-value]

    async def get_conversation(self, session_id: str, *, limit: int | None = None) -> Conversation:
        """The conversation's messages, oldest first. NAMS returns only the newest
        ``limit`` messages (50 by default, 200 at most); over REST, ``truncated``
        tells that older ones may exist."""
        d = await self._t.request(
            "get_conversation",
            {
                "session_id": session_id,
                "limit": limit,
            },
        )
        return P.parse_conversation(d)  # type: ignore[return-value]

    async def search_messages(
        self,
        query: str,
        *,
        session_id: str | None = None,
        limit: int = 10,
        threshold: float | None = None,
        user_id: str | None = None,
    ) -> list[Message]:
        """Messages like ``query``. With ``user_id`` (REST only), only the
        conversations created with that user are searched."""
        d = await self._t.request(
            "search_messages",
            {
                "query": query,
                "session_id": session_id,
                "limit": limit,
                "threshold": threshold,
                "user_id": _user("search_messages", user_id),
            },
        )
        return [m for m in (P.parse_message(x) for x in d or []) if m]

    async def list_sessions(self, *, limit: int = 100) -> list[SessionInfo]:
        d = await self._t.request("list_sessions", {"limit": limit})
        return [P.parse_session_info(x) for x in d or []]

    async def delete_message(self, message_id: str) -> bool:
        d = await self._t.request("delete_message", {"message_id": message_id}) or {}
        return bool(d.get("deleted", False))

    async def clear_session(self, session_id: str) -> None:
        await self._t.request("clear_session", {"session_id": session_id})

    # ---- Volume 5 / hosted-native -----------------------------------------

    async def create_conversation(
        self, *, user_id: str, metadata: dict[str, str] | None = None
    ) -> Conversation:
        d = await self._t.request(
            "create_conversation",
            {
                "user_id": user_id,
                "metadata": _string_metadata("create_conversation", metadata),
            },
        )
        return P.parse_conversation(d)  # type: ignore[return-value]

    async def list_conversations(
        self, *, limit: int | None = None, cursor: str | None = None, user_id: str | None = None
    ) -> ConversationPage:
        """One page of conversations, newest first: 50 by default, 200 at most.
        Pass the page's ``next_cursor`` as ``cursor`` (REST only) to read the
        next one. With ``user_id`` (REST only), only the conversations created
        with that user."""
        d = await self._t.request(
            "list_conversations",
            {
                "limit": limit,
                "cursor": cursor,
                "user_id": _user("list_conversations", user_id),
            },
        )
        return P.parse_conversation_page(d)

    async def get_conversation_metadata(self, conversation_id: str) -> Conversation:
        d = await self._t.request("get_conversation_metadata", {"conversation_id": conversation_id})
        return P.parse_conversation(d)  # type: ignore[return-value]

    async def delete_conversation(
        self, conversation_id: str, *, purge: ConversationPurge | None = None
    ) -> DeleteConversationResult:
        """Delete a conversation and all its messages. The entities extracted
        from it stay unless ``purge="extracted"`` asks for their removal; only
        the delete that removes the conversation can purge. The purge is
        REST-only."""
        d = await self._t.request(
            "delete_conversation", {"conversation_id": conversation_id, "purge": purge}
        )
        return P.parse_delete_conversation(d)

    async def get_extraction_status(self, conversation_id: str) -> ExtractionStatus:
        """Where entity extraction stands for each of the conversation's
        messages, oldest first. A conversation that does not exist has no
        messages. REST-only: the bridge transport raises NotSupportedError."""
        d = await self._t.request("get_extraction_status", {"conversation_id": conversation_id})
        return P.parse_extraction_status(d)

    async def get_context(self, conversation_id: str) -> ConversationContext:
        d = await self._t.request("get_context", {"conversation_id": conversation_id})
        return P.parse_context(d or {})

    async def bulk_add_messages(
        self, conversation_id: str, messages: list[BulkMessageInput | dict[str, Any]]
    ) -> list[Message]:
        if len(messages) > 100:
            raise ValidationError("bulk_add_messages accepts max 100 messages")
        payload = [
            (
                m
                if isinstance(m, dict)
                else {
                    "role": m.role,
                    "content": m.content,
                    **({"metadata": m.metadata} if m.metadata else {}),
                }
            )
            for m in messages
        ]
        for m in payload:
            _string_metadata("bulk_add_messages", m.get("metadata"))
        d = await self._t.request(
            "bulk_add_messages",
            {
                "conversation_id": conversation_id,
                "messages": payload,
            },
        )
        return [m for m in (P.parse_message(x) for x in d or []) if m]

    async def get_observations(
        self, conversation_id: str, *, limit: int | None = None
    ) -> list[Observation]:
        d = await self._t.request(
            "get_observations",
            {
                "conversation_id": conversation_id,
                "limit": limit,
            },
        )
        return [P.parse_observation(x) for x in d or []]

    async def get_reflections(self, conversation_id: str) -> list[Reflection]:
        d = await self._t.request("get_reflections", {"conversation_id": conversation_id})
        return [P.parse_reflection(x) for x in d or []]


class _LongTerm:
    def __init__(self, transport: Transport):
        self._t = transport

    async def add_entity(
        self,
        name: str,
        entity_type: str,
        *,
        description: str | None = None,
        properties: dict[str, str] | None = None,
        user_id: str | None = None,
    ) -> Entity:
        """Create an entity. When NAMS merges the name onto an existing entity,
        return that entity, read with ``get_entity``, with ``resolution`` set;
        when that entity is gone, the name and type sent, under its id.

        ``properties`` (REST only) are the entity's typed property values,
        with their keys as written: strings only, and the active ontology's
        required properties must be there. With ``user_id`` (REST only), the
        entity belongs to that user's memory and resolves only against it;
        without, it is shared."""
        d = await self._t.request(
            "add_entity",
            {
                "name": name,
                "entity_type": entity_type,
                "type": entity_type,
                "description": description,
                "properties": _string_properties("add_entity", properties),
                "user_id": _user("add_entity", user_id),
            },
        )
        if not isinstance(d, dict) or d.get("resolution") != "merged":
            return P.parse_entity(d)  # type: ignore[return-value]
        resolution = EntityResolution(
            outcome="merged",
            merged_into=d.get("merged_into") or d["id"],
            confidence=d.get("confidence"),
        )
        try:
            entity = await self.get_entity(resolution.merged_into, user_id=user_id)
        except TransportError as e:
            if e.status_code != 404:
                raise
            entity = Entity(
                id=resolution.merged_into, name=name, type=entity_type, user_id=user_id
            )
        entity.resolution = resolution
        return entity

    async def add_preference(
        self, category: str, preference: str, *, context: str | None = None
    ) -> Preference:
        d = await self._t.request(
            "add_preference",
            {
                "category": category,
                "preference": preference,
                "context": context,
            },
        )
        return P.parse_preference(d)

    async def add_fact(self, subject: str, predicate: str, obj: str) -> Fact:
        d = await self._t.request(
            "add_fact",
            {
                "subject": subject,
                "predicate": predicate,
                "obj": obj,
            },
        )
        return P.parse_fact(d)

    async def search_entities(
        self, query: str, *, limit: int = 10, type: str | None = None, user_id: str | None = None
    ) -> list[Entity]:
        """Entities like ``query``. ``type`` (REST only) keeps the matches of
        that type. With ``user_id`` (REST only), only that user's entities, so
        shared ones are left out; without, every user's and the shared ones."""
        d = await self._t.request(
            "search_entities",
            {
                "query": query,
                "limit": limit,
                "type": type,
                "user_id": _user("search_entities", user_id),
            },
        )
        return [e for e in (P.parse_entity(x) for x in d or []) if e]

    async def search_preferences(
        self, query: str, *, category: str | None = None, limit: int = 10
    ) -> list[Preference]:
        d = await self._t.request(
            "search_preferences",
            {
                "query": query,
                "category": category,
                "limit": limit,
            },
        )
        return [P.parse_preference(x) for x in d or []]

    async def get_entity_by_name(
        self, name: str, *, type: str | None = None, user_id: str | None = None
    ) -> Entity | None:
        """The entity that best matches ``name``, or None when none does.

        On REST the match follows NAMS's resolver: case, punctuation and
        corporate suffixes are ignored, aliases count, and one name can match
        entities of several types. ``type`` keeps the matches of that type,
        and ``user_id`` those of that user's memory; both are REST only.
        """
        d = await self._t.request(
            "get_entity_by_name",
            {"name": name, "type": type, "user_id": _user("get_entity_by_name", user_id)},
        )
        return P.parse_entity(d) if d else None

    async def get_related_entities(
        self,
        entity_id: str,
        *,
        relationship_type: str | None = None,
        depth: int = 1,
        limit: int | None = None,
        user_id: str | None = None,
    ) -> RelatedEntityList:
        """The entities that relationships between entities reach from
        ``entity_id``, in both directions, up to ``depth`` hops. The hosted
        service returns them nearest first, each with its ``hops``, at most
        ``limit`` of them (50 by default, 200 at most), and sets ``truncated``
        when it reached more. The REST transport refuses a ``depth`` outside 1
        to 3 with ``ValidationError``. NAMS normalizes ``relationship_type`` as
        ``add_relationship`` does. With ``user_id`` (REST only), only that
        user's memory: an entity outside it fails with NAMS's 404. ``limit``
        is REST only."""
        d = await self._t.request(
            "get_related_entities",
            {
                "entity_id": entity_id,
                "relationship_type": relationship_type,
                "depth": depth,
                "limit": limit,
                "user_id": _user("get_related_entities", user_id),
            },
        )
        return P.parse_related_entity_list(d)

    async def add_relationship(
        self,
        source_id: str,
        target_id: str,
        relationship_type: str,
        *,
        confidence: float | None = None,
        properties: dict[str, Any] | None = None,
        user_id: str | None = None,
    ) -> Relationship:
        """Relate two entities. ``confidence`` (REST only) is from above 0 to
        1, and NAMS takes 1 when it is None; one of 0 or below or above 1, NaN
        or an infinity raises ``ValidationError`` before any request. With
        ``user_id`` (REST only), both must belong to that user's memory;
        without, both to one user's, or both shared."""
        d = await self._t.request(
            "add_relationship",
            {
                "source_id": source_id,
                "target_id": target_id,
                "relationship_type": relationship_type,
                "confidence": _relationship_confidence("add_relationship", confidence),
                "properties": properties,
                "user_id": _user("add_relationship", user_id),
            },
        )
        return P.parse_relationship(d)

    async def bulk_add_entities(self, entities: Sequence[NewEntity]) -> BulkEntitiesResult:
        """Create entities in one request, in order: each one is resolved
        against those before it, so a duplicate in the list merges. An entity
        that NAMS does not write has an ``error`` in its outcome, and the
        others are written. NAMS takes at most 100 entities per call, and
        refuses a longer or empty list with ``BadRequestError``. REST only."""
        d = await self._t.request(
            "bulk_add_entities",
            {
                "entities": [
                    {
                        "name": e.name,
                        "type": e.type,
                        "description": e.description,
                        "properties": _string_properties("bulk_add_entities", e.properties),
                        "user_id": _user("bulk_add_entities", e.user_id),
                    }
                    for e in entities
                ]
            },
        )
        return P.parse_bulk_entities(d)

    async def bulk_add_relationships(
        self, relationships: Sequence[NewRelationship]
    ) -> BulkRelationshipsResult:
        """Create relationships in one request. A relationship that NAMS does
        not write has an ``error`` in its outcome, and the others are written.
        NAMS takes at most 100 relationships per call, and refuses a longer or
        empty list with ``BadRequestError``. A confidence that
        ``add_relationship`` refuses raises ``ValidationError`` for the whole
        call, before any request. REST only."""
        d = await self._t.request(
            "bulk_add_relationships",
            {
                "relationships": [
                    {
                        "source_id": r.source_id,
                        "target_id": r.target_id,
                        "relationship_type": r.relationship_type,
                        "confidence": _relationship_confidence(
                            "bulk_add_relationships", r.confidence
                        ),
                        "properties": r.properties,
                        "user_id": _user("bulk_add_relationships", r.user_id),
                    }
                    for r in relationships
                ]
            },
        )
        return P.parse_bulk_relationships(d)

    async def expand_graph(
        self,
        node_id: str,
        *,
        loaded_ids: Sequence[str] = (),
        depth: int | None = None,
        user_id: str | None = None,
    ) -> ExpandedGraph:
        """The neighbourhood of a node of any memory label, up to ``depth``
        hops (1 to 3, NAMS's default 1): its new neighbours and the
        relationships among them, the node and ``loaded_ids``. Pass the ids
        already shown as ``loaded_ids`` to read only what is new. NAMS returns
        200 new neighbours at most, and takes 1000 ``loaded_ids`` at most.
        With ``user_id``, only that user's memory. REST only."""
        d = await self._t.request(
            "expand_graph",
            {
                "node_id": node_id,
                "loaded_ids": list(loaded_ids),
                "depth": depth,
                "user_id": _user("expand_graph", user_id),
            },
        )
        return P.parse_expanded_graph(d)

    async def merge_duplicate_entities(
        self, source_id: str, target_id: str, *, canonical_name: str | None = None
    ) -> Entity:
        """Merge ``source_id`` into ``target_id``, and return the entity that remains.

        On the REST transport this is two requests when ``canonical_name`` is
        given: the merge, then a PUT that names the entity that remains. NAMS
        may resolve the target to its canonical entity, which is then the
        entity that remains and gets the name. When the PUT fails, the merge has
        happened, and the call raises the error of the PUT."""
        d = await self._t.request(
            "merge_duplicate_entities",
            {
                "source_id": source_id,
                "target_id": target_id,
                "canonical_name": canonical_name,
            },
        )
        return P.parse_entity(d)  # type: ignore[return-value]

    # ---- Volume 5 / hosted-native -----------------------------------------

    async def list_entities(
        self,
        *,
        type: str | None = None,
        limit: int | None = None,
        user_id: str | None = None,
        sort: EntitySort | None = None,
        order: SortOrder | None = None,
        cursor: str | None = None,
        from_: datetime | None = None,
        to: datetime | None = None,
    ) -> EntityPage:
        """One page of entities, most recently updated first unless ``sort`` and
        ``order`` say otherwise, leaving out those merged into another. NAMS
        returns at most ``limit`` of them (50 by default, 200 at most); pass the
        page's ``next_cursor`` as ``cursor`` to read the next one, with the same
        sort, order and filters. NAMS lists only the entities that have a value
        for ``sort``. ``from_`` and ``to`` keep the entities created at or
        after, and at or before, them; an aware datetime is sent in UTC, and a
        naive one as written, which NAMS reads in the database's time zone.
        With ``user_id``, only that user's entities, so shared ones are left
        out. All but ``type`` and ``limit`` are REST only: the bridge raises
        ``NotSupportedError`` for any of them before any request."""
        d = await self._t.request(
            "list_entities",
            {
                "type": type,
                "limit": limit,
                "user_id": _user("list_entities", user_id),
                "sort": sort,
                "order": order,
                "cursor": cursor,
                "from_": _time("list_entities", "from_", from_),
                "to": _time("list_entities", "to", to),
            },
        )
        return P.parse_entity_page(d)

    async def get_entity(self, entity_id: str, *, user_id: str | None = None) -> Entity:
        """One entity with its relationships. With ``user_id`` (REST only), an
        entity outside that user's memory is not found."""
        d = await self._t.request(
            "get_entity", {"entity_id": entity_id, "user_id": _user("get_entity", user_id)}
        )
        return P.parse_entity(d)  # type: ignore[return-value]

    async def update_entity(
        self, entity_id: str, *, name: str | None = None, description: str | None = None
    ) -> Entity:
        """Update an entity's name or description, and return it as it is after
        the update."""
        d = await self._t.request(
            "update_entity",
            {
                "entity_id": entity_id,
                "name": name,
                "description": description,
            },
        )
        return P.parse_entity(d)  # type: ignore[return-value]

    async def delete_entity(self, entity_id: str) -> None:
        await self._t.request("delete_entity", {"entity_id": entity_id})

    async def set_entity_feedback(
        self, entity_id: str, *, user_score: float, confirmed: bool
    ) -> EntityFeedbackResult:
        d = await self._t.request(
            "set_entity_feedback",
            {
                "entity_id": entity_id,
                "user_score": user_score,
                "confirmed": confirmed,
            },
        )
        return P.parse_feedback(d or {})

    async def get_entity_history(
        self, entity_id: str, *, user_id: str | None = None
    ) -> EntityHistory:
        """The messages that mention the entity. With ``user_id`` (REST only),
        an entity outside that user's memory has none, and only that user's
        conversations are read."""
        d = (
            await self._t.request(
                "get_entity_history",
                {"entity_id": entity_id, "user_id": _user("get_entity_history", user_id)},
            )
            or {}
        )
        return P.parse_entity_history(d)

    async def merge_entities(self, source_id: str, target_id: str) -> EntityMergeResult:
        d = (
            await self._t.request(
                "merge_entities",
                {
                    "source_id": source_id,
                    "target_id": target_id,
                },
            )
            or {}
        )
        return P.parse_merge(d)

    async def get_entity_graph(
        self,
        *,
        limit: int | None = None,
        user_id: str | None = None,
        type: str | None = None,
        from_: datetime | None = None,
        to: datetime | None = None,
    ) -> EntityGraph:
        """The entities and their edges. NAMS returns at most ``limit`` nodes
        (250 by default, 1000 at most), the most recently updated, and
        ``truncated`` tells that there may be more. With ``user_id``, only that
        user's entities and the relationships among them. ``type`` keeps the
        entities of one type, compared without regard to case, and
        ``"__other__"`` those whose type the active ontology does not declare;
        ``from_`` and ``to`` are read as in ``list_entities``. Every option is
        REST only: the bridge raises ``NotSupportedError`` for any of them
        before any request."""
        params: dict[str, Any] = {} if limit is None else {"limit": limit}
        if user_id is not None:
            params["user_id"] = _user("get_entity_graph", user_id)
        for name, value in (
            ("type", type),
            ("from_", _time("get_entity_graph", "from_", from_)),
            ("to", _time("get_entity_graph", "to", to)),
        ):
            if value is not None:
                params[name] = value
        d = await self._t.request("get_entity_graph", params) or {}
        return P.parse_graph(d)

    async def count_entities(self, *, user_id: str | None = None) -> int:
        """The number of entities, leaving out those merged into another. With
        ``user_id``, only that user's. REST only: the bridge raises
        ``NotSupportedError`` before any request."""
        d = await self._t.request(
            "count_entities", {"user_id": _user("count_entities", user_id)}
        )
        return int(d["count"])


class _Reasoning:
    def __init__(self, transport: Transport):
        self._t = transport

    async def start_trace(
        self,
        session_id: str,
        task: str,
        *,
        metadata: dict[str, str] | None = None,
        triggered_by_message_id: str | None = None,
    ) -> ReasoningTrace:
        """Start a trace for a task in a session. ``metadata`` (strings only)
        and ``triggered_by_message_id`` are REST only: the bridge raises
        ``NotSupportedError`` for either before any request."""
        d = await self._t.request(
            "start_trace",
            {
                "session_id": session_id,
                "task": task,
                "metadata": _string_metadata("start_trace", metadata),
                "triggered_by_message_id": triggered_by_message_id,
            },
        )
        return P.parse_trace(d)  # type: ignore[return-value]

    async def add_step(
        self,
        trace_id: str,
        *,
        thought: str | None = None,
        action: str | None = None,
        observation: str | None = None,
    ) -> ReasoningStep:
        """Add the next step of a trace. On REST, NAMS requires ``thought`` and
        ``action``: a step without either, or with either empty, raises
        ``ValidationError`` before any request."""
        d = await self._t.request(
            "add_step",
            {
                "trace_id": trace_id,
                "thought": thought,
                "action": action,
                "observation": observation,
            },
        )
        return P.parse_step(d or {})

    async def record_tool_call(
        self,
        step_id: str,
        tool_name: str,
        arguments: dict[str, Any],
        *,
        result: Any = None,
        status: str = "success",
        duration_ms: int | None = None,
        error: str | None = None,
        message_id: str | None = None,
        touched_entity_ids: list[str] | None = None,
    ) -> ToolCall:
        """Record a tool call of a step. ``message_id``, the message that
        triggered the call, and ``touched_entity_ids``, the entities it
        touched, are REST only: the bridge raises ``NotSupportedError`` for
        either before any request."""
        d = await self._t.request(
            "record_tool_call",
            {
                "step_id": step_id,
                "tool_name": tool_name,
                "arguments": arguments,
                "result": result,
                "status": status,
                "duration_ms": duration_ms,
                "error": error,
                "message_id": message_id,
                "touched_entity_ids": touched_entity_ids,
            },
        )
        return P.parse_tool_call(d or {})

    async def complete_trace(
        self,
        trace_id: str,
        *,
        outcome: str | None = None,
        success: bool | None = None,
        error_kind: str | None = None,
        metrics: dict[str, float] | None = None,
        related_entity_ids: list[str] | None = None,
    ) -> ReasoningTrace:
        """Complete a trace. ``error_kind``, an indexable error category,
        ``metrics`` (finite numbers only) and ``related_entity_ids``, recorded
        from the trace's last step, are REST only: the bridge raises
        ``NotSupportedError`` for any of them before any request."""
        d = await self._t.request(
            "complete_trace",
            {
                "trace_id": trace_id,
                "outcome": outcome,
                "success": success,
                "error_kind": error_kind,
                "metrics": _number_metrics("complete_trace", metrics),
                "related_entity_ids": related_entity_ids,
            },
        )
        return P.parse_trace(d)  # type: ignore[return-value]

    async def get_trace_with_steps(self, trace_id: str) -> ReasoningTrace | None:
        d = await self._t.request("get_trace_with_steps", {"trace_id": trace_id})
        return P.parse_trace(d) if d else None

    async def list_traces(
        self,
        *,
        session_id: str | None = None,
        limit: int | None = None,
        offset: int | None = None,
        user_id: str | None = None,
    ) -> TracePage:
        """One page of traces, newest first, each with its steps and their tool
        calls. On REST NAMS sends no tool output, which ``get_trace_with_steps``
        reads; it returns ``limit`` traces (20 by default, 100 at most) from
        ``offset`` (REST only) and has no cursor: read the next page from
        ``offset`` plus the traces read while ``has_more`` is true. With
        ``user_id`` (REST only), only the traces of that user's
        conversations."""
        d = await self._t.request(
            "list_traces",
            {
                "session_id": session_id,
                "limit": limit,
                "offset": offset,
                "user_id": _user("list_traces", user_id),
            },
        )
        return P.parse_trace_page(d)

    async def get_tool_stats(self, tool_name: str | None = None) -> list[ToolStats]:
        d = await self._t.request("get_tool_stats", {"tool_name": tool_name})
        return [P.parse_tool_stats(x) for x in d or []]

    async def get_similar_traces(
        self,
        task: str,
        *,
        limit: int = 5,
        success_only: bool = True,
        min_score: float | None = None,
        session_id: str | None = None,
        user_id: str | None = None,
    ) -> list[ReasoningTrace]:
        """Traces for tasks like this one. ``min_score`` drops vector hits
        below it, 0 to 1, and ``session_id`` keeps one session's traces; both
        are REST only: the bridge raises ``NotSupportedError`` for either
        before any request. With ``user_id`` (REST only), only the traces of
        that user's conversations."""
        d = await self._t.request(
            "get_similar_traces",
            {
                "task": task,
                "limit": limit,
                "success_only": success_only,
                "min_score": min_score,
                "session_id": session_id,
                "user_id": _user("get_similar_traces", user_id),
            },
        )
        return [t for t in (P.parse_trace(x) for x in d or []) if t]

    async def search_steps(
        self,
        query: str,
        *,
        limit: int | None = None,
        success_only: bool | None = None,
        min_score: float | None = None,
        user_id: str | None = None,
    ) -> list[StepMatch]:
        """Steps like the query, each with its score and its trace's task,
        outcome and success. NAMS ranks the steps by similarity when its
        embedding service answers, and otherwise matches the text of their
        thought, action and observation. ``limit`` is 1 to 50 (NAMS's default
        is 10), ``success_only`` leaves out a step recorded without a trace,
        ``min_score`` drops vector hits below it, and ``user_id`` keeps only
        the steps of that user's conversations. REST only."""
        d = await self._t.request(
            "search_steps",
            {
                "query": query,
                "limit": limit,
                "success_only": success_only,
                "min_score": min_score,
                "user_id": _user("search_steps", user_id),
            },
        )
        return [P.parse_step_match(x) for x in d or []]

    async def link_trace_to_message(self, trace_id: str, message_id: str) -> None:
        """Record the message that started a trace, for a trace started before
        it was known. REST only."""
        await self._t.request(
            "link_trace_to_message", {"trace_id": trace_id, "message_id": message_id}
        )

    # ---- Volume 5 / hosted-native -----------------------------------------

    async def record_step(
        self,
        *,
        conversation_id: str,
        reasoning: str,
        action_taken: str,
        result: str | None = None,
        trace_id: str | None = None,
        metadata: dict[str, str] | None = None,
    ) -> AgentStep:
        """Record a step of a conversation. ``trace_id`` records it as that
        trace's next step, and ``metadata`` holds strings only; both are REST
        only: the bridge raises ``NotSupportedError`` for either before any
        request."""
        d = await self._t.request(
            "record_step",
            {
                "conversation_id": conversation_id,
                "trace_id": trace_id,
                "reasoning": reasoning,
                "action_taken": action_taken,
                "result": result,
                "metadata": _string_metadata("record_step", metadata),
            },
        )
        return P.parse_agent_step(d or {})

    async def list_steps(self, conversation_id: str) -> list[AgentStep]:
        d = await self._t.request("list_steps", {"conversation_id": conversation_id})
        return [P.parse_agent_step(x) for x in d or []]

    async def explain_step(self, step_id: str) -> AgentStepExplanation:
        d = await self._t.request("explain_step", {"step_id": step_id}) or {}
        return P.parse_agent_step_explanation(d)

    async def get_trace_by_conversation(self, conversation_id: str) -> ConversationTrace:
        d = (
            await self._t.request(
                "get_trace_by_conversation",
                {
                    "conversation_id": conversation_id,
                },
            )
            or {}
        )
        return P.parse_conversation_trace(d)

    async def get_entity_provenance(self, entity_id: str) -> EntityProvenance:
        d = await self._t.request("get_entity_provenance", {"entity_id": entity_id}) or {}
        return P.parse_provenance(d)


class _Query:
    def __init__(self, transport: Transport):
        self._t = transport

    async def cypher(
        self, cypher: str, params: dict[str, Any] | None = None, *, offset: int | None = None
    ) -> CypherResult:
        """One page of up to 1000 rows from ``offset`` (default 0; REST only).
        NAMS re-runs the statement for each page, so add ORDER BY for a stable
        order; read the next page from ``next_offset`` while ``has_more`` is
        true."""
        request: dict[str, Any] = {"cypher": cypher, "params": params or {}}
        if offset is not None:
            request["offset"] = offset
        d = await self._t.request("cypher_query", request) or {}
        return P.parse_cypher(d)


class _Auth:
    """API-key management and token refresh. REST only: the bridge transport
    raises :class:`NotSupportedError`.

    NAMS decides which credential may call each key method, and refuses another
    with 403 (:class:`ForbiddenError`). A user token may call them all; a
    Workspace API key or an MCP OAuth token, none.
    """

    def __init__(self, transport: Transport):
        self._t = transport

    async def list_api_keys(self) -> list[ApiKey]:
        """The caller's API keys, of every workspace, without their plaintext.

        Needs a user token or an Admin API key.
        """
        d = await self._t.request("list_api_keys", {})
        return [P.parse_api_key(x) for x in d or []]

    async def create_api_key(
        self,
        label: str,
        category: ApiKeyCategory,
        *,
        workspace_id: str | None = None,
        allow_provision: bool | None = None,
        expires_in_minutes: int | None = None,
    ) -> ApiKey:
        """Create an API key; NAMS sets its scopes from ``category``.

        A workspace key needs ``workspace_id``; NAMS refuses ``workspace_id``
        and ``allow_provision`` for another key. ``allow_provision`` lets a
        workspace key provision its workspace's managed database.
        ``expires_in_minutes`` is the key's lifetime, from 5 to 1440; another
        value raises :class:`ValidationError`, and a key without one lives 90
        days. The result has the plaintext, which ``list_api_keys`` leaves out.

        Needs a user token, or an Admin API key that does not expire before
        the new key: for a later expiry NAMS answers 400
        ``invalid_expires_in_minutes`` (:class:`BadRequestError`). A Lifecycle
        API key creates only workspace keys, for workspaces that it created.
        """
        d = await self._t.request(
            "create_api_key",
            {
                "label": label,
                "category": category,
                "workspace_id": workspace_id,
                "allow_provision": allow_provision,
                "expires_in_minutes": expires_in_minutes,
            },
        )
        return P.parse_api_key(d or {})

    async def revoke_api_key(self, key_id: str) -> None:
        """Revoke an API key. Needs a user token or an Admin API key."""
        await self._t.request("revoke_api_key", {"key_id": key_id})

    async def rotate_api_key(self, key_id: str) -> ApiKey:
        """Mint a replacement with the key's label, scopes and lifetime, which
        starts again, and revoke the key.

        Needs a user token: no API key can rotate a key, itself included.
        """
        d = await self._t.request("rotate_api_key", {"key_id": key_id})
        return P.parse_api_key(d or {})

    async def reveal_api_key(self, key_id: str) -> ApiKey:
        """The plaintext of a stored API key.

        Needs a user token, or an Admin API key that reveals itself.
        """
        d = await self._t.request("reveal_api_key", {"key_id": key_id})
        return P.parse_api_key(d or {})

    async def refresh_access_token(self, refresh_token: str) -> AccessTokenPair:
        """Exchange a refresh token for a fresh access/refresh pair.

        A refresh token that NAMS refuses, such as one from an MCP OAuth grant,
        raises :class:`AuthenticationError`.
        """
        d = await self._t.request("refresh_access_token", {"refresh_token": refresh_token})
        return P.parse_token_pair(d or {})


class _Skills:
    """Skills that NAMS distills from a workspace's memory, each grounded in
    the reasoning, messages and entities it came from, and served as an
    agentskills.io ``SKILL.md`` package once a person approves and publishes
    it. REST only: the bridge transport raises :class:`NotSupportedError`.

    Each result has the fields that the pinned spec declares; a field that
    NAMS sends as null is None.
    """

    def __init__(self, transport: Transport):
        self._t = transport

    async def get_capabilities(self) -> SkillCapabilities:
        """The skill features that this NAMS enables and the publish
        thresholds. A call to a feature that is off fails with HTTP 501."""
        return P.parse_skill_capabilities(
            await self._t.request("get_skill_capabilities", {}) or {}
        )

    async def generate(
        self,
        scope: SkillScope,
        *,
        name_hint: str | None = None,
        skill_id: str | None = None,
        procedure_format: SkillProcedureFormat | None = None,
    ) -> GenerateSkillResult:
        """Start distilling a skill from ``scope``. NAMS answers at once with
        the ``run_id`` to follow with :meth:`get_run`. The same scope and skill
        sent again within two minutes, while that run is in flight, return
        that run with ``deduplicated``.

        ``skill_id`` distills a new version of that skill, and
        ``procedure_format`` overrides the procedure format of this run.
        """
        d = await self._t.request(
            "generate_skill",
            {
                "scope": {
                    "type": scope.type,
                    "user_id": scope.user_id,
                    "conversation_ids": scope.conversation_ids,
                    "trace_ids": scope.trace_ids,
                    "entity_id": scope.entity_id,
                    "ontology_class": scope.ontology_class,
                    "from": scope.from_,
                    "to": scope.to,
                    "focus_entity_ids": scope.focus_entity_ids,
                },
                "name_hint": name_hint,
                "skill_id": skill_id,
                "procedure_format": procedure_format,
            },
        )
        return P.parse_generate_skill_result(d or {})

    async def get_run(self, run_id: str) -> SkillRun:
        """A distillation run: its ``status`` (``queued``, then the stage it is
        in, then ``succeeded`` or ``failed``), its ``progress``, and once it
        succeeds its scores and the skill and version it made."""
        return P.parse_skill_run(await self._t.request("get_skill_run", {"run_id": run_id}) or {})

    async def list(self) -> list[SkillSummary]:
        """The workspace's skills, each with a summary of its latest version,
        the most recently updated first."""
        items = await self._t.request("list_skills", {}) or []
        return [P.parse_skill_summary(item) for item in items]

    async def get(self, skill_id: str) -> SkillDetail:
        """A skill, with the ``SKILL.md`` of its served version, its versions,
        and the steps of its served version."""
        return P.parse_skill_detail(
            await self._t.request("get_skill", {"skill_id": skill_id}) or {}
        )

    async def review(
        self, skill_id: str, decision: SkillReviewDecision, *, feedback: str | None = None
    ) -> ReviewSkillResult:
        """Approve or reject the latest version of a skill, which must be
        pending review: a second decision fails with HTTP 409. An approved
        version can be published; a rejected skill returns to draft."""
        d = await self._t.request(
            "review_skill",
            {"skill_id": skill_id, "decision": decision, "feedback": feedback},
        )
        return P.parse_review_skill_result(d or {})

    async def publish(self, skill_id: str) -> PublishSkillResult:
        """Publish the latest version of a skill, which must be approved, as
        must every skill that it calls (HTTP 409 otherwise). NAMS signs it when
        it has an attestation key."""
        d = await self._t.request("publish_skill", {"skill_id": skill_id})
        return P.parse_publish_skill_result(d or {})

    async def delete(self, skill_id: str) -> DeleteSkillResult:
        """Delete a skill with all its versions; the memory it came from stays.
        NAMS refuses with HTTP 409 while another skill calls it or a run for it
        is in flight."""
        d = await self._t.request("delete_skill", {"skill_id": skill_id})
        return P.parse_delete_skill_result(d or {})

    async def list_published(self) -> PublishedSkills:
        """The workspace's published skills as an agentskills.io discovery
        manifest: each with its served version, digest, whether it is
        attested, and its download path."""
        d = await self._t.request("list_published_skills", {})
        return P.parse_published_skills(d or {})

    async def download(self, skill_id: str, *, version: str | None = None) -> bytes:
        """The skill's package as zip bytes: ``SKILL.md``, ``references/*.md``
        and ``provenance.json``, and ``attestation.jws`` when the version was
        signed. Without ``version``, the served version: the published one,
        else the latest."""
        return await self._t.request(
            "download_skill", {"skill_id": skill_id, "version": version}
        ) or b""

    async def verify(self, skill_id: str, *, version: str | None = None) -> SkillVerification:
        """Whether a version's attestation verifies and binds its current
        digest: ``verified``, and a ``reason`` when it does not. Without
        ``version``, the served version."""
        d = await self._t.request("verify_skill", {"skill_id": skill_id, "version": version})
        return P.parse_skill_verification(d or {})

    async def explain_provenance(
        self, skill_id: str, *, version: str | None = None
    ) -> SkillProvenance:
        """Each claim and step of a version with the decisions, entities and
        messages that ground it. Without ``version``, the served version."""
        d = await self._t.request(
            "explain_skill_provenance", {"skill_id": skill_id, "version": version}
        )
        return P.parse_skill_provenance(d or {})

    async def get_drift(self, skill_id: str, *, version: str | None = None) -> SkillDriftReport:
        """A version's provenance checked against the memory now: the claims
        and steps whose sources were deleted or merged, a sign to distill it
        again. Without ``version``, the served version."""
        d = await self._t.request("get_skill_drift", {"skill_id": skill_id, "version": version})
        return P.parse_skill_drift_report(d or {})

    async def get_governance(self) -> SkillGovernance:
        """An audit of the workspace's skills: ungrounded steps, published
        skills with no validation, skills that share sources
        (``reuse_candidates``) or nearly all of them (``duplicate_skills``),
        and the drifted ones."""
        return P.parse_skill_governance(await self._t.request("get_skill_governance", {}) or {})

    async def preview_edit(
        self, skill_id: str, ops: list[SkillEditOp], *, version: str | None = None
    ) -> SkillEditPreview:
        """Check an edit of a skill's procedure against its graph, and return
        the steps with the edit applied, without changing the skill. Without
        ``version``, the served version."""
        d = await self._t.request(
            "preview_skill_edit",
            {"skill_id": skill_id, "ops": _edit_ops(ops), "version": version},
        )
        return P.parse_skill_edit_preview(d or {})

    async def commit_edit(
        self, skill_id: str, ops: list[SkillEditOp], *, version: str | None = None
    ) -> SkillRunStarted:
        """Check an edit again and queue a run that applies it as a new
        version for review; the published version serves until that one is
        published. NAMS refuses an empty or invalid edit with HTTP 400."""
        d = await self._t.request(
            "commit_skill_edit",
            {"skill_id": skill_id, "ops": _edit_ops(ops), "version": version},
        )
        return P.parse_skill_run_started(d or {})

    async def extract_subprocedure(
        self, skill_id: str, step_ids: list[str], *, name: str | None = None
    ) -> ExtractSubprocedureResult:
        """Queue a run that lifts steps of the served version, none of them a
        call step, into a new sub-procedure skill, which the parent then
        calls. NAMS answers HTTP 501 when composition is off."""
        d = await self._t.request(
            "extract_skill_subprocedure",
            {"skill_id": skill_id, "step_ids": step_ids, "name": name},
        )
        return P.parse_extract_subprocedure_result(d or {})


def _edit_ops(ops: list[SkillEditOp]) -> list[dict[str, Any]]:
    return [
        {
            "op": op.op,
            "step_id": op.step_id,
            "position": op.position,
            "kind": op.kind,
            "criterion": op.criterion,
        }
        for op in ops
    ]


class _Ontology:
    """Typed, versioned domain schemas that extraction validates against.

    Hosted only: on the bridge transport each method raises
    :class:`NotSupportedError` before any request.
    """

    def __init__(self, transport: Transport):
        self._t = transport

    async def list(self) -> list[OntologySummary]:
        """The system templates and the workspace's own ontologies."""
        d = await self._t.request("list_ontologies", {})
        return [P.parse_ontology_summary(x) for x in d or []]

    async def get(self, ontology_id: str) -> Ontology:
        """One ontology, system or workspace-owned, with its version history."""
        d = await self._t.request("get_ontology", {"ontology_id": ontology_id})
        return P.parse_ontology(d or {})

    async def get_version(self, ontology_id: str, revision: int) -> OntologyVersion:
        """One revision of an ontology, with its document."""
        d = await self._t.request(
            "get_ontology_version", {"ontology_id": ontology_id, "revision": revision}
        )
        return P.parse_ontology_version(d or {})

    async def get_active(self) -> ActiveOntology:
        """The active document and the version it is bound to, which can be
        older than the ontology's latest revision."""
        d = await self._t.request("get_active_ontology", {})
        return P.parse_active_ontology(d or {})

    async def clone_template(self, template_name: str) -> OntologyVersion:
        """Copy a system template into a workspace-owned ontology; returns its
        first revision."""
        d = await self._t.request("clone_ontology", {"template_name": template_name})
        return P.parse_ontology_version(d or {})

    async def create(
        self,
        schema: OntologyDocument,
        *,
        validation_mode: str | None = None,
        message: str | None = None,
    ) -> OntologyVersion:
        """Store ``schema`` as a new ontology. NAMS takes its identity from
        ``schema.domain``. ``message`` is a commit-style note on the revision."""
        d = await self._t.request(
            "create_ontology",
            {
                "ontology": dataclasses.asdict(schema),
                "validation_mode": validation_mode,
                "message": message,
            },
        )
        return P.parse_ontology_version(d or {})

    async def update(
        self,
        ontology_id: str,
        schema: OntologyDocument,
        *,
        validation_mode: str | None = None,
        message: str | None = None,
    ) -> OntologyVersion:
        """Mint a new revision of a workspace-owned ontology."""
        d = await self._t.request(
            "update_ontology",
            {
                "ontology_id": ontology_id,
                "ontology": dataclasses.asdict(schema),
                "validation_mode": validation_mode,
                "message": message,
            },
        )
        return P.parse_ontology_version(d or {})

    async def activate(self, version_id: str) -> OntologyVersion:
        """Bind a version: extraction validates against it from now on."""
        d = await self._t.request("activate_ontology", {"version_id": version_id})
        return P.parse_ontology_version(d or {})

    async def delete(self, ontology_id: str) -> None:
        await self._t.request("delete_ontology", {"ontology_id": ontology_id})

    async def import_document(
        self,
        *,
        content: str | None = None,
        url: str | None = None,
        format: str | None = None,
    ) -> OntologyImportResult:
        """Convert an Arrows, Neo4j Data Importer, RDF, GraphQL, Cypher, LinkML
        or native document into a draft, which NAMS does not store; pass its
        ``document`` to :meth:`create`.

        Give one of ``content`` and ``url``, which NAMS fetches (https only).
        ``format`` names the converter; NAMS detects it when it is None.
        """
        if not content and not url:
            raise ValidationError("import_document: content or url is required")
        d = await self._t.request(
            "import_ontology", {"content": content, "url": url, "format": format}
        )
        return P.parse_ontology_import(d or {})

    async def diff(
        self, ontology_id: str, from_revision: int, to_revision: int
    ) -> OntologyDiff:
        d = await self._t.request(
            "diff_ontology",
            {
                "ontology_id": ontology_id,
                "from_revision": from_revision,
                "to_revision": to_revision,
            },
        )
        return P.parse_ontology_diff(d or {})

    async def migrate(
        self,
        ontology_id: str,
        from_version_id: str,
        to_version_id: str,
        type_mappings: list[TypeMapping],
        *,
        dry_run: bool = False,
        batch_size: int | None = None,
        dedup_by_name: bool | None = None,
    ) -> MigrationJob:
        """Queue a migration that re-labels the entities of the graph; poll
        :meth:`get_migration` for its progress. A dry run only counts."""
        d = await self._t.request(
            "migrate_ontology",
            {
                "ontology_id": ontology_id,
                "spec": {
                    "from_version_id": from_version_id,
                    "to_version_id": to_version_id,
                    "type_mappings": [dataclasses.asdict(m) for m in type_mappings],
                    "dry_run": dry_run,
                    "batch_size": batch_size,
                    "dedup_by_name": dedup_by_name,
                },
            },
        )
        return P.parse_migration_job(d or {})

    async def get_migration(self, job_id: str) -> MigrationJob:
        d = await self._t.request("get_ontology_migration", {"job_id": job_id})
        return P.parse_migration_job(d or {})

    async def list_pending_types(
        self, *, ontology_id: str | None = None
    ) -> list[PendingType]:
        """The pending types that extraction met under the workspace's active
        version, or with ``ontology_id`` under any version of that ontology,
        the most often seen first. A blank ``ontology_id`` raises
        ``ValidationError`` before any request."""
        # The transport reads an empty id as none, which would list the
        # active version's types instead.
        if ontology_id is not None and not ontology_id.strip():
            raise ValidationError("list_pending_types: ontology_id must not be blank")
        d = await self._t.request("list_pending_types", {"ontology_id": ontology_id})
        return [P.parse_pending_type(x) for x in d or []]

    async def map_pending_type(
        self, ontology_id: str, pending_type_id: str, target: str
    ) -> OntologyVersion:
        """Map a pending type to ``target``, an entity type that the ontology
        declares: NAMS stores a new revision with the type's label as an
        extraction alias of ``target``, and marks the type mapped. The revision
        is not active until :meth:`activate` binds it.

        A pending type that was not met under a version of this ontology fails
        with NAMS's 404, a system template with :class:`ForbiddenError`, and a
        target that the ontology does not declare with
        :class:`UnprocessableEntityError`.
        """
        d = await self._t.request(
            "map_pending_type",
            {
                "ontology_id": ontology_id,
                "pending_type_id": pending_type_id,
                "target": target,
            },
        )
        return P.parse_ontology_version(d or {})


def _connection_params(connection: DatabaseConnectionInput | None) -> dict[str, Any] | None:
    if connection is None:
        return None
    return {
        "uri": connection.uri,
        "username": connection.username,
        "password": connection.password,
        "database": connection.database,
    }


class _Workspace:
    """Workspace administration: creating and provisioning workspaces, their
    members and invitations, their database, and their resolution and
    relations settings. REST only: the bridge transport raises
    :class:`NotSupportedError`.

    NAMS decides which credential may call each method. Most refuse an API key
    with HTTP 403 (:class:`ForbiddenError`) and need a user token, which the
    client sends where it sends an API key: ``api_key``, or ``token_provider``.
    """

    def __init__(self, transport: Transport):
        self._t = transport

    async def create(self, name: str, *, delete_after_minutes: int | None = None) -> Workspace:
        """Create a workspace, owned by the caller, with status ``pending``. A
        managed workspace has no database until :meth:`provision`.

        ``delete_after_minutes`` makes the workspace temporary: once this many
        minutes have passed, NAMS deletes it and its database, with no
        snapshot. NAMS looks for such workspaces about once an hour, so one can
        live longer. It is from 5 to 1440; another value raises
        :class:`ValidationError`.

        A name is unique per owner, and a deleted workspace keeps its own: NAMS
        answers 409 ``name_taken`` (:class:`ConflictError`) for a name that is
        in use or was.

        Needs a user token, an Admin API key or a Lifecycle API key. A
        Lifecycle API key must send ``delete_after_minutes``: without it NAMS
        answers 400 ``invalid_delete_after_minutes`` (:class:`BadRequestError`).
        A self-hosted NAMS answers a deadline, and a Lifecycle API key, with 409
        ``managed_provisioning_disabled`` (:class:`ConflictError`).
        """
        d = await self._t.request(
            "create_workspace", {"name": name, "delete_after_minutes": delete_after_minutes}
        )
        return P.parse_workspace(d)

    async def get(self) -> Workspace:
        """The client's workspace. Needs a user token or an Admin API key."""
        return P.parse_workspace(await self._t.request("get_workspace", {}))

    async def rename(self, name: str) -> None:
        """Rename the client's workspace. Needs a user token of an owner or admin."""
        await self._t.request("rename_workspace", {"name": name})

    async def delete(self) -> None:
        """Delete the client's workspace, and a managed database with it,
        permanently, and revoke the API keys bound to it. NAMS keeps a user's
        last workspace.

        Needs a user token of an owner, or an API key of one: the key that
        created the workspace, or a key rotated from it. An Admin API key also
        deletes a workspace that has no creating key on record, such as one
        that a user made.
        """
        await self._t.request("delete_workspace", {})

    async def provision(self, *, restore_from_archive: str | None = None) -> ProvisionResult:
        """Create the workspace's managed database, and answer once it serves.

        When it is still starting, the result has ``retry``: call again, and
        that call continues. ``restore_from_archive`` names a snapshot from
        :meth:`list_archives`. A self-hosted NAMS has no managed database, and
        answers 409 ``managed_provisioning_disabled`` (:class:`ConflictError`).

        Needs a user token or an Admin API key of an owner or admin; a
        Workspace API key created with ``allow_provision``; or the Lifecycle
        API key that created the workspace, or a key rotated from it. A
        Workspace or Lifecycle API key cannot choose a snapshot.
        """
        d = await self._t.request(
            "provision_workspace", {"restore_from_archive": restore_from_archive}
        )
        return P.parse_provision(d or {})

    async def reprovision(self, *, restore_from_archive: str | None = None) -> ProvisionResult:
        """Bring back a workspace whose database failed or was deleted for
        inactivity, as :meth:`provision` does, from ``restore_from_archive``
        when it is given. A Workspace or Lifecycle API key restores the newest
        snapshot, and cannot choose one."""
        d = await self._t.request(
            "reprovision_workspace", {"restore_from_archive": restore_from_archive}
        )
        return P.parse_provision(d or {})

    async def list_archives(self) -> list[WorkspaceArchive]:
        """The snapshots that :meth:`provision` can restore, newest first.
        Needs a user token or an Admin API key."""
        d = await self._t.request("list_workspace_archives", {})
        return [P.parse_archive(x) for x in d or []]

    async def list_members(self) -> list[WorkspaceMember]:
        """The workspace's members. Needs a user token or an Admin API key."""
        d = await self._t.request("list_workspace_members", {})
        return [P.parse_member(x) for x in d or []]

    async def invite_member(
        self, role: InviteRole, *, email: str | None = None, user_id: str | None = None
    ) -> MemberInvite:
        """Invite a user by ``email`` or by ``user_id``, or give a member a new
        role. A user becomes a member only by accepting. Needs a user token of
        an owner or admin. On the REST transport, a call with neither or both
        is refused with :class:`ValidationError` before any request."""
        d = await self._t.request(
            "invite_workspace_member", {"role": role, "email": email, "user_id": user_id}
        )
        return P.parse_member_invite(d or {})

    async def remove_member(self, user_id: str) -> None:
        """Remove a member. Needs a user token of an owner or admin."""
        await self._t.request("remove_workspace_member", {"user_id": user_id})

    async def list_invitations(self) -> list[WorkspaceInvitation]:
        """The workspace's open invitations, newest first. Needs a user token
        of an owner or admin."""
        d = await self._t.request("list_workspace_invitations", {})
        return [P.parse_invitation(x) for x in d or []]

    async def revoke_invitation(self, invitation_id: str) -> None:
        """Close a pending invitation. Needs a user token of an owner or admin."""
        await self._t.request("revoke_workspace_invitation", {"invitation_id": invitation_id})

    async def list_my_invitations(self) -> list[WorkspaceInvitation]:
        """The invitations that the caller can accept. An API key lists those
        of its owner."""
        d = await self._t.request("list_my_invitations", {})
        return [P.parse_invitation(x) for x in d or []]

    async def accept_invitation(self, invitation_id: str) -> WorkspaceInvitation:
        """Join the workspace of an invitation addressed to the caller. Needs a
        user token."""
        d = await self._t.request("accept_invitation", {"invitation_id": invitation_id})
        return P.parse_invitation(d or {})

    async def decline_invitation(self, invitation_id: str) -> None:
        """Close an invitation addressed to the caller. Needs a user token."""
        await self._t.request("decline_invitation", {"invitation_id": invitation_id})

    async def leave(self, workspace_id: str) -> None:
        """Leave a workspace. Needs a user token. NAMS keeps a workspace's
        last owner."""
        await self._t.request("leave_workspace", {"workspace_id": workspace_id})

    async def get_database(self) -> DatabaseConfig:
        """The workspace's database mode and connection, without the password.
        Needs a user token or an Admin API key."""
        return P.parse_database_config(await self._t.request("get_workspace_database", {}) or {})

    async def switch_database(
        self, mode: DatabaseMode, *, connection: DatabaseConnectionInput | None = None
    ) -> DatabaseSwitch:
        """Switch between a managed database and an external Neo4j.

        NAMS tests an external one before it switches, and copies no data.
        When a managed database is still starting, the result has ``retry``:
        the workspace is managed, and :meth:`provision` continues the work. A
        self-hosted NAMS answers a switch to managed with 409
        ``managed_provisioning_disabled``. Needs a user token of an owner or
        admin. On the REST transport, a switch to external without
        ``connection`` is refused with :class:`ValidationError` before any
        request.
        """
        d = await self._t.request(
            "switch_workspace_database",
            {"mode": mode, "connection": _connection_params(connection)},
        )
        return P.parse_database_switch(d or {})

    async def test_database_connection(
        self, connection: DatabaseConnectionInput
    ) -> DatabaseConnectionTest:
        """Test an external Neo4j without storing anything. Needs a user token
        of an owner or admin."""
        d = await self._t.request(
            "test_workspace_database_connection", _connection_params(connection)
        )
        return P.parse_connection_test(d or {})

    async def reveal_database_credentials(self) -> DatabaseConfig:
        """The workspace's database with its password. NAMS audits each call.

        The client never logs a response body, and keeps no copy: do not log
        the result. Needs a user token of an owner or admin.
        """
        d = await self._t.request("reveal_workspace_database_credentials", {})
        return P.parse_database_config(d or {})

    async def get_resolution_config(self) -> ResolutionConfig:
        """The workspace's entity-resolution thresholds, or NAMS's defaults."""
        return P.parse_resolution_config(await self._t.request("get_resolution_config", {}) or {})

    async def set_resolution_config(self, config: ResolutionConfig) -> ResolutionConfig:
        """Set the entity-resolution thresholds.

        A field left as None takes NAMS's default, not its stored value. NAMS
        corrects a combination that cannot work, and returns what it stored.
        Needs a user token of an owner or admin.
        """
        d = await self._t.request(
            "set_resolution_config",
            {
                "enabled": config.enabled,
                "auto_merge_threshold": config.auto_merge_threshold,
                "review_threshold": config.review_threshold,
                "embedding_weight": config.embedding_weight,
                "fuzzy_weight": config.fuzzy_weight,
                "fuzzy_min_score": config.fuzzy_min_score,
                "semantic_min_score": config.semantic_min_score,
                "top_k": config.top_k,
                "type_strict": config.type_strict,
                "coref_merge": config.coref_merge,
                "vector_overfetch": config.vector_overfetch,
            },
        )
        return P.parse_resolution_config(d or {})

    async def get_relations_config(self) -> RelationsConfig:
        """The workspace's typed-relation allowlist, or NAMS's defaults, with
        what the active ontology adds."""
        return P.parse_relations_config(await self._t.request("get_relations_config", {}) or {})

    async def set_relations_config(self, config: RelationsConfig) -> RelationsConfig:
        """Set the typed-relation allowlist.

        A field left as None takes NAMS's default, not its stored value;
        ``ontology_types`` and ``effective_allowed_types`` are not sent. Needs
        a user token of an owner or admin.
        """
        d = await self._t.request(
            "set_relations_config",
            {
                "enabled": config.enabled,
                "allowed_types": config.allowed_types,
                "fallback_type": config.fallback_type,
                "min_confidence": config.min_confidence,
                "custom_descriptions": config.custom_descriptions,
            },
        )
        return P.parse_relations_config(d or {})

    # Last, so that the builtin list annotates the methods above.
    async def list(self) -> list[Workspace]:
        """The workspaces that the caller is a member of, with the caller's
        role. A Workspace API key sees only its own workspace."""
        d = await self._t.request("list_workspaces", {})
        return [P.parse_workspace(x) for x in d or []]


def _pair_id(source_id: str, target_id: str) -> str:
    """The pairId that NAMS names the pair ``source_id`` → ``target_id`` by."""
    return hashlib.sha256(f"{source_id}\u2192{target_id}".encode()).digest()[:8].hex()


class _Reviews:
    """The entity-resolution review queue: the pairs of entities that NAMS's
    resolver found alike but not alike enough to merge on its own. REST only:
    the bridge transport raises :class:`NotSupportedError`.

    The queue spans every user's memory in the workspace. It lists a pending
    pair only while its two entities share a neighbouring entity.
    """

    def __init__(self, transport: Transport):
        self._t = transport

    async def list(
        self,
        *,
        status: ReviewListStatus | None = None,
        band: ReviewBand | None = None,
        limit: int | None = None,
        offset: int | None = None,
    ) -> ReviewPage:
        """One page of the review queue: the pending pairs (NAMS's default
        ``status``), or those decided or skipped. ``band`` keeps one band of
        the pending queue. NAMS returns at most ``limit`` pairs (50 by
        default, 200 at most); ``truncated`` tells that another page may
        follow. Needs ``entities:read``."""
        d = await self._t.request(
            "list_reviews", {"status": status, "band": band, "limit": limit, "offset": offset}
        )
        return P.parse_review_page(d or {})

    async def get_stats(self) -> ReviewStats:
        """The queue's counts, its most frequent type conflicts and its
        confidence distribution. Needs ``entities:read``."""
        return P.parse_review_stats(await self._t.request("get_review_stats", {}) or {})

    async def decide(
        self,
        source_id: str,
        target_id: str,
        action: ReviewAction,
        *,
        merge_into: str | None = None,
        resolved_type: str | None = None,
        skip_reason: str | None = None,
    ) -> ReviewDecision:
        """Decide the pending pair ``source_id`` → ``target_id``, as
        :class:`ReviewPair` names it.

        ``merge_into`` goes with ``merge_into``, the entity to merge the source
        into; ``resolved_type`` with ``confirm``, or ``merge_into`` onto the
        target, the type that the merged entity gets; ``skip_reason`` with
        ``skip``. A confirm or ``merge_into`` merges the source away, and moves
        the source's other pending pairs onto the entity it was merged into.
        NAMS answers HTTP 409 for a pair that is not pending, and 422
        (``cross_user_merge``) for a merge of two users' entities. Needs
        ``entities:write``.
        """
        d = await self._t.request(
            "decide_review",
            {
                "pair_id": _pair_id(source_id, target_id),
                "source_id": source_id,
                "target_id": target_id,
                "action": action,
                "merge_into": merge_into,
                "resolved_type": resolved_type,
                "skip_reason": skip_reason,
            },
        )
        return P.parse_review_decision(d or {})

    async def reopen(self, source_id: str, target_id: str) -> ReopenedReview:
        """Put the pair ``source_id`` → ``target_id`` back in the queue,
        reversing its merge and any type it set; a pending pair stays as it
        is. NAMS answers HTTP 404 for a pair it does not have, and 409 when
        the source has since been merged into another entity or the target's
        type has changed. Needs ``entities:write``."""
        d = await self._t.request(
            "reopen_review",
            {
                "pair_id": _pair_id(source_id, target_id),
                "source_id": source_id,
                "target_id": target_id,
            },
        )
        return P.parse_reopened_review(d or {})


class MemoryClient:
    """Async client for the Neo4j Agent Memory Service."""

    def __init__(
        self,
        endpoint: str | None = None,
        *,
        api_key: str | None = None,
        transport: Transport | None = None,
        transport_mode: str = "auto",
        token_provider: TokenProvider | None = None,
        timeout: float = 30.0,
        headers: dict[str, str] | None = None,
        max_retries: int = 2,
        max_retry_wait: float = 120.0,
        workspace_id: str | None = None,
    ):
        if transport is not None:
            self._transport: Transport = transport
        elif endpoint is not None:
            mode = transport_mode
            if mode == "auto":
                mode = "rest" if _REST_ENDPOINT_RE.search(endpoint) else "bridge"
            if mode == "rest":
                self._transport = RestTransport(
                    endpoint,
                    api_key=api_key,
                    timeout=timeout,
                    token_provider=token_provider,
                    headers=headers,
                    max_retries=max_retries,
                    max_retry_wait=max_retry_wait,
                    workspace_id=(
                        workspace_id
                        if workspace_id is not None
                        else os.environ.get("MEMORY_WORKSPACE_ID")
                    ),
                )
            else:
                self._transport = BridgeTransport(
                    endpoint,
                    api_key=api_key,
                    timeout=timeout,
                    headers=headers,
                )
        else:
            raise ValidationError("Either endpoint or transport must be provided")

        self.short_term = _ShortTerm(self._transport)
        self.long_term = _LongTerm(self._transport)
        self.reasoning = _Reasoning(self._transport)
        self.query = _Query(self._transport)
        self.auth = _Auth(self._transport)
        self.skills = _Skills(self._transport)
        self.reviews = _Reviews(self._transport)
        self.ontology = _Ontology(self._transport)
        self.workspace = _Workspace(self._transport)

    async def connect(self) -> None:
        await self._transport.connect()

    async def close(self) -> None:
        await self._transport.close()

    async def clear_all_data(self) -> None:
        """Delete all memory of the whole workspace, for every user.

        NAMS deletes the conversations and their messages, the reasoning
        traces, steps and tool calls, the entities with their aliases,
        relationships and feedback, and the skills. The ontology, settings,
        members and API keys stay. NAMS requires the ``memory:write`` and
        ``entities:write`` scopes.

        NAMS deletes in batches and answers ``incomplete`` when it runs out of
        time, so the call is sent again until NAMS answers ``deleted``. Each
        round can take up to about a minute, so on REST its request times out
        after 60 seconds, or after the client's ``timeout`` when that is
        longer. On the bridge transport a failure is ignored.
        """
        if not isinstance(self._transport, RestTransport):
            with contextlib.suppress(Exception):
                await self._transport.request("clear_all_data")
            return
        while True:
            reply = await self._transport.request("clear_all_data")
            if not (isinstance(reply, dict) and reply.get("status") == "incomplete"):
                return

    async def delete_user_memory(self, user_id: str) -> UserMemoryDeletion:
        """Delete everything stored for one user: the conversations created
        with ``user_id``, with everything they own, and the entities in that
        user's memory, with their aliases and relationships. Shared entities
        and other users' memory stay. NAMS requires the ``memory:write`` and
        ``entities:write`` scopes. REST only.

        NAMS deletes in batches and answers ``incomplete`` when it runs out of
        time, so the call is sent again until NAMS answers ``deleted``, and the
        result counts what every call deleted. Each round can take up to about
        a minute, so its request times out after 60 seconds, or after the
        client's ``timeout`` when that is longer.
        """
        params = {"user_id": _user("delete_user_memory", user_id)}
        deleted = UserMemoryCounts()
        while True:
            reply = await self._transport.request("delete_user_memory", params) or {}
            for kind, count in (reply.get("deleted") or {}).items():
                if isinstance(count, int) and hasattr(deleted, kind):
                    setattr(deleted, kind, getattr(deleted, kind) + count)
            if reply.get("status") != "incomplete":
                return UserMemoryDeletion(user_id=reply.get("user_id") or user_id, deleted=deleted)

    async def __aenter__(self) -> "MemoryClient":
        await self.connect()
        return self

    async def __aexit__(self, *_: Any) -> None:
        await self.close()
