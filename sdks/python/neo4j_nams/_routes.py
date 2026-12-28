"""The REST route of each bridge method: how its params become the NAMS
request, and how the NAMS reply becomes the dict the client parses.

Field names are written as the pinned spec spells them, and NAMS mixes
camelCase and snake_case (``next_cursor``, ``refresh_token``). Values are
copied as they are, so user data (metadata, Cypher params and rows, tool-call
arguments) keeps its keys.
"""

from __future__ import annotations

import json
from collections.abc import Callable, Mapping
from dataclasses import dataclass, field
from typing import Any, Union

from .errors import ValidationError


@dataclass(frozen=True)
class JsonText:
    """A NAMS field that holds JSON as a string. A string param is sent as it
    is, and any other value as its JSON text."""

    name: str


# Pairs of an SDK name and a NAMS name. A request sends each SDK param under
# its NAMS name, and a result reads each NAMS field into its SDK name. A pair
# ``(name, fields)`` maps an object, or each object of a list, by ``fields``.
# A ``JsonText`` sends a param as its JSON text.
FieldMap = Mapping[str, Union[str, JsonText, "tuple[str, FieldMap]"]]


def _entry(to: Any) -> tuple[str, FieldMap | None]:
    if isinstance(to, str):
        return to, None
    if isinstance(to, JsonText):
        return to.name, None
    return to


def _each(value: Any, fields: FieldMap, map_one: Callable[[Any, FieldMap], Any]) -> Any:
    if isinstance(value, list):
        return [
            map_one(item, fields) if isinstance(item, dict) else item for item in value
        ]
    return map_one(value, fields) if isinstance(value, dict) else value


def send(params: Mapping[str, Any], fields: FieldMap) -> dict[str, Any]:
    """The NAMS fields for ``params``; an absent or None param is left out."""
    out: dict[str, Any] = {}
    for sdk, to in fields.items():
        nams, nested = _entry(to)
        value = params.get(sdk)
        if value is None:
            continue
        if isinstance(to, JsonText) and not isinstance(value, str):
            value = json.dumps(value, ensure_ascii=False, separators=(",", ":"))
        out[nams] = _each(value, nested, send) if nested else value
    return out


def read(raw: Any, fields: FieldMap) -> dict[str, Any]:
    """The SDK fields read from a NAMS object; a field NAMS left out is left out."""
    out: dict[str, Any] = {}
    if not isinstance(raw, dict):
        return out
    for sdk, to in fields.items():
        nams, nested = _entry(to)
        if nams not in raw:
            continue
        value = raw[nams]
        out[sdk] = _each(value, nested, read) if nested else value
    return out


def list_of(
    key: str, fields: FieldMap
) -> Callable[[Any, Mapping[str, Any]], list[Any]]:
    """Reads the list under ``key`` of a NAMS envelope, each item by ``fields``."""

    def result(raw: Any, _: Mapping[str, Any]) -> list[Any]:
        items = raw.get(key) if isinstance(raw, dict) else None
        return [read(item, fields) for item in items] if isinstance(items, list) else []

    return result


def object_of(
    key: str, fields: FieldMap
) -> Callable[[Any, Mapping[str, Any]], dict[str, Any]]:
    """Reads the object under ``key`` of a NAMS envelope by ``fields``."""

    def result(raw: Any, _: Mapping[str, Any]) -> dict[str, Any]:
        return read(raw.get(key) if isinstance(raw, dict) else None, fields)

    return result


Body = FieldMap | Callable[[Mapping[str, Any]], Any]
Result = FieldMap | Callable[[Any, Mapping[str, Any]], Any]


@dataclass(frozen=True)
class Route:
    method: str
    # Path below /v1, with the placeholders the spec names.
    path: str
    # The SDK param that fills each path placeholder.
    path_params: FieldMap = field(default_factory=dict)
    query: FieldMap = field(default_factory=dict)
    # The request body; a route without one sends no body.
    body: Body | None = None
    # The parsed result; a route without one returns the NAMS body as it is.
    result: Result | None = None
    # The shortest timeout of the request, in seconds; a longer client timeout wins.
    min_timeout: float | None = None
    # The reply is a file: the call returns its bytes.
    binary: bool = False
    # The route names no workspace, so its request carries no X-Workspace-Id.
    account_level: bool = False
    # The route of a call that sends none of the path params.
    unscoped: Route | None = None
    # The params that only the unscoped route takes: a call that sends one
    # takes that route.
    unscoped_params: tuple[str, ...] = ()
    # The method and params of the request that follows this one, from the
    # call's params and this request's result, or None for none. The call
    # returns the result of the last request, and fails with the error of the
    # first that fails.
    followed_by: (
        Callable[[Mapping[str, Any], Any], tuple[str, dict[str, Any]] | None] | None
    ) = None
    # A 404 answers the call with None: NAMS's not found is the method's no result.
    not_found_is_none: bool = False
    # The params that NAMS requires and the SDK method takes as optional: a
    # call without one, or with it empty, is refused before any request.
    required: tuple[str, ...] = ()
    # The integers that NAMS serves for these params, from min to max: a call
    # with another value is refused before any request.
    ranges: Mapping[str, tuple[int, int]] = field(default_factory=dict)

    def missing_param(self, params: Mapping[str, Any]) -> str | None:
        """The first required param that ``params`` leave absent or empty."""
        return next((p for p in self.required if params.get(p) in (None, "")), None)

    def out_of_range(
        self, params: Mapping[str, Any]
    ) -> tuple[str, tuple[int, int]] | None:
        """The first ranged param that ``params`` set outside its range, with
        that range."""
        for param, (low, high) in self.ranges.items():
            value = params.get(param)
            if value is None:
                continue
            integer = isinstance(value, int) and not isinstance(value, bool)
            if not integer or not low <= value <= high:
                return param, (low, high)
        return None

    def scoped(self, params: Mapping[str, Any]) -> Route:
        """The route that serves ``params``: the unscoped one when they fill
        no path param."""
        if self.unscoped is None:
            return self
        if any(params.get(param) not in (None, "") for param in self.unscoped_params):
            return self.unscoped
        if any(params.get(param) not in (None, "") for param in self.path_params):
            return self
        return self.unscoped


NOOP = Route("NOOP", "")
UNSUPPORTED = Route("UNSUPPORTED", "")


# ---- Results ------------------------------------------------------------------

MESSAGE: FieldMap = {
    "id": "id",
    "conversation_id": "conversationId",
    "role": "role",
    "content": "content",
    "metadata": "metadata",
    "created_at": "createdAt",
}

CONVERSATION: FieldMap = {
    "id": "id",
    "user_id": "userId",
    "workspace_id": "workspaceId",
    "title": "title",
    "metadata": "metadata",
    "created_at": "createdAt",
    "updated_at": "updatedAt",
}

SESSION: FieldMap = {
    "session_id": "id",
    "message_count": "messageCount",
    "created_at": "createdAt",
    "updated_at": "updatedAt",
}

# NAMS sends no window; it names the source messages instead.
OBSERVATION: FieldMap = {
    "id": "id",
    "conversation_id": "conversationId",
    "content": "content",
    "source_msg_ids": "sourceMsgIds",
    "created_at": "createdAt",
}

REFLECTION: FieldMap = {
    "id": "id",
    "conversation_id": "conversationId",
    "content": "content",
    "source_obs_ids": "sourceObsIds",
    "superseded_by_id": "supersededById",
    "created_at": "createdAt",
}

MESSAGE_EXTRACTION: FieldMap = {
    "id": "id",
    "role": "role",
    "status": "status",
    "last_run_at": "lastRunAt",
    "attempts": "attempts",
    "error": "error",
}

PURGE_COUNTS: FieldMap = {
    "entities": "entities",
    "relationships": "relationships",
    "aliases": "aliases",
}

RELATIONSHIP_REF: FieldMap = {
    "id": "id",
    "type": "relationshipType",
    "direction": "direction",
    "target_id": "targetId",
    "target_name": "targetName",
}

RELATED_ENTITY: FieldMap = {
    "id": "id",
    "name": "name",
    "type": "type",
    "description": "description",
    "confidence": "confidence",
    "source_stage": "sourceStage",
    "user_id": "userId",
    "created_at": "createdAt",
    "updated_at": "updatedAt",
    "hops": "hops",
}

ENTITY: FieldMap = {
    "id": "id",
    "name": "name",
    "type": "type",
    "description": "description",
    "confidence": "confidence",
    "source_stage": "sourceStage",
    "user_id": "userId",
    "created_at": "createdAt",
    "updated_at": "updatedAt",
    "relationships": ("relationships", RELATIONSHIP_REF),
}

USER_MEMORY_COUNTS: FieldMap = {
    "conversations": "conversations",
    "messages": "messages",
    "entities": "entities",
    "relationships": "relationships",
    "aliases": "aliases",
    "observations": "observations",
    "reflections": "reflections",
    "reasoning_traces": "reasoningTraces",
    "agent_steps": "agentSteps",
    "tool_calls": "toolCalls",
}

MENTION: FieldMap = {
    "conversation_id": "conversationId",
    "message_id": "messageId",
    "content": "content",
    "timestamp": "createdAt",
}

RELATIONSHIP: FieldMap = {
    "id": "id",
    "source_id": "sourceId",
    "target_id": "targetId",
    "relationship_type": "relationshipType",
    "predicate": "predicate",
    "confidence": "confidence",
    "created": "created",
}

NEW_ENTITY: FieldMap = {
    "name": "name",
    "type": "type",
    "description": "description",
    "properties": "properties",
    "user_id": "userId",
}

NEW_RELATIONSHIP: FieldMap = {
    "source_id": "sourceId",
    "target_id": "targetId",
    "relationship_type": "relationshipType",
    "confidence": "confidence",
    "properties": "properties",
    "user_id": "userId",
}

EXPANDED_EDGE: FieldMap = {
    "id": "id",
    "source_id": "sourceId",
    "target_id": "targetId",
    "type": "type",
    "legacy_type": "legacyType",
    "confidence": "confidence",
    "method": "method",
    "predicate": "predicate",
    "source_message_count": "sourceMessageCount",
}

GRAPH_EDGE: FieldMap = {
    "id": "id",
    "source": "sourceId",
    "target": "targetId",
    "type": "type",
}

STEP: FieldMap = {
    "id": "id",
    "conversation_id": "conversationId",
    "reasoning": "reasoning",
    "action_taken": "actionTaken",
    "result": "result",
    "created_at": "createdAt",
}

# A step with the trace NAMS recorded it under, and its place there, when it has one.
CONVERSATION_STEP: FieldMap = {
    **STEP,
    "trace_id": "traceId",
    "step_number": "stepNumber",
}

TOOL_CALL: FieldMap = {
    "id": "id",
    "tool_name": "toolName",
    "input": "input",
    "output": "output",
    "status": "status",
    "duration_ms": "durationMs",
    "error": "error",
    "created_at": "createdAt",
}

TOOL_STATS: FieldMap = {
    "name": "name",
    "total_calls": "totalCalls",
    "successful_calls": "successfulCalls",
    "failed_calls": "failedCalls",
    "success_rate": "successRate",
    "avg_duration_ms": "avgDurationMs",
    "last_used_at": "lastUsedAt",
}

# A trace as the bridge names its fields: NAMS's conversation is the bridge's session.
TRACE: FieldMap = {
    "id": "id",
    "session_id": "conversationId",
    "user_id": "userId",
    "task": "task",
    "outcome": "outcome",
    "success": "success",
    "error_kind": "errorKind",
    "metrics": "metrics",
    "metadata": "metadata",
    "score": "score",
    "started_at": "startedAt",
    "completed_at": "completedAt",
    "updated_at": "updatedAt",
}

# A trace's step as the bridge names its fields.
TRACE_STEP: FieldMap = {
    "id": "id",
    "trace_id": "traceId",
    "session_id": "conversationId",
    "step_number": "stepNumber",
    "thought": "reasoning",
    "action": "actionTaken",
    "observation": "result",
    "metadata": "metadata",
    "created_at": "createdAt",
    "tool_calls": ("toolCalls", TOOL_CALL),
}

TRACE_WITH_STEPS: FieldMap = {**TRACE, "steps": ("steps", TRACE_STEP)}

# What a step search adds to the step it found: its score, and its trace's
# task and outcome.
STEP_MATCH: FieldMap = {
    "score": "score",
    "task": "task",
    "outcome": "outcome",
    "success": "success",
}


def _step_matches(raw: Any, _: Mapping[str, Any]) -> list[dict[str, Any]]:
    items = raw.get("steps") if isinstance(raw, dict) else None
    if not isinstance(items, list):
        return []
    return [
        {"step": read(item, TRACE_STEP), **read(item, STEP_MATCH)} for item in items
    ]

API_KEY: FieldMap = {
    "id": "id",
    "label": "label",
    "category": "category",
    "scopes": "scopes",
    "workspace_id": "workspaceId",
    "created_at": "createdAt",
    "expires_at": "expiresAt",
    "revoked_at": "revokedAt",
    "key": "key",
}


def _api_key(raw: Any, _: Mapping[str, Any] | None = None) -> dict[str, Any]:
    """NAMS sends a key's scopes as one comma-separated string."""
    key = read(raw, API_KEY)
    if isinstance(key.get("scopes"), str):
        key["scopes"] = [s.strip() for s in key["scopes"].split(",") if s.strip()]
    return key


def _api_keys(raw: Any, _: Mapping[str, Any]) -> list[dict[str, Any]]:
    items = raw.get("keys") if isinstance(raw, dict) else None
    return [_api_key(item) for item in items] if isinstance(items, list) else []


MESSAGE_INPUT: FieldMap = {"role": "role", "content": "content", "metadata": "metadata"}

SKILL_SCOPE: FieldMap = {
    "type": "type",
    "user_id": "userId",
    "conversation_ids": "conversationIds",
    "trace_ids": "traceIds",
    "entity_id": "entityId",
    "ontology_class": "ontologyClass",
    "from": "from",
    "to": "to",
    "focus_entity_ids": "focusEntityIds",
}

SKILL_CAPABILITIES: FieldMap = {
    "distillation": "distillation",
    "composition": "composition",
    "autosuggest": "autosuggest",
    "attestation_configured": "attestationConfigured",
    "grounding_threshold": "groundingThreshold",
    "coverage_threshold": "coverageThreshold",
}

SKILL_RUN_STARTED: FieldMap = {"run_id": "runId", "status": "status"}

SKILL_RUN: FieldMap = {
    "id": "id",
    "status": "status",
    "progress": "progress",
    "error": "error",
    "skill_id": "skillId",
    "skill_version_id": "skillVersionId",
    "grounding_score": "groundingScore",
    "coverage_score": "coverageScore",
    "fail_code": "failCode",
    "suggest_split": (
        "suggestSplit",
        {
            "label": "label",
            "conversation_ids": "conversationIds",
            "focus_entity_ids": "focusEntityIds",
        },
    ),
    "suggest_split_json": "suggestSplitJson",
    "scope_json": "scopeJson",
    "created_at": "createdAt",
    "completed_at": "completedAt",
    "kind": "kind",
    "batch_id": "batchId",
}

SKILL_SUMMARY: FieldMap = {
    "id": "id",
    "name": "name",
    "description": "description",
    "status": "status",
    "latest_version_id": "latestVersionId",
    "updated_at": "updatedAt",
    "latest_version": "latestVersion",
    "grounding_score": "groundingScore",
    "review_status": "reviewStatus",
    "attested": "attested",
    "drift_status": "driftStatus",
    "drift_stale_claims": "driftStaleClaims",
    "drift_checked_at": "driftCheckedAt",
}

SKILL: FieldMap = {
    "id": "id",
    "name": "name",
    "description": "description",
    "status": "status",
    "latest_version_id": "latestVersionId",
    "published_version_id": "publishedVersionId",
    "served_version_id": "servedVersionId",
    "skill_md": "skillMd",
    "procedure_format": "procedureFormat",
    "requested_procedure_format": "requestedProcedureFormat",
    "procedure_degrade_reason": "procedureDegradeReason",
    "coherence_score": "coherenceScore",
    "coherence_communities": "coherenceCommunities",
    "coherence_cluster_conv_ids": "coherenceClusterConvIds",
    "attested": "attested",
    "leading_word": "leadingWord",
    "quality_report": (
        "qualityReport",
        {"severity": "severity", "code": "code", "message": "message"},
    ),
    "drift_status": "driftStatus",
    "drift_stale_claims": "driftStaleClaims",
    "drift_checked_at": "driftCheckedAt",
    "created_at": "createdAt",
    "updated_at": "updatedAt",
}

SKILL_VERSION: FieldMap = {
    "id": "id",
    "version": "version",
    "grounding_score": "groundingScore",
    "coverage_score": "coverageScore",
    "review_status": "reviewStatus",
    "review_feedback": "reviewFeedback",
    "spec_lint_status": "specLintStatus",
    "pii_scan_status": "piiScanStatus",
    "pii_findings": "piiFindings",
    "digest": "digest",
    "attested": "attested",
    "distilled_at": "distilledAt",
    "published_at": "publishedAt",
}

SKILL_STEP: FieldMap = {
    "id": "id",
    "name": "name",
    "description": "description",
    "kind": "kind",
    "tool": "tool",
    "inputs": "inputs",
    "outputs": "outputs",
    "expect_status": "expectStatus",
    "completion_criterion": "completionCriterion",
    "position": "position",
    "depends_on": "dependsOn",
    "branch_type": "branchType",
    "condition": "condition",
    "grounded": ("grounded", {"id": "id", "kind": "kind"}),
}

SKILL_DETAIL: FieldMap = {
    "skill": ("skill", SKILL),
    "versions": ("versions", SKILL_VERSION),
    "steps": ("steps", SKILL_STEP),
}

PUBLISHED_SKILLS: FieldMap = {
    "schema": "$schema",
    "workspace_id": "workspaceId",
    "skills": (
        "skills",
        {
            "name": "name",
            "type": "type",
            "description": "description",
            "version": "version",
            "digest": "digest",
            "procedure_format": "procedureFormat",
            "attested": "attested",
            "download_url": "downloadUrl",
            "explain_url": "explainUrl",
        },
    ),
}

SKILL_VERIFICATION: FieldMap = {
    "verified": "verified",
    "reason": "reason",
    "version_id": "versionId",
    "digest": "digest",
    "workspace_id": "workspaceId",
}

SKILL_PROVENANCE_SOURCE: FieldMap = {"id": "id", "kind": "kind", "summary": "summary"}

SKILL_PROVENANCE: FieldMap = {
    "skill_id": "skillId",
    "claims": (
        "claims",
        {
            "claim_id": "claimId",
            "component": "component",
            "text": "text",
            "grounded_in": ("groundedIn", SKILL_PROVENANCE_SOURCE),
        },
    ),
    "steps": (
        "steps",
        {
            "step_id": "stepId",
            "name": "name",
            "kind": "kind",
            "tool": "tool",
            "completion_criterion": "completionCriterion",
            "grounded_in": ("groundedIn", SKILL_PROVENANCE_SOURCE),
        },
    ),
}

SKILL_STALE_ENTRY: FieldMap = {
    "claim_id": "claimId",
    "step_id": "stepId",
    "missing_sources": "missingSources",
    "changed_sources": "changedSources",
}

SKILL_DRIFT_REPORT: FieldMap = {
    "skill_version_id": "skillVersionId",
    "status": "status",
    "total_claims": "totalClaims",
    "stale_claims": ("staleClaims", SKILL_STALE_ENTRY),
    "total_steps": "totalSteps",
    "stale_steps": ("staleSteps", SKILL_STALE_ENTRY),
    "contradicted_steps": (
        "contradictedSteps",
        {"step_id": "stepId", "expect_status": "expectStatus", "live_status": "liveStatus"},
    ),
}

SKILL_OVERLAP_GROUP: FieldMap = {
    "skill_ids": "skillIds",
    "skill_names": "skillNames",
    "shared_source_count": "sharedSourceCount",
    "sample_sources": (
        "sampleSources",
        {"source_id": "sourceId", "source_label": "sourceLabel"},
    ),
    "overlap_ratio": "overlapRatio",
}

SKILL_GOVERNANCE: FieldMap = {
    "ungrounded_steps": (
        "ungroundedSteps",
        {
            "skill_id": "skillId",
            "skill_name": "skillName",
            "step_id": "stepId",
            "step_name": "stepName",
        },
    ),
    "missing_validation": (
        "missingValidation",
        {"skill_id": "skillId", "skill_name": "skillName"},
    ),
    "reuse_candidates": ("reuseCandidates", SKILL_OVERLAP_GROUP),
    "duplicate_skills": ("duplicateSkills", SKILL_OVERLAP_GROUP),
    "drifted": (
        "drifted",
        {"skill_id": "skillId", "skill_name": "skillName", "stale_claims": "staleClaims"},
    ),
}

SKILL_EDIT_BODY: FieldMap = {
    "ops": (
        "ops",
        {
            "op": "op",
            "step_id": "stepId",
            "position": "position",
            "kind": "kind",
            "criterion": "criterion",
        },
    ),
    "version": "version",
}

SKILL_EDIT_PREVIEW: FieldMap = {
    "valid": "valid",
    "errors": "errors",
    "steps": (
        "steps",
        {
            "id": "id",
            "kind": "kind",
            "position": "position",
            "depends_on": "dependsOn",
            "branch_type": "branchType",
            "completion_criterion": "completionCriterion",
        },
    ),
}


WORKSPACE: FieldMap = {
    "id": "id",
    "name": "name",
    "status": "status",
    "status_message": "statusMessage",
    "role": "role",
    "db_mode": "dbMode",
    "plan": "plan",
    "created_at": "createdAt",
    "delete_at": "deleteAt",
    "managed_db_inactivity_days": "managedDbInactivityDays",
}

PROVISION: FieldMap = {"status": "status", "adopted": "adopted", "retry": "retry", "message": "message"}

ARCHIVE: FieldMap = {
    "id": "id",
    "created_at": "createdAt",
    "expires_at": "expiresAt",
    "nodes": "nodes",
    "relationships": "relationships",
}

MEMBER: FieldMap = {
    "id": "id",
    "email": "email",
    "name": "name",
    "role": "role",
    "joined_at": "joinedAt",
}

INVITATION: FieldMap = {
    "id": "id",
    "workspace_id": "workspaceId",
    "workspace_name": "workspaceName",
    "email": "email",
    "invitee_user_id": "inviteeUserId",
    "role": "role",
    "status": "status",
    "invited_by": "invitedBy",
    "invited_by_name": "invitedByName",
    "created_at": "createdAt",
    "expires_at": "expiresAt",
}

CONNECTION: FieldMap = {
    "uri": "uri",
    "database": "database",
    "username": "username",
    "password": "password",
}

DATABASE_CONFIG: FieldMap = {
    "mode": "mode",
    "connection": ("connection", CONNECTION),
    "connections": ("connections", {"rw": ("rw", CONNECTION)}),
}

CONNECTION_INPUT: FieldMap = {
    "uri": "uri",
    "username": "username",
    "password": "password",
    "database": "database",
}

RESOLUTION_CONFIG: FieldMap = {
    name: name
    for name in (
        "enabled",
        "auto_merge_threshold",
        "review_threshold",
        "embedding_weight",
        "fuzzy_weight",
        "fuzzy_min_score",
        "semantic_min_score",
        "top_k",
        "type_strict",
        "coref_merge",
        "vector_overfetch",
    )
}

RELATIONS_CONFIG_INPUT: FieldMap = {
    name: name
    for name in (
        "enabled",
        "allowed_types",
        "fallback_type",
        "min_confidence",
        "custom_descriptions",
    )
}

RELATIONS_CONFIG: FieldMap = {
    **RELATIONS_CONFIG_INPUT,
    "ontology_types": "ontology_types",
    "effective_allowed_types": "effective_allowed_types",
}


def _invitee(params: Mapping[str, Any]) -> dict[str, Any]:
    """NAMS invites by exactly one of an email or a user id."""
    given = [p for p in ("email", "user_id") if params.get(p) not in (None, "")]
    if len(given) != 1:
        raise ValidationError(
            "Method 'invite_workspace_member' needs one of 'email' or 'user_id' on the "
            "REST transport: NAMS requires exactly one"
        )
    return send(params, {"email": "email", "user_id": "user_id", "role": "role"})


def _database_switch(params: Mapping[str, Any]) -> dict[str, Any]:
    """NAMS switches to an external database only with its connection."""
    if params.get("mode") == "external" and not params.get("connection"):
        raise ValidationError(
            "Method 'switch_workspace_database' needs 'connection' on the REST "
            "transport: NAMS requires it for an external database"
        )
    return send(params, {"mode": "mode", "connection": ("connection", CONNECTION_INPUT)})


def _filled(items: list[Any], params: Mapping[str, Any], nams_default: int) -> bool:
    """Whether NAMS may have cut a list off: it returns at most ``limit`` items,
    or ``nams_default`` when no ``limit`` is sent, so a full list may have more."""
    limit = params.get("limit")
    return len(items) >= (limit if isinstance(limit, int) else nams_default)


def _conversation_messages(raw: Any, params: Mapping[str, Any]) -> dict[str, Any]:
    messages = list_of("messages", MESSAGE)(raw, params)
    return {
        "id": params.get("session_id"),
        "session_id": params.get("session_id"),
        # The service lists newest first; the bridge contract is insertion order.
        "messages": messages[::-1],
        "truncated": _filled(messages, params, 50),
    }


def _conversation_page(raw: Any, params: Mapping[str, Any]) -> dict[str, Any]:
    return {
        "conversations": list_of("conversations", CONVERSATION)(raw, params),
        "next_cursor": raw.get("next_cursor") if isinstance(raw, dict) else None,
    }


def _entity_page(raw: Any, params: Mapping[str, Any]) -> dict[str, Any]:
    return {
        "entities": list_of("entities", ENTITY)(raw, params),
        "next_cursor": raw.get("next_cursor") if isinstance(raw, dict) else None,
    }


REVIEW_PAIR: FieldMap = {
    "pair_id": "pairId",
    "source_id": "sourceId",
    "source_name": "sourceName",
    "source_type": "sourceType",
    "target_id": "targetId",
    "target_name": "targetName",
    "target_type": "targetType",
    "confidence": "confidence",
    "method": "method",
    "evidence": "evidence",
    "created_at": "createdAt",
    "status": "status",
    "reviewed_at": "reviewedAt",
    "reviewed_by": "reviewedBy",
    "merged_into": "mergedInto",
    "related_pairs": "relatedPairs",
    "merge_rel_count": "mergeRelCount",
}

REVIEW_STATS: FieldMap = {
    "counts": (
        "counts",
        {
            "pending": "pending",
            "confirmed": "confirmed",
            "rejected": "rejected",
            "skipped": "skipped",
            "pending_type_conflict": "pendingTypeConflict",
            "pending_similarity": "pendingSimilarity",
        },
    ),
    "top_type_conflicts": (
        "topTypeConflicts",
        {"source_type": "sourceType", "target_type": "targetType", "count": "count"},
    ),
    "confidence_distribution": (
        "confidenceDistribution",
        {"threshold": "threshold", "at_or_above": "atOrAbove"},
    ),
}


def _review_page(raw: Any, params: Mapping[str, Any]) -> dict[str, Any]:
    pairs = list_of("pairs", REVIEW_PAIR)(raw, params)
    return {"pairs": pairs, "truncated": _filled(pairs, params, 50)}


def _best_match(raw: Any, params: Mapping[str, Any]) -> dict[str, Any] | None:
    """The first of NAMS's matches, which come best first, or None when there is none."""
    matches = list_of("entities", ENTITY)(raw, params)
    return matches[0] if matches else None


def _messages_at_or_above_threshold(raw: Any, params: Mapping[str, Any]) -> list[Any]:
    """The search results scored at or above the threshold param.

    NAMS takes no threshold, and a result without a score, such as a text
    match, is kept.
    """
    threshold = params.get("threshold")
    items = raw.get("messages") if isinstance(raw, dict) else None
    if threshold is not None and isinstance(items, list):
        items = [m for m in items if not _scored_below(m, threshold)]
    return list_of("messages", MESSAGE)({"messages": items}, params)


def _scored_below(message: Any, threshold: float) -> bool:
    score = message.get("score") if isinstance(message, dict) else None
    return isinstance(score, (int, float)) and score < threshold


def _name_the_entity_that_remains(
    params: Mapping[str, Any], entity: Any
) -> tuple[str, dict[str, Any]] | None:
    # NAMS has no name in a merge. The entity it returns is the one that
    # remains, which may not be the target: the PUT names that one.
    name = params.get("canonical_name")
    if name is None:
        return None
    return "update_entity", {"entity_id": entity.get("id"), "name": name}


# Ontologies: NAMS names these fields in snake_case, as the SDK does.
ONTOLOGY_PROPERTY: FieldMap = {
    "name": "name",
    "type": "type",
    "required": "required",
    "unique": "unique",
    "enum": "enum",
    "pii": "pii",
    "default": "default",
}

ONTOLOGY_ENTITY_TYPE: FieldMap = {
    "label": "label",
    "pole_type": "pole_type",
    "subtype": "subtype",
    "description": "description",
    "color": "color",
    "icon": "icon",
    "pii_sensitive": "pii_sensitive",
    "properties": ("properties", ONTOLOGY_PROPERTY),
}

ONTOLOGY_RELATIONSHIP: FieldMap = {
    "type": "type",
    "source": "source",
    "target": "target",
    "description": "description",
    "cardinality": "cardinality",
    "properties": ("properties", ONTOLOGY_PROPERTY),
}

ONTOLOGY_DOCUMENT: FieldMap = {
    "domain": (
        "domain",
        {
            "id": "id",
            "name": "name",
            "description": "description",
            "tagline": "tagline",
            "emoji": "emoji",
        },
    ),
    "entity_types": ("entity_types", ONTOLOGY_ENTITY_TYPE),
    "relationships": ("relationships", ONTOLOGY_RELATIONSHIP),
    "extraction_aliases": "extraction_aliases",
}

ONTOLOGY_VERSION: FieldMap = {
    "id": "id",
    "ontology_id": "ontology_id",
    "revision": "revision",
    "message": "message",
    "schema_hash": "schema_hash",
    "validation_mode": "validation_mode",
    "created_by": "created_by",
    "created_at": "created_at",
}

ONTOLOGY_REVISION_BODY: FieldMap = {
    "ontology": ("ontology", ONTOLOGY_DOCUMENT),
    "validation_mode": "validation_mode",
    "message": "message",
}

FROM_TO: FieldMap = {"from_": "from", "to": "to"}

MIGRATION_SPEC: FieldMap = {
    "from_version_id": "from_version_id",
    "to_version_id": "to_version_id",
    "type_mappings": (
        "type_mappings",
        {**FROM_TO, "match_by": "match_by", "to_pole": "to_pole"},
    ),
    "batch_size": "batch_size",
    "dry_run": "dry_run",
    "dedup_by_name": "dedup_by_name",
}

MIGRATION_JOB: FieldMap = {
    "id": "id",
    "ontology_id": "ontology_id",
    "workspace_id": "workspace_id",
    "spec": ("spec", MIGRATION_SPEC),
    "status": "status",
    "total": "total",
    "processed": "processed",
    "errored": "errored",
    "error_message": "error_message",
    "created_by": "created_by",
    "created_at": "created_at",
    "updated_at": "updated_at",
    "started_at": "started_at",
    "completed_at": "completed_at",
}


PENDING_TYPE: FieldMap = {
    "id": "id",
    "label": "label",
    "status": "status",
    "count": "count",
    "version_id": "version_id",
    "first_seen_entity_id": "first_seen_entity_id",
    "first_seen_at": "first_seen_at",
}


def _ontology_version(raw: Any, _: Mapping[str, Any] | None = None) -> dict[str, Any]:
    """A version, with the document that NAMS sends as JSON text in ``schema_json``."""
    version = read(raw, ONTOLOGY_VERSION)
    text = raw.get("schema_json") if isinstance(raw, dict) else None
    if isinstance(text, str):
        try:
            document = json.loads(text)
        except ValueError:
            document = None
        if isinstance(document, dict):
            version["document"] = read(document, ONTOLOGY_DOCUMENT)
    return version


def _ontology_detail(raw: Any, params: Mapping[str, Any]) -> dict[str, Any]:
    record = raw.get("record") if isinstance(raw, dict) else None
    versions = raw.get("versions") if isinstance(raw, dict) else None
    return {
        "record": read(
            record,
            {
                "id": "id",
                "name": "name",
                "description": "description",
                "workspace_id": "workspace_id",
                "is_system": "is_system",
                "source_sha": "source_sha",
                "created_by": "created_by",
                "created_at": "created_at",
                "deleted_at": "deleted_at",
            },
        ),
        "versions": [_ontology_version(v) for v in versions]
        if isinstance(versions, list)
        else [],
    }


def _ontology_version_with_document(raw: Any, _: Mapping[str, Any]) -> dict[str, Any]:
    """A version, with the document that NAMS sends parsed beside it."""
    answer = raw if isinstance(raw, dict) else {}
    version = _ontology_version(answer.get("version"))
    if isinstance(answer.get("ontology"), dict):
        version["document"] = read(answer["ontology"], ONTOLOGY_DOCUMENT)
    return version


def _active_ontology(raw: Any, _: Mapping[str, Any]) -> dict[str, Any]:
    active = raw if isinstance(raw, dict) else {}
    version = active.get("version")
    return {
        "document": read(active.get("ontology"), ONTOLOGY_DOCUMENT)
        if isinstance(active.get("ontology"), dict)
        else None,
        "version": _ontology_version(version) if isinstance(version, dict) else None,
    }


ROUTES: dict[str, Route] = {
    "setup": NOOP,
    "teardown": NOOP,
    # NAMS starts delete batches for 30 s and answers within its 55 s deadline.
    "clear_all_data": Route(
        "DELETE", "/memory/all", result={"status": "status"}, min_timeout=60.0
    ),
    "delete_user_memory": Route(
        "DELETE",
        "/memory",
        query={"user_id": "userId"},
        result={
            "user_id": "userId",
            "status": "status",
            "deleted": ("deleted", USER_MEMORY_COUNTS),
        },
        min_timeout=60.0,
    ),
    # Short-term: the bridge's session id is the conversation id.
    "add_message": Route(
        "POST",
        "/conversations/{id}/messages",
        path_params={"session_id": "id"},
        body=MESSAGE_INPUT,
        result=MESSAGE,
    ),
    "get_conversation": Route(
        "GET",
        "/conversations/{id}/messages",
        path_params={"session_id": "id"},
        query={"limit": "limit"},
        result=_conversation_messages,
    ),
    "list_sessions": Route(
        "GET",
        "/conversations",
        query={"limit": "limit"},
        result=list_of("conversations", SESSION),
    ),
    "search_messages": Route(
        "POST",
        "/conversations/{id}/search",
        path_params={"session_id": "id"},
        body={"query": "query", "limit": "limit"},
        result=_messages_at_or_above_threshold,
        unscoped_params=("user_id",),
        unscoped=Route(
            "POST",
            "/messages/search",
            body={
                "query": "query",
                "limit": "limit",
                "session_id": "conversationId",
                "user_id": "userId",
            },
            result=_messages_at_or_above_threshold,
        ),
    ),
    "clear_session": Route(
        "DELETE", "/conversations/{id}", path_params={"session_id": "id"}
    ),
    "delete_message": UNSUPPORTED,
    # Long-term
    "add_entity": Route(
        "POST",
        "/entities",
        body=NEW_ENTITY,
        # A merged answer is id, resolution, merged_into and confidence.
        result={**ENTITY, "resolution": "resolution", "merged_into": "merged_into"},
    ),
    "bulk_add_entities": Route(
        "POST",
        "/entities/bulk",
        body={"entities": ("entities", NEW_ENTITY)},
        result={
            "created": "created",
            "merged": "merged",
            "review_pending": "review_pending",
            "failed": "failed",
            "results": (
                "results",
                {
                    "index": "index",
                    "name": "name",
                    "type": "type",
                    "id": "id",
                    "resolution": "resolution",
                    "merged_into": "merged_into",
                    "duplicate_of": "duplicate_of",
                    "user_id": "userId",
                    "error": "error",
                },
            ),
        },
    ),
    "search_entities": Route(
        "POST",
        "/entities/search",
        body={"query": "query", "limit": "limit", "type": "type", "user_id": "userId"},
        result=list_of("entities", ENTITY),
    ),
    "get_entity_by_name": Route(
        "GET",
        "/entities/by-name",
        query={"name": "name", "type": "type", "user_id": "userId"},
        result=_best_match,
    ),
    "add_relationship": Route(
        "POST",
        "/relationships",
        body={
            "source_id": "sourceId",
            "target_id": "targetId",
            "relationship_type": "relationshipType",
            "confidence": "confidence",
            "properties": "properties",
            "user_id": "userId",
        },
        result=RELATIONSHIP,
    ),
    "bulk_add_relationships": Route(
        "POST",
        "/relationships/bulk",
        body={"relationships": ("relationships", NEW_RELATIONSHIP)},
        result={
            "created": "created",
            "reasserted": "reasserted",
            "failed": "failed",
            "results": ("results", {"index": "index", **RELATIONSHIP, "error": "error"}),
        },
    ),
    "expand_graph": Route(
        "POST",
        "/graph/expand",
        body={
            "node_id": "nodeId",
            "loaded_ids": "loadedIds",
            "depth": "depth",
            "user_id": "userId",
        },
        ranges={"depth": (1, 3)},
        result={
            "nodes": ("nodes", {"id": "id", "labels": "labels", "properties": "properties"}),
            "edges": ("edges", EXPANDED_EDGE),
            "truncated": ("truncated", {"shown": "shown", "total": "total"}),
        },
    ),
    "add_preference": UNSUPPORTED,
    "add_fact": UNSUPPORTED,
    "search_preferences": UNSUPPORTED,
    "get_related_entities": Route(
        "GET",
        "/entities/{id}/related",
        path_params={"entity_id": "id"},
        query={
            "depth": "depth",
            "relationship_type": "relationshipType",
            "limit": "limit",
            "user_id": "userId",
        },
        ranges={"depth": (1, 3)},
        result={"entities": ("entities", RELATED_ENTITY), "truncated": "truncated"},
    ),
    "merge_duplicate_entities": Route(
        "POST",
        "/entities/{id}/merge",
        path_params={"source_id": "id"},
        body={"target_id": "targetId"},
        result=object_of("entity", ENTITY),
        followed_by=_name_the_entity_that_remains,
    ),
    # Reasoning
    "start_trace": Route(
        "POST",
        "/reasoning/traces",
        body={
            "session_id": "conversationId",
            "task": "task",
            "metadata": "metadata",
            "triggered_by_message_id": "triggeredByMessageId",
        },
        result=TRACE,
    ),
    "add_step": Route(
        "POST",
        "/reasoning/steps",
        body={
            "trace_id": "traceId",
            "thought": "reasoning",
            "action": "actionTaken",
            "observation": "result",
        },
        required=("thought", "action"),
        result=TRACE_STEP,
    ),
    "record_tool_call": Route(
        "POST",
        "/reasoning/tool-calls",
        body={
            "step_id": "stepId",
            "tool_name": "toolName",
            "arguments": JsonText("input"),
            "result": JsonText("output"),
            "status": "status",
            "duration_ms": "durationMs",
            "error": "error",
            "message_id": "messageId",
            "touched_entity_ids": "touchedEntityIds",
        },
        result=TOOL_CALL,
    ),
    "complete_trace": Route(
        "POST",
        "/reasoning/traces/{traceId}/complete",
        path_params={"trace_id": "traceId"},
        body={
            "outcome": "outcome",
            "success": "success",
            "error_kind": "errorKind",
            "metrics": "metrics",
            "related_entity_ids": "relatedEntityIds",
        },
        result=TRACE,
    ),
    "get_trace_with_steps": Route(
        "GET",
        "/reasoning/traces/{traceId}",
        path_params={"trace_id": "traceId"},
        result=TRACE_WITH_STEPS,
        not_found_is_none=True,
    ),
    "list_traces": Route(
        "GET",
        "/reasoning/traces",
        query={
            "session_id": "conversationId",
            "limit": "limit",
            "offset": "offset",
            "user_id": "userId",
        },
        result={"traces": ("traces", TRACE_WITH_STEPS), "has_more": "hasMore"},
    ),
    "get_tool_stats": Route(
        "GET",
        "/reasoning/tools/stats",
        query={"tool_name": "toolName"},
        result=list_of("tools", TOOL_STATS),
    ),
    "get_similar_traces": Route(
        "POST",
        "/reasoning/traces/similar",
        body={
            "task": "query",
            "limit": "limit",
            "success_only": "successOnly",
            "min_score": "minScore",
            "session_id": "conversationId",
            "user_id": "userId",
        },
        result=list_of("traces", TRACE_WITH_STEPS),
    ),
    "search_steps": Route(
        "POST",
        "/reasoning/steps/search",
        body={
            "query": "query",
            "limit": "limit",
            "success_only": "successOnly",
            "min_score": "minScore",
            "user_id": "userId",
        },
        result=_step_matches,
    ),
    "link_trace_to_message": Route(
        "PUT",
        "/reasoning/traces/{traceId}/message",
        path_params={"trace_id": "traceId"},
        body={"message_id": "messageId"},
    ),
    # ---- Hosted-native -------------------------------------------------------
    "create_conversation": Route(
        "POST",
        "/conversations",
        body={"user_id": "userId", "metadata": "metadata"},
        result=CONVERSATION,
    ),
    "list_conversations": Route(
        "GET",
        "/conversations",
        query={"limit": "limit", "cursor": "cursor", "user_id": "userId"},
        result=_conversation_page,
    ),
    "get_conversation_metadata": Route(
        "GET",
        "/conversations/{id}",
        path_params={"conversation_id": "id"},
        result=CONVERSATION,
    ),
    "delete_conversation": Route(
        "DELETE",
        "/conversations/{id}",
        path_params={"conversation_id": "id"},
        query={"purge": "purge"},
        result={"purged": ("purged", PURGE_COUNTS)},
    ),
    "get_extraction_status": Route(
        "GET",
        "/conversations/{id}/extraction-status",
        path_params={"conversation_id": "id"},
        result={"messages": ("messages", MESSAGE_EXTRACTION), "summary": "summary"},
    ),
    "get_context": Route(
        "GET",
        "/conversations/{id}/context",
        path_params={"conversation_id": "id"},
        result={
            "reflections": ("reflections", REFLECTION),
            "observations": ("observations", OBSERVATION),
            "recent_messages": ("recentMessages", MESSAGE),
        },
    ),
    "bulk_add_messages": Route(
        "POST",
        "/conversations/{id}/messages/bulk",
        path_params={"conversation_id": "id"},
        body={"messages": ("messages", MESSAGE_INPUT)},
        result=list_of("messages", MESSAGE),
    ),
    "get_observations": Route(
        "GET",
        "/conversations/{id}/observations",
        path_params={"conversation_id": "id"},
        query={"limit": "limit"},
        result=list_of("observations", OBSERVATION),
    ),
    "get_reflections": Route(
        "GET",
        "/conversations/{id}/reflections",
        path_params={"conversation_id": "id"},
        result=list_of("reflections", REFLECTION),
    ),
    "list_entities": Route(
        "GET",
        "/entities",
        query={
            "type": "type",
            "limit": "limit",
            "user_id": "userId",
            "sort": "sort",
            "order": "order",
            "cursor": "cursor",
            "from_": "from",
            "to": "to",
        },
        result=_entity_page,
    ),
    "get_entity": Route(
        "GET",
        "/entities/{id}",
        path_params={"entity_id": "id"},
        query={"user_id": "userId"},
        result=ENTITY,
    ),
    "update_entity": Route(
        "PUT",
        "/entities/{id}",
        path_params={"entity_id": "id"},
        body={"name": "name", "description": "description"},
        result=object_of("entity", ENTITY),
    ),
    "delete_entity": Route("DELETE", "/entities/{id}", path_params={"entity_id": "id"}),
    "set_entity_feedback": Route(
        "PUT",
        "/entities/{id}/feedback",
        path_params={"entity_id": "id"},
        body={"user_score": "userScore", "confirmed": "confirmed"},
        result={"id": "id", "updated": "updated"},
    ),
    "get_entity_history": Route(
        "GET",
        "/entities/{id}/history",
        path_params={"entity_id": "id"},
        query={"user_id": "userId"},
        result={"entity_id": "entityId", "mentions": ("mentions", MENTION)},
    ),
    "merge_entities": Route(
        "POST",
        "/entities/{id}/merge",
        path_params={"source_id": "id"},
        body={"target_id": "targetId"},
        result={"source_id": "sourceId", "target_id": "targetId", "status": "status"},
    ),
    "count_entities": Route(
        "GET", "/entities/count", query={"user_id": "userId"}, result={"count": "count"}
    ),
    "get_entity_graph": Route(
        "GET",
        "/entities/graph",
        query={
            "limit": "limit",
            "user_id": "userId",
            "type": "type",
            "from_": "from",
            "to": "to",
        },
        result={
            "nodes": ("nodes", {"id": "id", "name": "name", "type": "type"}),
            "edges": ("edges", GRAPH_EDGE),
            "truncated": "truncated",
        },
    ),
    "explain_step": Route(
        "GET",
        "/reasoning/explain/{stepId}",
        path_params={"step_id": "stepId"},
        result={
            **STEP,
            "tool_calls": ("toolCalls", TOOL_CALL),
            "influenced_entities": (
                "influencedEntities",
                {"id": "id", "name": "name", "type": "type"},
            ),
        },
    ),
    "get_trace_by_conversation": Route(
        "GET",
        "/reasoning/trace/{conversationId}",
        path_params={"conversation_id": "conversationId"},
        result={
            "conversation_id": "conversationId",
            "steps": ("steps", CONVERSATION_STEP),
            "tool_calls": ("toolCalls", TOOL_CALL),
        },
    ),
    "get_entity_provenance": Route(
        "GET",
        "/reasoning/provenance/{entityId}",
        path_params={"entity_id": "entityId"},
        result={"entity_id": "entityId", "steps": ("steps", STEP)},
    ),
    "record_step": Route(
        "POST",
        "/reasoning/steps",
        body={
            "conversation_id": "conversationId",
            "trace_id": "traceId",
            "reasoning": "reasoning",
            "action_taken": "actionTaken",
            "result": "result",
            "metadata": "metadata",
        },
        result=CONVERSATION_STEP,
    ),
    "list_steps": Route(
        "GET",
        "/reasoning/steps",
        query={"conversation_id": "conversation_id"},
        result=list_of("steps", CONVERSATION_STEP),
    ),
    "cypher_query": Route(
        "POST",
        "/query",
        body={"cypher": "cypher", "params": "params", "offset": "offset"},
        result={
            "columns": "columns",
            "rows": "rows",
            "stats": "stats",
            "offset": "offset",
            "has_more": "hasMore",
            "next_offset": "nextOffset",
        },
    ),
    # Auth
    "list_api_keys": Route("GET", "/auth/api-keys", result=_api_keys, account_level=True),
    "create_api_key": Route(
        "POST",
        "/auth/api-keys",
        body={
            "label": "label",
            "category": "category",
            "workspace_id": "workspaceId",
            "allow_provision": "allowProvision",
            "expires_in_minutes": "expiresInMinutes",
        },
        ranges={"expires_in_minutes": (5, 1440)},
        result=_api_key,
        account_level=True,
    ),
    "revoke_api_key": Route(
        "DELETE", "/auth/api-keys/{id}", path_params={"key_id": "id"}, account_level=True
    ),
    "rotate_api_key": Route(
        "POST",
        "/auth/api-keys/{id}/rotate",
        path_params={"key_id": "id"},
        result=_api_key,
        account_level=True,
    ),
    "reveal_api_key": Route(
        "GET",
        "/auth/api-keys/{id}/reveal",
        path_params={"key_id": "id"},
        result=_api_key,
        account_level=True,
    ),
    "refresh_access_token": Route(
        "POST",
        "/auth/refresh",
        body={"refresh_token": "refresh_token"},
        result={"access_token": "token", "refresh_token": "refresh_token"},
        account_level=True,
    ),
    # Skills
    "get_skill_capabilities": Route(
        "GET", "/skills/capabilities", result=SKILL_CAPABILITIES
    ),
    "generate_skill": Route(
        "POST",
        "/skills/generate",
        body={
            "scope": ("scope", SKILL_SCOPE),
            "name_hint": "nameHint",
            "skill_id": "skillId",
            "procedure_format": "procedureFormat",
        },
        result={**SKILL_RUN_STARTED, "deduplicated": "deduplicated"},
    ),
    "get_skill_run": Route(
        "GET", "/skills/runs/{id}", path_params={"run_id": "id"}, result=SKILL_RUN
    ),
    "list_skills": Route("GET", "/skills", result=list_of("skills", SKILL_SUMMARY)),
    "get_skill": Route(
        "GET", "/skills/{id}", path_params={"skill_id": "id"}, result=SKILL_DETAIL
    ),
    "review_skill": Route(
        "POST",
        "/skills/{id}/review",
        path_params={"skill_id": "id"},
        body={"decision": "decision", "feedback": "feedback"},
        result={"review_status": "reviewStatus", "skill_id": "skillId"},
    ),
    "publish_skill": Route(
        "POST",
        "/skills/{id}/publish",
        path_params={"skill_id": "id"},
        result={"status": "status", "skill_id": "skillId", "attested": "attested"},
    ),
    "delete_skill": Route(
        "DELETE",
        "/skills/{id}",
        path_params={"skill_id": "id"},
        result={"status": "status", "skill_id": "skillId"},
    ),
    "list_published_skills": Route("GET", "/skills/published", result=PUBLISHED_SKILLS),
    "download_skill": Route(
        "GET",
        "/skills/{id}/download",
        path_params={"skill_id": "id"},
        query={"version": "version"},
        binary=True,
    ),
    "verify_skill": Route(
        "GET",
        "/skills/{id}/verify",
        path_params={"skill_id": "id"},
        query={"version": "version"},
        result=SKILL_VERIFICATION,
    ),
    "explain_skill_provenance": Route(
        "GET",
        "/skills/{id}/explain-provenance",
        path_params={"skill_id": "id"},
        query={"version": "version"},
        result=SKILL_PROVENANCE,
    ),
    "get_skill_drift": Route(
        "GET",
        "/skills/{id}/drift",
        path_params={"skill_id": "id"},
        query={"version": "version"},
        result=SKILL_DRIFT_REPORT,
    ),
    "get_skill_governance": Route("GET", "/skills/governance", result=SKILL_GOVERNANCE),
    "preview_skill_edit": Route(
        "POST",
        "/skills/{id}/edit",
        path_params={"skill_id": "id"},
        body=SKILL_EDIT_BODY,
        result=SKILL_EDIT_PREVIEW,
    ),
    "commit_skill_edit": Route(
        "POST",
        "/skills/{id}/edit/commit",
        path_params={"skill_id": "id"},
        body=SKILL_EDIT_BODY,
        result=SKILL_RUN_STARTED,
    ),
    "extract_skill_subprocedure": Route(
        "POST",
        "/skills/{id}/extract-subprocedure",
        path_params={"skill_id": "id"},
        body={"step_ids": "stepIds", "name": "name"},
        result={**SKILL_RUN_STARTED, "compose_step_ids": "composeStepIds"},
    ),
    # Ontologies
    "list_ontologies": Route(
        "GET",
        "/ontologies",
        result=list_of(
            "ontologies",
            {
                "id": "id",
                "name": "name",
                "display_name": "display_name",
                "description": "description",
                "emoji": "emoji",
                "tagline": "tagline",
                "is_system": "is_system",
                "current_revision": "current_revision",
                "is_active": "is_active",
            },
        ),
    ),
    "get_ontology": Route(
        "GET",
        "/ontologies/{id}",
        path_params={"ontology_id": "id"},
        result=_ontology_detail,
    ),
    "get_ontology_version": Route(
        "GET",
        "/ontologies/{id}/versions/{revision}",
        path_params={"ontology_id": "id", "revision": "revision"},
        result=_ontology_version_with_document,
    ),
    "get_active_ontology": Route(
        "GET", "/ontologies/active", result=_active_ontology
    ),
    "clone_ontology": Route(
        "POST",
        "/ontologies/{id}/clone",
        path_params={"template_name": "id"},
        result=_ontology_version,
    ),
    "create_ontology": Route(
        "POST", "/ontologies", body=ONTOLOGY_REVISION_BODY, result=_ontology_version
    ),
    "update_ontology": Route(
        "PUT",
        "/ontologies/{id}",
        path_params={"ontology_id": "id"},
        body=ONTOLOGY_REVISION_BODY,
        result=_ontology_version,
    ),
    "activate_ontology": Route(
        "POST",
        "/ontologies/active",
        body={"version_id": "version_id"},
        result=_ontology_version,
    ),
    "delete_ontology": Route(
        "DELETE", "/ontologies/{id}", path_params={"ontology_id": "id"}
    ),
    "import_ontology": Route(
        "POST",
        "/ontologies/import",
        body={"content": "content", "url": "url", "format": "format"},
        result={
            "document": ("ontology", ONTOLOGY_DOCUMENT),
            "warnings": ("warnings", {"code": "code", "message": "message", "path": "path"}),
            "detected_format": "detected_format",
            "suggested_name": "suggested_name",
        },
    ),
    "diff_ontology": Route(
        "GET",
        "/ontologies/{id}/diff",
        path_params={"ontology_id": "id"},
        query={"from_revision": "from", "to_revision": "to"},
        result={
            "from_revision": "from_revision",
            "to_revision": "to_revision",
            "entity_types": (
                "entity_types",
                {
                    "added": ("added", ONTOLOGY_ENTITY_TYPE),
                    "removed": ("removed", ONTOLOGY_ENTITY_TYPE),
                    "modified": ("modified", {"label": "label", "fields": "fields"}),
                    "renamed": ("renamed", FROM_TO),
                },
            ),
            "relationships": (
                "relationships",
                {
                    "added": ("added", ONTOLOGY_RELATIONSHIP),
                    "removed": ("removed", ONTOLOGY_RELATIONSHIP),
                },
            ),
            "mode_change": ("mode_change", FROM_TO),
        },
    ),
    "migrate_ontology": Route(
        "POST",
        "/ontologies/{id}/migrate",
        path_params={"ontology_id": "id"},
        body={"spec": ("spec", MIGRATION_SPEC)},
        result=MIGRATION_JOB,
    ),
    "get_ontology_migration": Route(
        "GET",
        "/ontologies/migrations/{job_id}",
        path_params={"job_id": "job_id"},
        result=MIGRATION_JOB,
    ),
    "list_pending_types": Route(
        "GET",
        "/ontologies/{id}/pending-types",
        path_params={"ontology_id": "id"},
        result=list_of("pending_types", PENDING_TYPE),
        unscoped=Route(
            "GET",
            "/ontologies/pending-types",
            result=list_of("pending_types", PENDING_TYPE),
        ),
    ),
    "map_pending_type": Route(
        "POST",
        "/ontologies/{id}/pending-types/{ptId}/map",
        path_params={"ontology_id": "id", "pending_type_id": "ptId"},
        body={"target": "target"},
        result=_ontology_version,
    ),
    # Workspace. The routes under /users/me, and creating a workspace, act on
    # the caller rather than a workspace.
    "create_workspace": Route(
        "POST",
        "/workspaces",
        body={"name": "name", "delete_after_minutes": "deleteAfterMinutes"},
        ranges={"delete_after_minutes": (5, 1440)},
        result=WORKSPACE,
        account_level=True,
    ),
    "list_workspaces": Route(
        "GET",
        "/users/me/workspaces",
        result=list_of("workspaces", WORKSPACE),
        account_level=True,
    ),
    "get_workspace": Route("GET", "/workspace", result=WORKSPACE),
    "rename_workspace": Route("PUT", "/workspace", body={"name": "name"}),
    "delete_workspace": Route("DELETE", "/workspace"),
    "provision_workspace": Route(
        "POST",
        "/workspace/provision",
        body={"restore_from_archive": "restoreFromArchive"},
        result=PROVISION,
        min_timeout=60.0,
    ),
    "reprovision_workspace": Route(
        "POST",
        "/workspace/reprovision",
        body={"restore_from_archive": "restoreFromArchive"},
        result=PROVISION,
        min_timeout=60.0,
    ),
    "list_workspace_archives": Route(
        "GET", "/workspace/archives", result=list_of("archives", ARCHIVE)
    ),
    "list_workspace_members": Route(
        "GET", "/workspace/members", result=list_of("members", MEMBER)
    ),
    "invite_workspace_member": Route(
        "POST",
        "/workspace/members",
        body=_invitee,
        result={
            "status": "status",
            "invitation": ("invitation", INVITATION),
            "invite_token": "invite_token",
            "invite_url": "invite_url",
        },
    ),
    "remove_workspace_member": Route(
        "DELETE", "/workspace/members/{userId}", path_params={"user_id": "userId"}
    ),
    "list_workspace_invitations": Route(
        "GET", "/workspace/invitations", result=list_of("invitations", INVITATION)
    ),
    "revoke_workspace_invitation": Route(
        "DELETE",
        "/workspace/invitations/{invitationId}",
        path_params={"invitation_id": "invitationId"},
    ),
    "list_my_invitations": Route(
        "GET",
        "/users/me/invitations",
        result=list_of("invitations", INVITATION),
        account_level=True,
    ),
    "accept_invitation": Route(
        "POST",
        "/users/me/invitations/{invitationId}/accept",
        path_params={"invitation_id": "invitationId"},
        result=object_of("invitation", INVITATION),
        account_level=True,
    ),
    "decline_invitation": Route(
        "POST",
        "/users/me/invitations/{invitationId}/decline",
        path_params={"invitation_id": "invitationId"},
        account_level=True,
    ),
    "leave_workspace": Route(
        "DELETE",
        "/users/me/workspaces/{workspaceId}",
        path_params={"workspace_id": "workspaceId"},
        account_level=True,
    ),
    "get_workspace_database": Route("GET", "/workspace/database", result=DATABASE_CONFIG),
    "switch_workspace_database": Route(
        "PUT",
        "/workspace/database",
        body=_database_switch,
        result={
            "mode": "mode",
            "status": "status",
            "reused": "reused",
            "retry": "retry",
            "message": "message",
        },
        min_timeout=60.0,
    ),
    "test_workspace_database_connection": Route(
        "POST",
        "/workspace/database/test",
        body=CONNECTION_INPUT,
        result={"success": "success", "error": "error"},
    ),
    "reveal_workspace_database_credentials": Route(
        "GET", "/workspace/database/credentials", result=DATABASE_CONFIG
    ),
    "get_resolution_config": Route("GET", "/workspace/resolution", result=RESOLUTION_CONFIG),
    "set_resolution_config": Route(
        "PUT", "/workspace/resolution", body=RESOLUTION_CONFIG, result=RESOLUTION_CONFIG
    ),
    "get_relations_config": Route("GET", "/workspace/relations", result=RELATIONS_CONFIG),
    "set_relations_config": Route(
        "PUT", "/workspace/relations", body=RELATIONS_CONFIG_INPUT, result=RELATIONS_CONFIG
    ),
    "list_reviews": Route(
        "GET",
        "/reviews",
        query={"status": "status", "band": "band", "limit": "limit", "offset": "offset"},
        result=_review_page,
    ),
    "get_review_stats": Route("GET", "/reviews/stats", result=REVIEW_STATS),
    "decide_review": Route(
        "POST",
        "/reviews/{pairId}/decision",
        path_params={"pair_id": "pairId"},
        body={
            "source_id": "sourceId",
            "target_id": "targetId",
            "action": "action",
            "merge_into": "mergeInto",
            "resolved_type": "resolvedType",
            "skip_reason": "skipReason",
        },
        result={
            "status": "status",
            "source_id": "sourceId",
            "target_id": "targetId",
            "merged_into": "mergedInto",
            "resolved_type": "resolvedType",
            "reviewed_by": "reviewedBy",
        },
    ),
    "reopen_review": Route(
        "POST",
        "/reviews/{pairId}/reopen",
        path_params={"pair_id": "pairId"},
        body={"source_id": "sourceId", "target_id": "targetId"},
        result={
            "status": "status",
            "source_id": "sourceId",
            "target_id": "targetId",
            "reversed_merge": "reversedMerge",
        },
    ),
}
