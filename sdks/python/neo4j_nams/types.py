"""Canonical types — snake_case throughout (matches the TCK Pydantic models)."""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Literal

MessageRole = Literal["user", "assistant", "system"]
ToolCallStatus = Literal["pending", "success", "failure", "error", "timeout", "cancelled"]
# A workspace key is bound to one workspace; an admin key acts on the whole
# account; a lifecycle key creates, provisions and deletes workspaces, and
# creates workspace keys for them, but reads and writes no memory.
ApiKeyCategory = Literal["workspace", "admin", "lifecycle"]
# What a conversation delete also removes: what was extracted only from it.
ConversationPurge = Literal["extracted"]
# Where entity extraction stands for a message: done and skipped are final.
ExtractionState = Literal["pending", "processing", "done", "error", "skipped"]
# The field that long_term.list_entities orders by.
EntitySort = Literal["name", "type", "confidence", "updatedAt"]
# The direction of the sort of long_term.list_entities.
SortOrder = Literal["asc", "desc"]


@dataclass
class Message:
    id: str
    role: str
    content: str
    timestamp: str = ""
    embedding: list[float] | None = None
    metadata: dict[str, str] = field(default_factory=dict)
    conversation_id: str | None = None


@dataclass
class Conversation:
    id: str
    session_id: str = ""
    messages: list[Message] = field(default_factory=list)
    title: str | None = None
    created_at: str = ""
    updated_at: str | None = None
    workspace_id: str | None = None
    user_id: str | None = None
    metadata: dict[str, str] | None = None
    # get_conversation over REST: NAMS returned as many messages as the limit
    # (50 when none is given), so older messages may exist. NAMS returns only
    # the newest 200 messages of a conversation. None on the bridge transport.
    truncated: bool | None = None


@dataclass
class ConversationPage:
    """One page of ``short_term.list_conversations``."""

    conversations: list[Conversation] = field(default_factory=list)
    # Pass as ``cursor`` to read the next page; None when there are no more.
    next_cursor: str | None = None


@dataclass
class MessageExtractionStatus:
    """Entity extraction for one message of a conversation."""

    id: str
    role: str
    status: ExtractionState
    # When extraction last ran on the message; None before the first run.
    last_run_at: str | None = None
    attempts: int = 0
    # Why the last run failed; None unless status is ``error``.
    error: str | None = None


@dataclass
class ExtractionStatus:
    """The result of ``short_term.get_extraction_status``."""

    # The conversation's messages, oldest first.
    messages: list[MessageExtractionStatus] = field(default_factory=list)
    # The number of messages in each status that at least one message has.
    summary: dict[str, int] = field(default_factory=dict)


@dataclass
class PurgeCounts:
    """What a purge removed beyond the conversation's own content."""

    entities: int = 0
    relationships: int = 0
    aliases: int = 0


@dataclass
class DeleteConversationResult:
    """The result of ``short_term.delete_conversation``."""

    # Set when the delete asked for a purge.
    purged: PurgeCounts | None = None


@dataclass
class SessionInfo:
    session_id: str
    message_count: int = 0
    created_at: str = ""
    updated_at: str | None = None


@dataclass
class Observation:
    id: str
    conversation_id: str
    content: str
    window_start: str | None = None
    window_end: str | None = None
    source_msg_ids: list[str] | None = None
    created_at: str = ""


@dataclass
class Reflection:
    id: str
    conversation_id: str
    content: str
    source_obs_ids: list[str] | None = None
    superseded_by_id: str | None = None
    created_at: str = ""


@dataclass
class ConversationContext:
    reflections: list[Reflection] = field(default_factory=list)
    observations: list[Observation] = field(default_factory=list)
    recent_messages: list[Message] = field(default_factory=list)


@dataclass
class BulkMessageInput:
    role: str
    content: str
    metadata: dict[str, str] | None = None


@dataclass
class EntityRelationshipRef:
    id: str
    type: str
    target_id: str
    target_name: str | None = None
    properties: dict[str, Any] | None = None
    direction: str | None = None


@dataclass
class EntityResolution:
    """How NAMS resolved the name that ``add_entity`` sent."""

    outcome: str
    merged_into: str
    confidence: float | None = None


@dataclass
class Entity:
    id: str
    name: str
    type: str
    subtype: str | None = None
    description: str | None = None
    embedding: list[float] | None = None
    canonical_name: str | None = None
    created_at: str = ""
    updated_at: str | None = None
    confidence: float | None = None
    source_stage: str | None = None
    relationships: list[EntityRelationshipRef] | None = None
    # Set by add_entity when NAMS merged the entity it sent onto an existing one.
    resolution: EntityResolution | None = None
    # The user whose memory holds the entity; None for a shared entity.
    user_id: str | None = None


@dataclass
class EntityMention:
    conversation_id: str
    message_id: str | None
    content: str
    timestamp: str


@dataclass
class EntityHistory:
    entity_id: str
    mentions: list[EntityMention] = field(default_factory=list)


@dataclass
class EntityGraphNode:
    id: str
    name: str
    type: str


@dataclass
class EntityGraphEdge:
    id: str
    source: str
    target: str
    type: str


@dataclass
class EntityGraph:
    nodes: list[EntityGraphNode] = field(default_factory=list)
    edges: list[EntityGraphEdge] = field(default_factory=list)
    # NAMS returned as many nodes as the limit (250 when none is given), so the
    # graph may have more: narrow it by type or time to see the rest. None on
    # the bridge transport.
    truncated: bool | None = None


@dataclass
class UserMemoryCounts:
    conversations: int = 0
    messages: int = 0
    entities: int = 0
    # Relationships between entities, not the links from an entity to the
    # messages it was extracted from.
    relationships: int = 0
    aliases: int = 0
    observations: int = 0
    reflections: int = 0
    reasoning_traces: int = 0
    agent_steps: int = 0
    tool_calls: int = 0


@dataclass
class UserMemoryDeletion:
    """The result of ``delete_user_memory``: what every call it sent deleted."""

    user_id: str
    deleted: UserMemoryCounts = field(default_factory=UserMemoryCounts)


@dataclass
class EntityPage:
    """One page of ``long_term.list_entities``."""

    entities: list[Entity] = field(default_factory=list)
    # Pass as ``cursor`` to read the next page; None when there are no more.
    # NAMS sets it whenever the page is full, so the page after a full last
    # one is empty. None on the bridge transport.
    next_cursor: str | None = None


@dataclass
class RelatedEntity(Entity):
    """An entity that ``long_term.get_related_entities`` reached."""

    # The length of its shortest path from the start entity. None on the
    # bridge transport.
    hops: int | None = None


@dataclass
class RelatedEntityList:
    """The result of ``long_term.get_related_entities``, nearest first on the
    hosted service."""

    entities: list[RelatedEntity] = field(default_factory=list)
    # NAMS reached more entities than the limit. None on the bridge transport.
    truncated: bool | None = None


@dataclass
class NewEntity:
    """An entity of ``long_term.bulk_add_entities``."""

    name: str
    type: str
    description: str | None = None
    # Typed property values, with their keys as written; string values only.
    properties: dict[str, str] | None = None
    # The user whose memory the entity belongs to; None for a shared entity.
    user_id: str | None = None


@dataclass
class BulkEntityOutcome:
    """What NAMS did with one entity of a bulk add, at its ``index`` in the list sent."""

    index: int
    name: str
    type: str
    # For ``merged``, the id of the entity it was merged into. None when it failed.
    id: str | None = None
    # ``created``, ``merged`` or ``review_pending``; None when it failed.
    resolution: str | None = None
    merged_into: str | None = None
    # For ``review_pending``: the entity that NAMS queued it for review against.
    duplicate_of: str | None = None
    user_id: str | None = None
    # Why NAMS did not write it.
    error: str | None = None


@dataclass
class BulkEntitiesResult:
    """The result of ``long_term.bulk_add_entities``: one outcome per entity sent."""

    created: int = 0
    merged: int = 0
    review_pending: int = 0
    failed: int = 0
    results: list[BulkEntityOutcome] = field(default_factory=list)


@dataclass
class NewRelationship:
    """A relationship of ``long_term.bulk_add_relationships``."""

    source_id: str
    target_id: str
    relationship_type: str
    # Above 0 up to 1; NAMS takes 1 when it is None. One of 0 or below or
    # above 1 fails the whole bulk add before any request.
    confidence: float | None = None
    properties: dict[str, Any] | None = None
    # The user whose memory both entities must belong to.
    user_id: str | None = None


@dataclass
class BulkRelationshipOutcome:
    """What NAMS did with one relationship of a bulk add, at its ``index`` in the list sent."""

    index: int
    source_id: str
    target_id: str
    # None when it failed.
    id: str | None = None
    relationship_type: str | None = None
    # The type as the caller wrote it, when NAMS stored the relationship under
    # its fallback type.
    predicate: str | None = None
    confidence: float | None = None
    # False when NAMS asserted a relationship that already existed, or did not write it.
    created: bool = False
    # Why NAMS did not write it.
    error: str | None = None


@dataclass
class BulkRelationshipsResult:
    """The result of ``long_term.bulk_add_relationships``: one outcome per relationship sent."""

    created: int = 0
    # Relationships that already existed, and that NAMS asserted again.
    reasserted: int = 0
    failed: int = 0
    results: list[BulkRelationshipOutcome] = field(default_factory=list)


@dataclass
class ExpandedNode:
    """A node of any memory label: an Entity, a Message, a ReasoningTrace and so on."""

    id: str
    labels: list[str] = field(default_factory=list)
    # The node's properties as NAMS stores them, with their keys as written.
    properties: dict[str, Any] = field(default_factory=dict)


@dataclass
class ExpandedEdge:
    # Stable across calls: the same edge has the same id in every expansion.
    id: str
    source_id: str
    target_id: str
    type: str
    legacy_type: str | None = None
    confidence: float | None = None
    method: str | None = None
    # The type as the caller wrote it, when NAMS stored the relationship under
    # its fallback type.
    predicate: str | None = None
    # The messages that the relationship was extracted from.
    source_message_count: int | None = None


@dataclass
class ExpandedGraph:
    """The result of ``long_term.expand_graph``."""

    # The new neighbours, nearest first and then most recently updated.
    nodes: list[ExpandedNode] = field(default_factory=list)
    # Every relationship among the node, the loaded ids and the new neighbours.
    edges: list[ExpandedEdge] = field(default_factory=list)
    # NAMS found more new neighbours than it returned: total is above shown.
    truncated: bool = False
    total: int = 0
    # The new neighbours that NAMS returned, 200 at most.
    shown: int = 0


@dataclass
class EntityFeedbackResult:
    id: str
    updated: bool


@dataclass
class EntityMergeResult:
    source_id: str
    target_id: str
    status: str


@dataclass
class Preference:
    id: str
    category: str
    preference: str
    context: str | None = None
    embedding: list[float] | None = None


@dataclass
class Fact:
    id: str
    subject: str
    predicate: str
    object: str
    embedding: list[float] | None = None


@dataclass
class Relationship:
    id: str
    source_id: str
    target_id: str
    relationship_type: str
    properties: dict[str, Any] | None = None
    # The type as the caller wrote it, when NAMS stored the relationship under
    # its fallback type.
    predicate: str | None = None
    confidence: float | None = None
    # False when NAMS re-asserted a relationship that already existed.
    created: bool | None = None


@dataclass
class ToolCall:
    id: str
    tool_name: str
    # The bridge's arguments and result; on REST, NAMS's text is in input and output.
    arguments: dict[str, Any] = field(default_factory=dict)
    result: Any = None
    status: str = "success"
    duration_ms: int | None = None
    error: str | None = None
    input: str | None = None
    output: str | None = None
    created_at: str | None = None


@dataclass
class ReasoningStep:
    id: str
    trace_id: str = ""
    step_number: int = 0
    thought: str | None = None
    action: str | None = None
    observation: str | None = None
    tool_calls: list[ToolCall] = field(default_factory=list)
    # NAMS sends these, and the bridge protocol has no such fields.
    session_id: str | None = None
    metadata: dict[str, str] | None = None
    created_at: str | None = None


@dataclass
class StepMatch:
    """A step that ``reasoning.search_steps`` found, with what the search adds
    beside it: its score (None for a text match), and its trace's task,
    outcome and success (None for a step recorded without a trace)."""

    step: ReasoningStep
    score: float | None = None
    task: str | None = None
    outcome: str | None = None
    success: bool | None = None


@dataclass
class ReasoningTrace:
    id: str
    session_id: str = ""
    task: str = ""
    steps: list[ReasoningStep] = field(default_factory=list)
    outcome: str | None = None
    success: bool | None = None
    started_at: str = ""
    completed_at: str | None = None
    # NAMS sends these, and the bridge protocol has no such fields.
    user_id: str | None = None
    error_kind: str | None = None
    metrics: dict[str, float] | None = None
    metadata: dict[str, str] | None = None
    score: float | None = None
    updated_at: str | None = None


@dataclass
class TracePage:
    """One page of ``reasoning.list_traces``."""

    traces: list[ReasoningTrace] = field(default_factory=list)
    # More traces follow this page, on REST; None on the bridge.
    has_more: bool | None = None


@dataclass
class ToolStats:
    name: str
    total_calls: int = 0
    successful_calls: int = 0
    failed_calls: int = 0
    success_rate: float = 0.0
    avg_duration_ms: float | None = None
    # NAMS sends it; the bridge protocol has no such field.
    last_used_at: str | None = None


@dataclass
class AgentStep:
    id: str
    conversation_id: str
    reasoning: str
    action_taken: str
    result: str | None = None
    created_at: str = ""
    # The trace NAMS recorded the step under, and its place there; None
    # without one and on the bridge.
    trace_id: str | None = None
    step_number: int | None = None


@dataclass
class AgentStepExplanation:
    id: str
    conversation_id: str
    reasoning: str
    action_taken: str
    result: str | None = None
    created_at: str = ""
    tool_calls: list[ToolCall] = field(default_factory=list)
    influenced_entities: list[Entity] = field(default_factory=list)


@dataclass
class ConversationTrace:
    conversation_id: str
    steps: list[AgentStep] = field(default_factory=list)
    tool_calls: list[ToolCall] = field(default_factory=list)


@dataclass
class EntityProvenance:
    entity_id: str
    steps: list[AgentStep] = field(default_factory=list)


@dataclass
class CypherResult:
    columns: list[str] = field(default_factory=list)
    rows: list[list[Any]] = field(default_factory=list)
    stats: dict[str, Any] | None = None
    # The offset of this page's first row (hosted service).
    offset: int | None = None
    # Rows exist past this page (hosted service).
    has_more: bool | None = None
    # The offset of the next page; None when there is none, or when it is past
    # the deepest row that NAMS serves (10,000).
    next_offset: int | None = None


@dataclass
class ApiKey:
    id: str
    label: str
    # The workspace a workspace key is bound to; None or empty for another key.
    workspace_id: str | None = None
    created_at: str | None = None
    # Empty for a legacy key, which NAMS treats as holding every scope.
    scopes: list[str] = field(default_factory=list)
    expires_at: str | None = None
    # Set on a key that create_api_key returns.
    category: ApiKeyCategory | None = None
    revoked_at: str | None = None
    # The plaintext: set only when the key is created, rotated or revealed.
    key: str | None = None


@dataclass
class AccessTokenPair:
    access_token: str
    refresh_token: str
    expires_in: int | None = None
    """The access token's lifetime in seconds. NAMS does not send it."""


# ---- Ontologies -------------------------------------------------------------


@dataclass
class PropertyDef:
    name: str
    # string | datetime | date | float | integer
    type: str
    required: bool | None = None
    unique: bool | None = None
    enum: list[str] | None = None
    # Values are transformed by the workspace's PII action wherever they flow.
    pii: bool | None = None
    # Any JSON value, passed as it is.
    default: Any = None


@dataclass
class EntityTypeDef:
    label: str
    # PERSON | ORGANIZATION | LOCATION | EVENT | OBJECT
    pole_type: str
    subtype: str | None = None
    description: str | None = None
    color: str | None = None
    icon: str | None = None
    # Entities of this type are subject to redaction policies.
    pii_sensitive: bool | None = None
    properties: list[PropertyDef] = field(default_factory=list)


@dataclass
class RelationshipDef:
    type: str
    source: str
    target: str
    description: str | None = None
    cardinality: str | None = None
    properties: list[PropertyDef] | None = None


@dataclass
class DomainInfo:
    id: str
    name: str
    description: str | None = None
    tagline: str | None = None
    emoji: str | None = None


@dataclass
class OntologyDocument:
    domain: DomainInfo | None = None
    entity_types: list[EntityTypeDef] = field(default_factory=list)
    relationships: list[RelationshipDef] = field(default_factory=list)
    # Extraction surface form -> declared entity-type label.
    extraction_aliases: dict[str, str] | None = None


@dataclass
class OntologySummary:
    id: str
    name: str
    display_name: str | None = None
    description: str | None = None
    emoji: str | None = None
    tagline: str | None = None
    is_system: bool = False
    current_revision: int | None = None
    is_active: bool = False


@dataclass
class OntologyVersion:
    id: str
    ontology_id: str
    revision: int
    # strict | permissive | review
    validation_mode: str
    document: OntologyDocument | None = None
    schema_hash: str | None = None
    created_by: str | None = None
    created_at: str | None = None
    message: str | None = None


@dataclass
class OntologyRecord:
    id: str
    name: str
    description: str | None = None
    workspace_id: str | None = None
    is_system: bool = False
    source_sha: str | None = None
    created_by: str | None = None
    created_at: str | None = None
    # Set on a deleted ontology.
    deleted_at: str | None = None


@dataclass
class Ontology:
    record: OntologyRecord
    versions: list[OntologyVersion] = field(default_factory=list)


@dataclass
class ActiveOntology:
    """The active document and the version it is bound to, which can be older
    than the ontology's latest revision. ``document`` is None when NAMS sends
    no ontology."""

    document: OntologyDocument | None = None
    validation_mode: str | None = None
    revision: int | None = None
    ontology_id: str | None = None
    version_id: str | None = None
    schema_hash: str | None = None


@dataclass
class ImportWarning:
    code: str | None = None
    message: str | None = None
    path: str | None = None


@dataclass
class OntologyImportResult:
    """A draft converted from an external format; NAMS does not store it."""

    document: OntologyDocument | None = None
    warnings: list[ImportWarning] = field(default_factory=list)
    detected_format: str | None = None
    suggested_name: str | None = None


@dataclass
class EntityTypeChange:
    label: str
    # The names of the fields that changed.
    fields: list[str] = field(default_factory=list)


@dataclass
class TypeRename:
    from_: str
    to: str


@dataclass
class EntityTypeDiff:
    added: list[EntityTypeDef] = field(default_factory=list)
    removed: list[EntityTypeDef] = field(default_factory=list)
    modified: list[EntityTypeChange] = field(default_factory=list)
    renamed: list[TypeRename] = field(default_factory=list)


@dataclass
class RelationshipDiff:
    added: list[RelationshipDef] = field(default_factory=list)
    removed: list[RelationshipDef] = field(default_factory=list)


@dataclass
class ModeChange:
    from_: str
    to: str


@dataclass
class OntologyDiff:
    from_revision: int | None = None
    to_revision: int | None = None
    entity_types: EntityTypeDiff = field(default_factory=EntityTypeDiff)
    relationships: RelationshipDiff = field(default_factory=RelationshipDiff)
    # None when the validation mode did not change.
    mode_change: ModeChange | None = None


@dataclass
class TypeMapping:
    from_: str
    to: str
    # "label" (the default) matches nodes by label; "property" by Entity.type.
    match_by: str | None = None
    # The POLE base label to add in property mode.
    to_pole: str | None = None


@dataclass
class MigrationSpec:
    from_version_id: str | None = None
    to_version_id: str | None = None
    type_mappings: list[TypeMapping] = field(default_factory=list)
    dry_run: bool | None = None
    batch_size: int | None = None
    dedup_by_name: bool | None = None


@dataclass
class MigrationJob:
    """An asynchronous label-rename migration."""

    id: str
    ontology_id: str | None = None
    workspace_id: str | None = None
    # pending | running | completed | failed | paused
    status: str | None = None
    total: int | None = None
    processed: int | None = None
    errored: int | None = None
    error_message: str | None = None
    spec: MigrationSpec | None = None
    created_at: str | None = None
    updated_at: str | None = None
    started_at: str | None = None
    completed_at: str | None = None
    created_by: str | None = None


@dataclass
class PendingType:
    """A type that extraction met and the ontology version did not declare, in
    the ontology's review queue."""

    id: str
    # The type as extraction named it.
    label: str
    # pending | review | rejected | mapped, as NAMS names it; a status that NAMS
    # adds reads as it is.
    status: str
    # How many times extraction has met the type.
    count: int
    # The ontology version that extraction met the type under.
    version_id: str
    first_seen_entity_id: str
    first_seen_at: str


# What a skill distillation reads from the workspace's memory.
SkillScopeType = Literal[
    "workspace", "conversations", "traces", "entity", "ontology_class", "time"
]
SkillReviewDecision = Literal["approve", "reject"]
SkillProcedureFormat = Literal["graph", "prose"]


@dataclass
class SkillScope:
    """The slice of memory that ``skills.generate`` distills. Each type but
    ``workspace`` needs its field: ``conversation_ids``, ``trace_ids``
    (reasoning traces, their steps and the messages they brought),
    ``entity_id``, ``ontology_class``, or ``from_`` and ``to`` (ISO 8601)."""

    type: SkillScopeType
    # Reads only this user's memory; composes with any type.
    user_id: str | None = None
    conversation_ids: list[str] | None = None
    trace_ids: list[str] | None = None
    entity_id: str | None = None
    ontology_class: str | None = None
    from_: str | None = None
    to: str | None = None
    # Narrows a re-distill to one community of steps.
    focus_entity_ids: list[str] | None = None


# Each Skills result has the fields that the pinned spec declares. A field
# that NAMS sends as null, or leaves out, is None.


@dataclass
class SkillCapabilities:
    """The skill features that this NAMS enables, and the publish thresholds."""

    # Skill generation; when off, the calls that start a run fail with HTTP 501.
    distillation: bool = False
    # Extracting steps into a sub-procedure.
    composition: bool = False
    autosuggest: bool = False
    # An attestation key is configured, so publishing signs the version.
    attestation_configured: bool = False
    # The lowest grounding and coverage scores that a distilled version can have.
    grounding_threshold: float = 0.0
    coverage_threshold: float = 0.0


@dataclass
class SkillRunStarted:
    """A run that NAMS queued: follow it with ``skills.get_run``."""

    run_id: str = ""
    status: str = ""


@dataclass
class GenerateSkillResult(SkillRunStarted):
    # The same scope and skill were sent less than two minutes before, and
    # that run has not finished: run_id is that run, and status its status.
    deduplicated: bool | None = None


@dataclass
class ExtractSubprocedureResult(SkillRunStarted):
    # The steps that the run lifts out, as requested.
    compose_step_ids: list[str] = field(default_factory=list)


@dataclass
class SkillSplitSuggestion:
    """A sub-scope to distill on its own: its ids are a scope for ``skills.generate``."""

    label: str = ""
    conversation_ids: list[str] = field(default_factory=list)
    focus_entity_ids: list[str] = field(default_factory=list)


@dataclass
class SkillRun:
    """A distillation, scan, edit or extraction run."""

    id: str = ""
    # queued, snapshot_pinned, extracting, synthesizing, validating or
    # packaging while the run works; then succeeded or failed, or done for a scan.
    status: str = ""
    # Percent done, from 0 to 100.
    progress: int = 0
    # Why the run failed; empty when it succeeded.
    error: str | None = None
    # For a new skill, empty until the run succeeds.
    skill_id: str | None = None
    skill_version_id: str | None = None
    grounding_score: float | None = None
    coverage_score: float | None = None
    # The quality gate that failed the run, such as multi_procedure; empty otherwise.
    fail_code: str = ""
    # The candidates of a scan, or the procedures that a multi_procedure run found.
    suggest_split: list[SkillSplitSuggestion] | None = None
    suggest_split_json: str | None = None
    # The run's scope as JSON text; None for an edit, extraction or repair run.
    scope_json: str | None = None
    created_at: str = ""
    completed_at: str | None = None
    # distill or scan.
    kind: str = ""
    batch_id: str | None = None


@dataclass
class SkillSummary:
    """A skill with a summary of its latest version."""

    id: str = ""
    name: str = ""
    description: str = ""
    # draft, in_review or published.
    status: str = ""
    latest_version_id: str = ""
    updated_at: str = ""
    # The latest version's number, score and review status; None when that
    # version is missing.
    latest_version: str | None = None
    grounding_score: float | None = None
    review_status: str | None = None
    attested: bool = False
    # current, drifted, or unknown until the drift check has run.
    drift_status: str = ""
    # What the last drift check found; None before the first.
    drift_stale_claims: int | None = None
    drift_checked_at: str | None = None


@dataclass
class SkillQualityFinding:
    severity: str = ""
    code: str = ""
    message: str = ""


@dataclass
class Skill:
    """A skill and its served version: the published one, else the latest. The
    served version's fields are None when that version is missing."""

    id: str = ""
    name: str = ""
    description: str = ""
    status: str = ""
    latest_version_id: str = ""
    # None until the skill is published.
    published_version_id: str | None = None
    served_version_id: str | None = None
    # The served version's SKILL.md.
    skill_md: str | None = None
    # graph or prose.
    procedure_format: str = ""
    # graph, prose or auto; empty when the version does not record it.
    requested_procedure_format: str = ""
    # Why a requested graph became prose; empty otherwise.
    procedure_degrade_reason: str = ""
    coherence_score: float | None = None
    coherence_communities: int = 0
    coherence_cluster_conv_ids: list[str] = field(default_factory=list)
    attested: bool = False
    leading_word: str | None = None
    quality_report: list[SkillQualityFinding] | None = None
    drift_status: str = ""
    drift_stale_claims: int | None = None
    drift_checked_at: str | None = None
    created_at: str = ""
    updated_at: str = ""


@dataclass
class SkillVersion:
    id: str = ""
    version: str = ""
    grounding_score: float = 0.0
    coverage_score: float = 0.0
    # pending, approved or rejected.
    review_status: str = ""
    # None until the version is reviewed.
    review_feedback: str | None = None
    spec_lint_status: str = ""
    pii_scan_status: str = ""
    # The number of PII matches redacted from the version.
    pii_findings: int = 0
    digest: str = ""
    attested: bool = False
    distilled_at: str = ""
    # None until the version is published.
    published_at: str | None = None


@dataclass
class SkillGroundingRef:
    """A node that a skill step is grounded in; kind is its label."""

    id: str = ""
    kind: str = ""


@dataclass
class SkillStep:
    """A step of a skill's procedure."""

    id: str = ""
    name: str = ""
    description: str = ""
    # script, description, or call, which runs another skill.
    kind: str = ""
    # Empty but for a script step.
    tool: str = ""
    inputs: list[str] = field(default_factory=list)
    outputs: list[str] = field(default_factory=list)
    expect_status: str = ""
    completion_criterion: str = ""
    position: int = 0
    depends_on: list[str] = field(default_factory=list)
    branch_type: str = ""
    # The guard of a one_of or retry branch; empty otherwise.
    condition: str = ""
    grounded: list[SkillGroundingRef] = field(default_factory=list)


@dataclass
class SkillDetail:
    """A skill, every version of it (the newest first), and its served
    version's steps, in order."""

    skill: Skill = field(default_factory=Skill)
    versions: list[SkillVersion] = field(default_factory=list)
    steps: list[SkillStep] = field(default_factory=list)


@dataclass
class ReviewSkillResult:
    # approved or rejected.
    review_status: str = ""
    skill_id: str = ""


@dataclass
class PublishSkillResult:
    status: str = ""
    skill_id: str = ""
    # False when NAMS has no attestation key, or signing failed.
    attested: bool = False


@dataclass
class DeleteSkillResult:
    status: str = ""
    skill_id: str = ""


@dataclass
class PublishedSkill:
    """A published skill of the discovery manifest, as its served version."""

    name: str = ""
    type: str = ""
    description: str = ""
    version: str = ""
    digest: str = ""
    procedure_format: str = ""
    attested: bool = False
    download_url: str = ""
    explain_url: str = ""


@dataclass
class PublishedSkills:
    """The workspace's published skills as an agentskills.io discovery manifest."""

    # The manifest's $schema.
    schema: str = ""
    workspace_id: str = ""
    skills: list[PublishedSkill] = field(default_factory=list)


@dataclass
class SkillVerification:
    """A verified attestation has version_id, digest and workspace_id; one that
    is not has reason."""

    verified: bool = False
    reason: str | None = None
    version_id: str | None = None
    digest: str | None = None
    workspace_id: str | None = None


@dataclass
class SkillProvenanceSource:
    """A node that grounds a claim or a step, with its text, PII redacted."""

    id: str = ""
    kind: str = ""
    summary: str = ""


@dataclass
class SkillClaimProvenance:
    claim_id: str = ""
    # procedure, domain_model, exemplar, success_criteria or anti_pattern.
    component: str = ""
    text: str = ""
    grounded_in: list[SkillProvenanceSource] = field(default_factory=list)


@dataclass
class SkillStepProvenance:
    step_id: str = ""
    name: str = ""
    kind: str = ""
    tool: str = ""
    completion_criterion: str = ""
    grounded_in: list[SkillProvenanceSource] = field(default_factory=list)


@dataclass
class SkillProvenance:
    skill_id: str = ""
    claims: list[SkillClaimProvenance] = field(default_factory=list)
    steps: list[SkillStepProvenance] = field(default_factory=list)


@dataclass
class SkillStaleEntry:
    """A claim (claim_id) or a step (step_id) whose sources were deleted
    (missing_sources) or merged into another node (changed_sources)."""

    claim_id: str | None = None
    step_id: str | None = None
    missing_sources: list[str] | None = None
    changed_sources: list[str] | None = None


@dataclass
class SkillContradiction:
    """A script step whose grounded tool calls no longer end in the status that
    it expects."""

    step_id: str = ""
    expect_status: str = ""
    live_status: str = ""


@dataclass
class SkillDriftReport:
    skill_version_id: str = ""
    # current or drifted.
    status: str = ""
    total_claims: int = 0
    # None when there are none, as are the steps.
    stale_claims: list[SkillStaleEntry] | None = None
    # 0 for a prose skill.
    total_steps: int = 0
    stale_steps: list[SkillStaleEntry] | None = None
    contradicted_steps: list[SkillContradiction] | None = None


@dataclass
class SkillRef:
    skill_id: str = ""
    skill_name: str = ""


@dataclass
class SkillUngroundedStep(SkillRef):
    step_id: str = ""
    step_name: str = ""


@dataclass
class SkillDriftedRef(SkillRef):
    # The stale claims and steps that the last drift check found.
    stale_claims: int = 0


@dataclass
class SkillSourceRef:
    source_id: str = ""
    # The node's label.
    source_label: str = ""


@dataclass
class SkillOverlapGroup:
    """Skills whose steps are grounded in the same sources."""

    skill_ids: list[str] = field(default_factory=list)
    skill_names: list[str] = field(default_factory=list)
    shared_source_count: int = 0
    # Up to five of the shared sources.
    sample_sources: list[SkillSourceRef] = field(default_factory=list)
    # shared_source_count over the source count of the group's smallest skill.
    overlap_ratio: float = 0.0


@dataclass
class SkillGovernance:
    """An audit of the latest version of each skill of the workspace."""

    ungrounded_steps: list[SkillUngroundedStep] = field(default_factory=list)
    # Published skills with no success_criteria component.
    missing_validation: list[SkillRef] = field(default_factory=list)
    # overlap_ratio below 0.8, the highest first.
    reuse_candidates: list[SkillOverlapGroup] = field(default_factory=list)
    # overlap_ratio of 0.8 or more, the highest first.
    duplicate_skills: list[SkillOverlapGroup] = field(default_factory=list)
    drifted: list[SkillDriftedRef] = field(default_factory=list)


SkillEditOpKind = Literal["reorder", "retype", "edit_criterion", "remove"]


@dataclass
class SkillEditOp:
    """One change of an edit, applied in order: reorder needs position, retype
    needs kind (script or description), and edit_criterion needs criterion."""

    op: SkillEditOpKind
    step_id: str
    position: int | None = None
    kind: Literal["script", "description"] | None = None
    criterion: str | None = None


@dataclass
class SkillEditStep:
    """A step of a version with an edit applied."""

    id: str = ""
    kind: str = ""
    position: int = 0
    # None when the step runs after no other.
    depends_on: list[str] | None = None
    branch_type: str = ""
    completion_criterion: str = ""


@dataclass
class SkillEditPreview:
    valid: bool = False
    # What makes the edited procedure invalid; None when it is valid.
    errors: list[str] | None = None
    steps: list[SkillEditStep] = field(default_factory=list)

WorkspaceRole = Literal["owner", "admin", "developer", "viewer"]
# The roles that an invitation can give: an owner is never invited.
InviteRole = Literal["admin", "developer", "viewer"]
DatabaseMode = Literal["managed", "external"]


@dataclass
class Workspace:
    """A workspace. Each method fills the fields that its NAMS operation returns."""

    id: str
    name: str
    # pending, active, restoring or error.
    status: str | None = None
    # Why the workspace is in error.
    status_message: str | None = None
    # The caller's role, from workspace.list.
    role: str | None = None
    # managed or external.
    db_mode: str | None = None
    plan: str | None = None
    created_at: str | None = None
    # Days without activity after which NAMS deletes a managed database, keeping a snapshot.
    managed_db_inactivity_days: int | None = None
    # The time from which NAMS deletes the workspace; None for one that stays.
    delete_at: str | None = None


@dataclass
class ProvisionResult:
    # active, restoring or provisioning.
    status: str
    # Whether NAMS reused a database that it had already started.
    adopted: bool | None = None
    # The database is still starting: call again, and that call continues the work.
    retry: bool | None = None
    message: str | None = None


@dataclass
class WorkspaceArchive:
    """A snapshot of the workspace's database, written when NAMS deleted it for inactivity."""

    id: str
    created_at: str | None = None
    expires_at: str | None = None
    nodes: int | None = None
    relationships: int | None = None


@dataclass
class WorkspaceMember:
    # The member's user id. NAMS may have no role, email, name or join time
    # for a member.
    id: str
    role: str | None
    email: str | None = None
    name: str | None = None
    joined_at: str | None = None


@dataclass
class WorkspaceInvitation:
    id: str
    workspace_id: str
    role: str
    # pending, accepted, declined, revoked or expired.
    status: str
    workspace_name: str | None = None
    # The invitee, by email or by user id.
    email: str | None = None
    invitee_user_id: str | None = None
    invited_by: str | None = None
    invited_by_name: str | None = None
    created_at: str | None = None
    expires_at: str | None = None


@dataclass
class MemberInvite:
    """``invited``, with the invitation, or ``updated`` when the user was a
    member and has the new role."""

    status: str
    invitation: WorkspaceInvitation | None = None
    # Accepts the invitation for whoever holds it: send it only to the invitee.
    invite_token: str | None = None
    invite_url: str | None = None


@dataclass
class DatabaseConnection:
    """A connection to the workspace's database, as NAMS reports it."""

    uri: str | None = None
    database: str | None = None
    username: str | None = None
    # Only workspace.reveal_database_credentials returns it.
    password: str | None = None


@dataclass
class DatabaseConnections:
    rw: DatabaseConnection | None = None


@dataclass
class DatabaseConfig:
    """The workspace's database: ``connections`` for a managed one,
    ``connection`` for an external one."""

    mode: str
    connection: DatabaseConnection | None = None
    connections: DatabaseConnections | None = None


@dataclass
class DatabaseConnectionInput:
    """An external Neo4j. A blank ``database`` is the instance's home database."""

    uri: str
    username: str
    password: str
    database: str | None = None


@dataclass
class DatabaseSwitch:
    """A switch to managed whose database is still starting has ``retry``: the
    workspace is already managed, and ``workspace.provision`` continues the
    work."""

    mode: str
    # active, or provisioning while the managed database starts.
    status: str | None = None
    # Whether a switch to managed reused the workspace's earlier managed database.
    reused: bool | None = None
    retry: bool | None = None
    message: str | None = None


@dataclass
class DatabaseConnectionTest:
    success: bool
    error: str | None = None


@dataclass
class ResolutionConfig:
    """Entity-resolution thresholds."""

    enabled: bool | None = None
    auto_merge_threshold: float | None = None
    review_threshold: float | None = None
    embedding_weight: float | None = None
    fuzzy_weight: float | None = None
    fuzzy_min_score: float | None = None
    semantic_min_score: float | None = None
    top_k: int | None = None
    type_strict: bool | None = None
    # Merge an entity into the one that a coreference resolves it to.
    coref_merge: bool | None = None
    # How many more vector candidates than top_k NAMS reads before it scores them.
    vector_overfetch: int | None = None


@dataclass
class RelationsConfig:
    """The typed-relation allowlist."""

    enabled: bool | None = None
    allowed_types: list[str] | None = None
    fallback_type: str | None = None
    min_confidence: float | None = None
    # Keyed by relation type, as written.
    custom_descriptions: dict[str, str] | None = None
    # Read-only: what the active ontology declares.
    ontology_types: list[str] | None = None
    # Read-only: allowed_types and ontology_types together.
    effective_allowed_types: list[str] | None = None


# confirm merges the source into the target; merge_into merges it into
# merge_into instead; reject records that the two differ; skip takes the pair
# out of the queue without a decision.
ReviewAction = Literal["confirm", "reject", "merge_into", "skip"]
# pending: the queue; decided: confirmed, redirected and rejected pairs;
# skipped: the pairs that a reviewer skipped.
ReviewListStatus = Literal["pending", "decided", "skipped"]
# type_conflict: the two entities have different types; similarity: the same type.
ReviewBand = Literal["type_conflict", "similarity"]
# confirmed: the source was merged into the target; redirected: it was merged
# into merged_into, another entity.
ReviewPairStatus = Literal["pending", "confirmed", "redirected", "rejected", "skipped"]


@dataclass
class ReviewPair:
    """Two entities that the resolver proposed as one: the source, merged into
    the target on a confirm."""

    # The first 8 bytes of sha256 of "<source_id>→<target_id>", in hex.
    pair_id: str = ""
    source_id: str = ""
    source_name: str = ""
    source_type: str = ""
    target_id: str = ""
    target_name: str = ""
    target_type: str = ""
    # The resolver's match score, between 0 and 1.
    confidence: float = 0.0
    method: str = ""
    # Why the resolver matched them; for a skipped pair, the reason given with the skip.
    evidence: str | None = None
    created_at: str = ""
    status: ReviewPairStatus | None = None
    reviewed_at: str | None = None
    reviewed_by: str | None = None
    # The entity that the source was merged into, on a confirmed or redirected pair.
    merged_into: str | None = None
    # How many other pending pairs include the source or the target; 0 for a decided or skipped pair.
    related_pairs: int = 0
    # How many relationships of the source a confirm moves onto the target; 0 for a decided or skipped pair.
    merge_rel_count: int = 0


@dataclass
class ReviewPage:
    """One page of ``reviews.list``."""

    pairs: list[ReviewPair] = field(default_factory=list)
    # NAMS returned as many pairs as the limit (50 when none is given), so
    # another page may follow. A decision takes a pair out of the pending
    # queue, which moves the pairs after it forward.
    truncated: bool = False


@dataclass
class ReviewCounts:
    # Pairs in the pending queue.
    pending: int = 0
    # Confirmed and redirected pairs.
    confirmed: int = 0
    rejected: int = 0
    skipped: int = 0
    # Pending pairs whose two entities have different types.
    pending_type_conflict: int = 0
    # Pending pairs whose two entities have the same type.
    pending_similarity: int = 0


@dataclass
class ReviewTypeConflict:
    source_type: str = ""
    target_type: str = ""
    # Pending pairs with this source type and target type.
    count: int = 0


@dataclass
class ReviewConfidenceBucket:
    threshold: float = 0.0
    # Pending pairs whose confidence is at least threshold.
    at_or_above: int = 0


@dataclass
class ReviewStats:
    """The result of ``reviews.get_stats``."""

    counts: ReviewCounts = field(default_factory=ReviewCounts)
    # The five most frequent conflicting type pairs of the pending queue, most frequent first.
    top_type_conflicts: list[ReviewTypeConflict] = field(default_factory=list)
    # How many pending pairs have at least each confidence, for the thresholds
    # 0.99, 0.95, 0.9, 0.85, 0.8, 0.7 and 0.5; empty when no pair is pending.
    confidence_distribution: list[ReviewConfidenceBucket] = field(default_factory=list)


@dataclass
class ReviewDecision:
    """The result of ``reviews.decide``."""

    # confirmed, redirected, rejected or skipped.
    status: str = ""
    source_id: str = ""
    target_id: str = ""
    # The entity that the source was merged into; only when confirmed or redirected.
    merged_into: str | None = None
    # The resolved_type sent, empty when none was; only when confirmed or redirected.
    resolved_type: str | None = None
    reviewed_by: str | None = None


@dataclass
class ReopenedReview:
    """The result of ``reviews.reopen``."""

    # pending: the pair is pending again, or already was.
    status: str = ""
    source_id: str = ""
    target_id: str = ""
    # The pair was confirmed or redirected, and NAMS reversed its merge.
    reversed_merge: bool = False
