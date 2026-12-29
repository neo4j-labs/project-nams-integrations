"""Parse helpers — wire dict → typed dataclass."""

from __future__ import annotations

import dataclasses
import json
from collections.abc import Callable
from typing import Any, TypeVar

from .types import (
    ReopenedReview,
    ReviewConfidenceBucket,
    ReviewCounts,
    ReviewDecision,
    ReviewPage,
    ReviewPair,
    ReviewStats,
    ReviewTypeConflict,
)
from .types import (
    DeleteSkillResult,
    ExtractSubprocedureResult,
    GenerateSkillResult,
    PublishedSkill,
    PublishedSkills,
    PublishSkillResult,
    ReviewSkillResult,
    Skill,
    SkillCapabilities,
    SkillClaimProvenance,
    SkillContradiction,
    SkillDetail,
    SkillDriftedRef,
    SkillDriftReport,
    SkillEditPreview,
    SkillEditStep,
    SkillGovernance,
    SkillGroundingRef,
    SkillOverlapGroup,
    SkillProvenance,
    SkillProvenanceSource,
    SkillQualityFinding,
    SkillRef,
    SkillRun,
    SkillRunStarted,
    SkillSourceRef,
    SkillSplitSuggestion,
    SkillStaleEntry,
    SkillStep,
    SkillStepProvenance,
    SkillSummary,
    SkillUngroundedStep,
    SkillVerification,
    SkillVersion,
    AccessTokenPair,
    ActiveOntology,
    DomainInfo,
    EntityTypeChange,
    EntityTypeDef,
    EntityTypeDiff,
    ImportWarning,
    MigrationJob,
    MigrationSpec,
    ModeChange,
    Ontology,
    OntologyDiff,
    OntologyDocument,
    OntologyImportResult,
    OntologyRecord,
    OntologySummary,
    OntologyVersion,
    PendingType,
    PropertyDef,
    RelationshipDef,
    RelationshipDiff,
    TypeMapping,
    TypeRename,
    AgentStep,
    AgentStepExplanation,
    ApiKey,
    BulkEntitiesResult,
    BulkEntityOutcome,
    BulkRelationshipOutcome,
    BulkRelationshipsResult,
    Conversation,
    ConversationContext,
    ConversationPage,
    ConversationTrace,
    CypherResult,
    DatabaseConfig,
    DatabaseConnection,
    DatabaseConnections,
    DatabaseConnectionTest,
    DatabaseSwitch,
    DeleteConversationResult,
    Entity,
    EntityFeedbackResult,
    EntityGraph,
    EntityGraphEdge,
    EntityGraphNode,
    EntityHistory,
    EntityPage,
    EntityMention,
    EntityMergeResult,
    EntityProvenance,
    EntityRelationshipRef,
    ExpandedEdge,
    ExpandedGraph,
    ExpandedNode,
    ExtractionStatus,
    Fact,
    MemberInvite,
    Message,
    MessageExtractionStatus,
    Observation,
    Preference,
    ProvisionResult,
    PurgeCounts,
    ReasoningStep,
    ReasoningTrace,
    Reflection,
    RelatedEntity,
    RelatedEntityList,
    RelationsConfig,
    Relationship,
    ResolutionConfig,
    SessionInfo,
    StepMatch,
    ToolCall,
    ToolStats,
    TracePage,
    Workspace,
    WorkspaceArchive,
    WorkspaceInvitation,
    WorkspaceMember,
)


def _g(d: dict[str, Any], *keys: str, default: Any = None) -> Any:
    for k in keys:
        if k in d:
            return d[k]
    return default


def _metadata(d: dict[str, Any]) -> dict[str, str]:
    """NAMS sends strings only, but the TCK reference bridge adds a search's similarity as a number."""
    return {
        k: v if isinstance(v, str) else json.dumps(v, separators=(",", ":")) for k, v in d.items()
    }


def parse_message(d: dict[str, Any] | None) -> Message | None:
    if d is None:
        return None
    return Message(
        id=d["id"],
        role=d.get("role", "user"),
        content=d.get("content", ""),
        timestamp=_g(d, "timestamp", "created_at", default=""),
        embedding=d.get("embedding"),
        metadata=_metadata(d.get("metadata") or {}),
        conversation_id=d.get("conversation_id"),
    )


def parse_conversation(d: dict[str, Any] | None) -> Conversation | None:
    if d is None:
        return None
    return Conversation(
        id=d["id"],
        session_id=d.get("session_id") or d["id"],
        messages=[m for m in (parse_message(x) for x in d.get("messages") or []) if m],
        title=d.get("title"),
        created_at=d.get("created_at") or "",
        updated_at=d.get("updated_at"),
        workspace_id=d.get("workspace_id"),
        user_id=d.get("user_id"),
        metadata=None if d.get("metadata") is None else _metadata(d["metadata"]),
        truncated=d.get("truncated"),
    )


def parse_conversation_page(d: Any) -> ConversationPage:
    # REST answers with a page; the bridge with the conversations alone.
    if isinstance(d, list):
        return ConversationPage(conversations=_conversations(d))
    d = d or {}
    return ConversationPage(
        conversations=_conversations(d.get("conversations") or []),
        next_cursor=d.get("next_cursor") or None,
    )


def parse_delete_conversation(d: Any) -> DeleteConversationResult:
    purged = d.get("purged") if isinstance(d, dict) else None
    if not isinstance(purged, dict):
        return DeleteConversationResult()
    return DeleteConversationResult(
        purged=PurgeCounts(
            entities=purged.get("entities", 0),
            relationships=purged.get("relationships", 0),
            aliases=purged.get("aliases", 0),
        )
    )


def parse_extraction_status(d: Any) -> ExtractionStatus:
    d = d if isinstance(d, dict) else {}
    return ExtractionStatus(
        messages=[
            MessageExtractionStatus(
                id=m["id"],
                role=m.get("role", ""),
                status=m.get("status", "pending"),
                last_run_at=m.get("last_run_at"),
                attempts=m.get("attempts") or 0,
                error=m.get("error"),
            )
            for m in d.get("messages") or []
        ],
        summary=dict(d.get("summary") or {}),
    )


def _conversations(items: list[Any]) -> list[Conversation]:
    return [c for c in (parse_conversation(x) for x in items) if c]


def parse_session_info(d: dict[str, Any]) -> SessionInfo:
    return SessionInfo(
        session_id=d.get("session_id") or d.get("id") or "",
        message_count=int(d.get("message_count") or 0),
        created_at=d.get("created_at") or "",
        updated_at=d.get("updated_at"),
    )


def parse_observation(d: dict[str, Any]) -> Observation:
    return Observation(
        id=d["id"],
        conversation_id=d["conversation_id"],
        content=d.get("content", ""),
        window_start=d.get("window_start"),
        window_end=d.get("window_end"),
        source_msg_ids=d.get("source_msg_ids"),
        created_at=d.get("created_at", ""),
    )


def parse_reflection(d: dict[str, Any]) -> Reflection:
    return Reflection(
        id=d["id"],
        conversation_id=d["conversation_id"],
        content=d.get("content", ""),
        source_obs_ids=d.get("source_obs_ids"),
        superseded_by_id=d.get("superseded_by_id"),
        created_at=d.get("created_at", ""),
    )


def parse_context(d: dict[str, Any]) -> ConversationContext:
    return ConversationContext(
        reflections=[parse_reflection(x) for x in d.get("reflections") or []],
        observations=[parse_observation(x) for x in d.get("observations") or []],
        recent_messages=[
            m for m in (parse_message(x) for x in d.get("recent_messages") or []) if m
        ],
    )


def parse_relrefs(items: list[dict[str, Any]] | None) -> list[EntityRelationshipRef]:
    return [
        EntityRelationshipRef(
            id=x["id"],
            type=x.get("type", ""),
            target_id=x.get("target_id", ""),
            target_name=x.get("target_name"),
            properties=x.get("properties"),
            direction=x.get("direction"),
        )
        for x in items or []
    ]


def parse_entity(d: dict[str, Any] | None) -> Entity | None:
    if d is None:
        return None
    return Entity(
        id=d["id"],
        name=d.get("name", ""),
        type=d.get("type", ""),
        subtype=d.get("subtype"),
        description=d.get("description"),
        embedding=d.get("embedding"),
        canonical_name=d.get("canonical_name"),
        created_at=d.get("created_at", ""),
        updated_at=d.get("updated_at"),
        confidence=d.get("confidence"),
        source_stage=d.get("source_stage"),
        relationships=parse_relrefs(d.get("relationships")) if d.get("relationships") else None,
        user_id=d.get("user_id") or None,
    )


def parse_entity_page(d: Any) -> EntityPage:
    # REST answers with the page and its cursor; the bridge with the entities
    # alone.
    if isinstance(d, list):
        return EntityPage(entities=_entities(d))
    d = d or {}
    return EntityPage(
        entities=_entities(d.get("entities") or []),
        next_cursor=d.get("next_cursor") or None,
    )


def parse_related_entity_list(d: Any) -> RelatedEntityList:
    # REST answers with the entities and whether NAMS reached more; the bridge
    # with the entities alone.
    if isinstance(d, list):
        return RelatedEntityList(entities=_related_entities(d))
    d = d or {}
    return RelatedEntityList(
        entities=_related_entities(d.get("entities") or []),
        truncated=d.get("truncated"),
    )


def _related_entities(items: list[Any]) -> list[RelatedEntity]:
    related = []
    for item in items:
        entity = parse_entity(item)
        if entity:
            shared = {
                f.name: getattr(entity, f.name) for f in dataclasses.fields(Entity)
            }
            related.append(RelatedEntity(**shared, hops=item.get("hops")))
    return related


def _entities(items: list[Any]) -> list[Entity]:
    return [e for e in (parse_entity(x) for x in items) if e]


def parse_entity_history(d: dict[str, Any]) -> EntityHistory:
    return EntityHistory(
        entity_id=d.get("entity_id", ""),
        mentions=[
            EntityMention(
                conversation_id=m.get("conversation_id", ""),
                message_id=m.get("message_id"),
                content=m.get("content", ""),
                timestamp=m.get("timestamp", ""),
            )
            for m in d.get("mentions") or []
        ],
    )


def parse_graph(d: dict[str, Any]) -> EntityGraph:
    nodes: list[EntityGraphNode] = []
    for n in d.get("nodes") or []:
        nodes.append(
            EntityGraphNode(
                id=str(n.get("id") or ""),
                name=n.get("name", ""),
                type=n.get("type", ""),
            )
        )
    edges: list[EntityGraphEdge] = []
    for e in d.get("edges") or []:
        edges.append(
            EntityGraphEdge(
                id=str(e.get("id") or ""),
                source=str(e.get("source") or ""),
                target=str(e.get("target") or ""),
                type=e.get("type", ""),
            )
        )
    return EntityGraph(nodes=nodes, edges=edges, truncated=d.get("truncated"))


def parse_preference(d: dict[str, Any]) -> Preference:
    return Preference(
        id=d["id"],
        category=d.get("category", ""),
        preference=d.get("preference", ""),
        context=d.get("context"),
        embedding=d.get("embedding"),
    )


def parse_fact(d: dict[str, Any]) -> Fact:
    return Fact(
        id=d["id"],
        subject=d.get("subject", ""),
        predicate=d.get("predicate", ""),
        object=d.get("object", ""),
        embedding=d.get("embedding"),
    )


def parse_relationship(d: dict[str, Any]) -> Relationship:
    return Relationship(
        id=d["id"],
        source_id=d.get("source_id", ""),
        target_id=d.get("target_id", ""),
        relationship_type=d.get("relationship_type", ""),
        properties=d.get("properties"),
        predicate=d.get("predicate") or None,
        confidence=d.get("confidence"),
        created=d.get("created"),
    )


def parse_bulk_entities(d: dict[str, Any]) -> BulkEntitiesResult:
    return BulkEntitiesResult(
        created=d.get("created", 0),
        merged=d.get("merged", 0),
        review_pending=d.get("review_pending", 0),
        failed=d.get("failed", 0),
        results=[
            BulkEntityOutcome(
                index=r.get("index", 0),
                name=r.get("name", ""),
                type=r.get("type", ""),
                id=r.get("id"),
                resolution=r.get("resolution"),
                merged_into=r.get("merged_into"),
                duplicate_of=r.get("duplicate_of"),
                user_id=r.get("user_id"),
                error=r.get("error"),
            )
            for r in _items(d, "results")
        ],
    )


def parse_bulk_relationships(d: dict[str, Any]) -> BulkRelationshipsResult:
    return BulkRelationshipsResult(
        created=d.get("created", 0),
        reasserted=d.get("reasserted", 0),
        failed=d.get("failed", 0),
        results=[
            BulkRelationshipOutcome(
                index=r.get("index", 0),
                source_id=r.get("source_id", ""),
                target_id=r.get("target_id", ""),
                id=r.get("id"),
                relationship_type=r.get("relationship_type"),
                predicate=r.get("predicate"),
                confidence=r.get("confidence"),
                created=r.get("created", False),
                error=r.get("error"),
            )
            for r in _items(d, "results")
        ],
    )


def parse_expanded_graph(d: dict[str, Any]) -> ExpandedGraph:
    truncated = d.get("truncated") or {}
    total, shown = truncated.get("total", 0), truncated.get("shown", 0)
    return ExpandedGraph(
        nodes=[
            ExpandedNode(
                id=n.get("id", ""),
                labels=n.get("labels") or [],
                properties=n.get("properties") or {},
            )
            for n in _items(d, "nodes")
        ],
        edges=[
            ExpandedEdge(
                id=e.get("id", ""),
                source_id=e.get("source_id", ""),
                target_id=e.get("target_id", ""),
                type=e.get("type", ""),
                legacy_type=e.get("legacy_type"),
                confidence=e.get("confidence"),
                method=e.get("method"),
                predicate=e.get("predicate"),
                source_message_count=e.get("source_message_count"),
            )
            for e in _items(d, "edges")
        ],
        truncated=total > shown,
        total=total,
        shown=shown,
    )


def parse_tool_call(d: dict[str, Any]) -> ToolCall:
    return ToolCall(
        id=d.get("id", ""),
        tool_name=d.get("tool_name") or d.get("toolName") or "",
        arguments=d.get("arguments") or {},
        result=d.get("result"),
        status=d.get("status", "success"),
        duration_ms=d.get("duration_ms"),
        error=d.get("error"),
        input=d.get("input"),
        output=d.get("output"),
        created_at=d.get("created_at"),
    )


def parse_step(d: dict[str, Any]) -> ReasoningStep:
    return ReasoningStep(
        id=d["id"],
        trace_id=d.get("trace_id", ""),
        step_number=int(d.get("step_number") or 0),
        thought=d.get("thought"),
        action=d.get("action"),
        observation=d.get("observation"),
        tool_calls=[parse_tool_call(x) for x in d.get("tool_calls") or []],
        session_id=d.get("session_id"),
        metadata=d.get("metadata"),
        created_at=d.get("created_at"),
    )


def parse_step_match(d: dict[str, Any]) -> StepMatch:
    return StepMatch(
        step=parse_step(d.get("step") or {}),
        score=d.get("score"),
        task=d.get("task"),
        outcome=d.get("outcome"),
        success=d.get("success"),
    )


def parse_trace(d: dict[str, Any] | None) -> ReasoningTrace | None:
    if d is None:
        return None
    return ReasoningTrace(
        id=d["id"],
        session_id=d.get("session_id", ""),
        task=d.get("task", ""),
        steps=[parse_step(x) for x in d.get("steps") or []],
        outcome=d.get("outcome"),
        success=d.get("success"),
        started_at=d.get("started_at", ""),
        completed_at=d.get("completed_at"),
        user_id=d.get("user_id"),
        error_kind=d.get("error_kind"),
        metrics=d.get("metrics"),
        metadata=d.get("metadata"),
        score=d.get("score"),
        updated_at=d.get("updated_at"),
    )


def parse_trace_page(d: Any) -> TracePage:
    # REST answers with a page; the bridge with the traces alone.
    if isinstance(d, list):
        return TracePage(traces=_traces(d))
    d = d or {}
    return TracePage(traces=_traces(d.get("traces") or []), has_more=d.get("has_more"))


def _traces(items: list[Any]) -> list[ReasoningTrace]:
    return [t for t in (parse_trace(x) for x in items) if t]


def parse_tool_stats(d: dict[str, Any]) -> ToolStats:
    return ToolStats(
        name=d.get("name", ""),
        total_calls=int(d.get("total_calls") or 0),
        successful_calls=int(d.get("successful_calls") or 0),
        failed_calls=int(d.get("failed_calls") or 0),
        success_rate=float(d.get("success_rate") or 0.0),
        avg_duration_ms=d.get("avg_duration_ms"),
        last_used_at=d.get("last_used_at"),
    )


def parse_agent_step(d: dict[str, Any]) -> AgentStep:
    return AgentStep(
        id=d["id"],
        conversation_id=d.get("conversation_id", ""),
        reasoning=d.get("reasoning", ""),
        action_taken=d.get("action_taken", ""),
        result=d.get("result"),
        created_at=d.get("created_at", ""),
        trace_id=d.get("trace_id"),
        step_number=d.get("step_number"),
    )


def parse_agent_step_explanation(d: dict[str, Any]) -> AgentStepExplanation:
    return AgentStepExplanation(
        id=d["id"],
        conversation_id=d.get("conversation_id", ""),
        reasoning=d.get("reasoning", ""),
        action_taken=d.get("action_taken", ""),
        result=d.get("result"),
        created_at=d.get("created_at", ""),
        tool_calls=[parse_tool_call(x) for x in d.get("tool_calls") or []],
        influenced_entities=[
            e for e in (parse_entity(x) for x in d.get("influenced_entities") or []) if e
        ],
    )


def parse_conversation_trace(d: dict[str, Any]) -> ConversationTrace:
    return ConversationTrace(
        conversation_id=d.get("conversation_id", ""),
        steps=[parse_agent_step(x) for x in d.get("steps") or []],
        tool_calls=[parse_tool_call(x) for x in d.get("tool_calls") or []],
    )


def parse_provenance(d: dict[str, Any]) -> EntityProvenance:
    # Hosted REST returns the chain under `provenance`; bridge / older
    # responses use `steps`. Accept either.
    raw_steps = d.get("steps") or d.get("provenance") or []
    return EntityProvenance(
        entity_id=d.get("entity_id", ""),
        steps=[parse_agent_step(x) for x in raw_steps],
    )


def parse_cypher(d: dict[str, Any]) -> CypherResult:
    return CypherResult(
        columns=list(d.get("columns") or []),
        rows=list(d.get("rows") or []),
        stats=d.get("stats"),
        offset=d.get("offset"),
        has_more=d.get("has_more"),
        next_offset=d.get("next_offset"),
    )


def parse_api_key(d: dict[str, Any]) -> ApiKey:
    return ApiKey(
        id=d["id"],
        label=d.get("label", ""),
        workspace_id=d.get("workspace_id"),
        created_at=d.get("created_at"),
        scopes=list(d.get("scopes") or []),
        expires_at=d.get("expires_at"),
        category=d.get("category"),
        revoked_at=d.get("revoked_at"),
        key=d.get("key"),
    )


def parse_token_pair(d: dict[str, Any]) -> AccessTokenPair:
    return AccessTokenPair(
        access_token=d["access_token"],
        refresh_token=d["refresh_token"],
        expires_in=d.get("expires_in"),
    )


def parse_feedback(d: dict[str, Any]) -> EntityFeedbackResult:
    return EntityFeedbackResult(id=d["id"], updated=bool(d.get("updated")))


def parse_merge(d: dict[str, Any]) -> EntityMergeResult:
    return EntityMergeResult(
        source_id=d.get("source_id", ""),
        target_id=d.get("target_id", ""),
        status=d.get("status", ""),
    )


# ---- Ontologies -------------------------------------------------------------


def _items(d: dict[str, Any], key: str) -> list[dict[str, Any]]:
    return [x for x in d.get(key) or [] if isinstance(x, dict)]


def parse_property_def(d: dict[str, Any]) -> PropertyDef:
    return PropertyDef(
        name=d.get("name", ""),
        type=d.get("type", ""),
        required=d.get("required"),
        unique=d.get("unique"),
        enum=d.get("enum"),
        pii=d.get("pii"),
        default=d.get("default"),
    )


def parse_entity_type_def(d: dict[str, Any]) -> EntityTypeDef:
    return EntityTypeDef(
        label=d.get("label", ""),
        pole_type=d.get("pole_type", ""),
        subtype=d.get("subtype"),
        description=d.get("description"),
        color=d.get("color"),
        icon=d.get("icon"),
        pii_sensitive=d.get("pii_sensitive"),
        properties=[parse_property_def(p) for p in _items(d, "properties")],
    )


def parse_relationship_def(d: dict[str, Any]) -> RelationshipDef:
    properties = d.get("properties")
    return RelationshipDef(
        type=d.get("type", ""),
        source=d.get("source", ""),
        target=d.get("target", ""),
        description=d.get("description"),
        cardinality=d.get("cardinality"),
        properties=[parse_property_def(p) for p in _items(d, "properties")]
        if isinstance(properties, list)
        else None,
    )


def parse_ontology_document(d: dict[str, Any] | None) -> OntologyDocument | None:
    if not isinstance(d, dict):
        return None
    domain = d.get("domain")
    return OntologyDocument(
        domain=DomainInfo(
            id=domain.get("id", ""),
            name=domain.get("name", ""),
            description=domain.get("description"),
            tagline=domain.get("tagline"),
            emoji=domain.get("emoji"),
        )
        if isinstance(domain, dict)
        else None,
        entity_types=[parse_entity_type_def(e) for e in _items(d, "entity_types")],
        relationships=[parse_relationship_def(r) for r in _items(d, "relationships")],
        extraction_aliases=d.get("extraction_aliases"),
    )


def parse_ontology_summary(d: dict[str, Any]) -> OntologySummary:
    return OntologySummary(
        id=d["id"],
        name=d.get("name", ""),
        display_name=d.get("display_name"),
        description=d.get("description"),
        emoji=d.get("emoji"),
        tagline=d.get("tagline"),
        is_system=bool(d.get("is_system", False)),
        current_revision=d.get("current_revision"),
        is_active=bool(d.get("is_active", False)),
    )


def parse_ontology_version(d: dict[str, Any]) -> OntologyVersion:
    return OntologyVersion(
        id=d["id"],
        ontology_id=d.get("ontology_id", ""),
        revision=d.get("revision", 0),
        validation_mode=d.get("validation_mode", ""),
        document=parse_ontology_document(d.get("document")),
        schema_hash=d.get("schema_hash"),
        created_by=d.get("created_by"),
        created_at=d.get("created_at"),
        message=d.get("message"),
    )


def parse_ontology(d: dict[str, Any]) -> Ontology:
    r = d.get("record") or {}
    return Ontology(
        record=OntologyRecord(
            id=r.get("id", ""),
            name=r.get("name", ""),
            description=r.get("description"),
            workspace_id=r.get("workspace_id"),
            is_system=bool(r.get("is_system", False)),
            source_sha=r.get("source_sha"),
            created_by=r.get("created_by"),
            created_at=r.get("created_at"),
            deleted_at=r.get("deleted_at"),
        ),
        versions=[parse_ontology_version(v) for v in _items(d, "versions")],
    )


def parse_active_ontology(d: dict[str, Any]) -> ActiveOntology:
    document = parse_ontology_document(d.get("document"))
    v = d.get("version")
    if not isinstance(v, dict):
        return ActiveOntology(document=document)
    return ActiveOntology(
        document=document,
        validation_mode=v.get("validation_mode"),
        revision=v.get("revision"),
        ontology_id=v.get("ontology_id"),
        version_id=v.get("id"),
        schema_hash=v.get("schema_hash"),
    )


def parse_ontology_import(d: dict[str, Any]) -> OntologyImportResult:
    return OntologyImportResult(
        document=parse_ontology_document(d.get("document")),
        warnings=[
            ImportWarning(code=w.get("code"), message=w.get("message"), path=w.get("path"))
            for w in _items(d, "warnings")
        ],
        detected_format=d.get("detected_format"),
        suggested_name=d.get("suggested_name"),
    )


def parse_ontology_diff(d: dict[str, Any]) -> OntologyDiff:
    types = d.get("entity_types") or {}
    relationships = d.get("relationships") or {}
    mode = d.get("mode_change")
    return OntologyDiff(
        from_revision=d.get("from_revision"),
        to_revision=d.get("to_revision"),
        entity_types=EntityTypeDiff(
            added=[parse_entity_type_def(e) for e in _items(types, "added")],
            removed=[parse_entity_type_def(e) for e in _items(types, "removed")],
            modified=[
                EntityTypeChange(label=m.get("label", ""), fields=list(m.get("fields") or []))
                for m in _items(types, "modified")
            ],
            renamed=[
                TypeRename(from_=r.get("from_", ""), to=r.get("to", ""))
                for r in _items(types, "renamed")
            ],
        ),
        relationships=RelationshipDiff(
            added=[parse_relationship_def(r) for r in _items(relationships, "added")],
            removed=[parse_relationship_def(r) for r in _items(relationships, "removed")],
        ),
        mode_change=ModeChange(from_=mode.get("from_", ""), to=mode.get("to", ""))
        if isinstance(mode, dict)
        else None,
    )


def _parse_migration_spec(d: dict[str, Any]) -> MigrationSpec:
    return MigrationSpec(
        from_version_id=d.get("from_version_id"),
        to_version_id=d.get("to_version_id"),
        type_mappings=[
            TypeMapping(
                from_=m.get("from_", ""),
                to=m.get("to", ""),
                match_by=m.get("match_by"),
                to_pole=m.get("to_pole"),
            )
            for m in _items(d, "type_mappings")
        ],
        dry_run=d.get("dry_run"),
        batch_size=d.get("batch_size"),
        dedup_by_name=d.get("dedup_by_name"),
    )


def parse_migration_job(d: dict[str, Any]) -> MigrationJob:
    spec = d.get("spec")
    return MigrationJob(
        id=d["id"],
        ontology_id=d.get("ontology_id"),
        workspace_id=d.get("workspace_id"),
        status=d.get("status"),
        total=d.get("total"),
        processed=d.get("processed"),
        errored=d.get("errored"),
        error_message=d.get("error_message"),
        spec=_parse_migration_spec(spec) if isinstance(spec, dict) else None,
        created_at=d.get("created_at"),
        updated_at=d.get("updated_at"),
        started_at=d.get("started_at"),
        completed_at=d.get("completed_at"),
        created_by=d.get("created_by"),
    )


def parse_pending_type(d: dict[str, Any]) -> PendingType:
    return PendingType(
        id=d["id"],
        label=d.get("label", ""),
        status=d.get("status", ""),
        count=d.get("count", 0),
        version_id=d.get("version_id", ""),
        first_seen_entity_id=d.get("first_seen_entity_id", ""),
        first_seen_at=d.get("first_seen_at", ""),
    )


def parse_workspace(d: dict[str, Any]) -> Workspace:
    return Workspace(
        id=d["id"],
        name=d.get("name", ""),
        status=d.get("status"),
        status_message=d.get("status_message"),
        role=d.get("role"),
        db_mode=d.get("db_mode"),
        plan=d.get("plan"),
        created_at=d.get("created_at"),
        managed_db_inactivity_days=d.get("managed_db_inactivity_days"),
        delete_at=d.get("delete_at"),
    )


def parse_provision(d: dict[str, Any]) -> ProvisionResult:
    return ProvisionResult(
        status=d.get("status", ""),
        adopted=d.get("adopted"),
        retry=d.get("retry"),
        message=d.get("message"),
    )


def parse_archive(d: dict[str, Any]) -> WorkspaceArchive:
    return WorkspaceArchive(
        id=d["id"],
        created_at=d.get("created_at"),
        expires_at=d.get("expires_at"),
        nodes=d.get("nodes"),
        relationships=d.get("relationships"),
    )


def parse_member(d: dict[str, Any]) -> WorkspaceMember:
    return WorkspaceMember(
        id=d["id"],
        role=d.get("role"),
        email=d.get("email"),
        name=d.get("name"),
        joined_at=d.get("joined_at"),
    )


def parse_invitation(d: dict[str, Any]) -> WorkspaceInvitation:
    return WorkspaceInvitation(
        id=d["id"],
        workspace_id=d.get("workspace_id", ""),
        role=d.get("role", ""),
        status=d.get("status", ""),
        workspace_name=d.get("workspace_name"),
        email=d.get("email"),
        invitee_user_id=d.get("invitee_user_id"),
        invited_by=d.get("invited_by"),
        invited_by_name=d.get("invited_by_name"),
        created_at=d.get("created_at"),
        expires_at=d.get("expires_at"),
    )


def parse_member_invite(d: dict[str, Any]) -> MemberInvite:
    invitation = d.get("invitation")
    return MemberInvite(
        status=d.get("status", ""),
        invitation=parse_invitation(invitation) if invitation else None,
        invite_token=d.get("invite_token"),
        invite_url=d.get("invite_url"),
    )


def _parse_connection(d: dict[str, Any] | None) -> DatabaseConnection | None:
    if d is None:
        return None
    return DatabaseConnection(
        uri=d.get("uri"),
        database=d.get("database"),
        username=d.get("username"),
        password=d.get("password"),
    )


def parse_database_config(d: dict[str, Any]) -> DatabaseConfig:
    connections = d.get("connections")
    return DatabaseConfig(
        mode=d.get("mode", ""),
        connection=_parse_connection(d.get("connection")),
        connections=DatabaseConnections(rw=_parse_connection(connections.get("rw")))
        if connections is not None
        else None,
    )


def parse_database_switch(d: dict[str, Any]) -> DatabaseSwitch:
    return DatabaseSwitch(
        mode=d.get("mode", ""),
        status=d.get("status"),
        reused=d.get("reused"),
        retry=d.get("retry"),
        message=d.get("message"),
    )


def parse_connection_test(d: dict[str, Any]) -> DatabaseConnectionTest:
    return DatabaseConnectionTest(success=bool(d.get("success")), error=d.get("error"))


def parse_resolution_config(d: dict[str, Any]) -> ResolutionConfig:
    return ResolutionConfig(
        enabled=d.get("enabled"),
        auto_merge_threshold=d.get("auto_merge_threshold"),
        review_threshold=d.get("review_threshold"),
        embedding_weight=d.get("embedding_weight"),
        fuzzy_weight=d.get("fuzzy_weight"),
        fuzzy_min_score=d.get("fuzzy_min_score"),
        semantic_min_score=d.get("semantic_min_score"),
        top_k=d.get("top_k"),
        type_strict=d.get("type_strict"),
        coref_merge=d.get("coref_merge"),
        vector_overfetch=d.get("vector_overfetch"),
    )


def parse_relations_config(d: dict[str, Any]) -> RelationsConfig:
    return RelationsConfig(
        enabled=d.get("enabled"),
        allowed_types=d.get("allowed_types"),
        fallback_type=d.get("fallback_type"),
        min_confidence=d.get("min_confidence"),
        custom_descriptions=d.get("custom_descriptions"),
        ontology_types=d.get("ontology_types"),
        effective_allowed_types=d.get("effective_allowed_types"),
    )


T = TypeVar("T")


def _build(cls: type[T], d: dict[str, Any], **nested: Callable[[dict[str, Any]], Any]) -> T:
    """``cls`` from a route's result, whose keys are its fields. A None leaves
    the field's default, and ``nested`` builds the object, or each object of
    the list, under its field."""
    values: dict[str, Any] = {}
    for name, value in d.items():
        if value is None:
            continue
        build = nested.get(name)
        if build is not None:
            value = [build(item) for item in value] if isinstance(value, list) else build(value)
        values[name] = value
    return cls(**values)


def _of(cls: type[T], **nested: Callable[[dict[str, Any]], Any]) -> Callable[[dict[str, Any]], T]:
    return lambda d: _build(cls, d, **nested)


parse_skill_capabilities = _of(SkillCapabilities)
parse_skill_run_started = _of(SkillRunStarted)
parse_generate_skill_result = _of(GenerateSkillResult)
parse_extract_subprocedure_result = _of(ExtractSubprocedureResult)
parse_skill_run = _of(SkillRun, suggest_split=_of(SkillSplitSuggestion))
parse_skill_summary = _of(SkillSummary)
parse_skill_detail = _of(
    SkillDetail,
    skill=_of(Skill, quality_report=_of(SkillQualityFinding)),
    versions=_of(SkillVersion),
    steps=_of(SkillStep, grounded=_of(SkillGroundingRef)),
)
parse_review_skill_result = _of(ReviewSkillResult)
parse_publish_skill_result = _of(PublishSkillResult)
parse_delete_skill_result = _of(DeleteSkillResult)
parse_published_skills = _of(PublishedSkills, skills=_of(PublishedSkill))
parse_skill_verification = _of(SkillVerification)
parse_skill_provenance = _of(
    SkillProvenance,
    claims=_of(SkillClaimProvenance, grounded_in=_of(SkillProvenanceSource)),
    steps=_of(SkillStepProvenance, grounded_in=_of(SkillProvenanceSource)),
)
parse_skill_drift_report = _of(
    SkillDriftReport,
    stale_claims=_of(SkillStaleEntry),
    stale_steps=_of(SkillStaleEntry),
    contradicted_steps=_of(SkillContradiction),
)
_overlap_group = _of(SkillOverlapGroup, sample_sources=_of(SkillSourceRef))
parse_skill_governance = _of(
    SkillGovernance,
    ungrounded_steps=_of(SkillUngroundedStep),
    missing_validation=_of(SkillRef),
    reuse_candidates=_overlap_group,
    duplicate_skills=_overlap_group,
    drifted=_of(SkillDriftedRef),
)
parse_skill_edit_preview = _of(SkillEditPreview, steps=_of(SkillEditStep))
parse_review_page = _of(ReviewPage, pairs=_of(ReviewPair))
parse_review_stats = _of(
    ReviewStats,
    counts=_of(ReviewCounts),
    top_type_conflicts=_of(ReviewTypeConflict),
    confidence_distribution=_of(ReviewConfidenceBucket),
)
parse_review_decision = _of(ReviewDecision)
parse_reopened_review = _of(ReopenedReview)
