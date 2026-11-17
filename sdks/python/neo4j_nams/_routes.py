"""The REST route of each bridge method: how its params become the NAMS
request, and how the NAMS reply becomes the dict the client parses.

Field names are written as the pinned spec spells them, and NAMS mixes
camelCase and snake_case (``next_cursor``, ``refresh_token``). Values are
copied as they are, so user data (metadata, Cypher params and rows, tool-call
arguments) keeps its keys.
"""

from __future__ import annotations

from collections.abc import Callable, Mapping
from dataclasses import dataclass, field
from typing import Any, Union

# Pairs of an SDK name and a NAMS name. A request sends each SDK param under
# its NAMS name, and a result reads each NAMS field into its SDK name. A pair
# ``(name, fields)`` maps an object, or each object of a list, by ``fields``.
FieldMap = Mapping[str, Union[str, "tuple[str, FieldMap]"]]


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
        nams, nested = (to, None) if isinstance(to, str) else to
        value = params.get(sdk)
        if value is None:
            continue
        out[nams] = _each(value, nested, send) if nested else value
    return out


def read(raw: Any, fields: FieldMap) -> dict[str, Any]:
    """The SDK fields read from a NAMS object; a field NAMS left out is left out."""
    out: dict[str, Any] = {}
    if not isinstance(raw, dict):
        return out
    for sdk, to in fields.items():
        nams, nested = (to, None) if isinstance(to, str) else to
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

# NAMS sends no window; it names the source messages in ``sourceMsgIds``.
OBSERVATION: FieldMap = {
    "id": "id",
    "conversation_id": "conversationId",
    "content": "content",
    "window_start": "windowStart",
    "window_end": "windowEnd",
    "created_at": "createdAt",
}

REFLECTION: FieldMap = {
    "id": "id",
    "conversation_id": "conversationId",
    "content": "content",
    "created_at": "createdAt",
}

# NAMS names the relationship type ``relationshipType``.
RELATIONSHIP_REF: FieldMap = {
    "id": "id",
    "type": "type",
    "target_id": "targetId",
    "target_name": "targetName",
}

ENTITY: FieldMap = {
    "id": "id",
    "name": "name",
    "type": "type",
    "description": "description",
    "confidence": "confidence",
    "source_stage": "sourceStage",
    "created_at": "createdAt",
    "updated_at": "updatedAt",
    "relationships": ("relationships", RELATIONSHIP_REF),
}

# NAMS names the mention time ``createdAt``.
MENTION: FieldMap = {
    "conversation_id": "conversationId",
    "message_id": "messageId",
    "content": "content",
    "timestamp": "timestamp",
}

GRAPH_EDGE: FieldMap = {
    "id": "id",
    "source_id": "sourceId",
    "target_id": "targetId",
    "type": "type",
    "predicate": "predicate",
}

STEP: FieldMap = {
    "id": "id",
    "conversation_id": "conversationId",
    "reasoning": "reasoning",
    "action_taken": "actionTaken",
    "result": "result",
    "created_at": "createdAt",
}

TOOL_CALL: FieldMap = {
    "id": "id",
    "tool_name": "toolName",
    "output": "output",
    "status": "status",
    "duration_ms": "durationMs",
    "error": "error",
}

API_KEY: FieldMap = {
    "id": "id",
    "label": "label",
    "scopes": "scopes",
    "workspace_id": "workspaceId",
    "created_at": "createdAt",
    "expires_at": "expiresAt",
    "key": "key",
}

MESSAGE_INPUT: FieldMap = {"role": "role", "content": "content", "metadata": "metadata"}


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


def _entity_list(raw: Any, params: Mapping[str, Any]) -> dict[str, Any]:
    entities = list_of("entities", ENTITY)(raw, params)
    return {"entities": entities, "truncated": _filled(entities, params, 50)}


def _entity_graph(raw: Any, params: Mapping[str, Any]) -> dict[str, Any]:
    nodes = list_of("nodes", {"id": "id", "name": "name", "type": "type"})(raw, params)
    return {
        "nodes": nodes,
        "edges": list_of("edges", GRAPH_EDGE)(raw, params),
        "truncated": _filled(nodes, params, 250),
    }


ROUTES: dict[str, Route] = {
    "setup": NOOP,
    "teardown": NOOP,
    # NAMS has no workspace-wide delete.
    "clear_all_data": NOOP,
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
        # NAMS declares no threshold.
        body={"query": "query", "limit": "limit", "threshold": "threshold"},
        result=list_of("messages", MESSAGE),
    ),
    "clear_session": Route(
        "DELETE", "/conversations/{id}", path_params={"session_id": "id"}
    ),
    "delete_message": UNSUPPORTED,
    # Long-term
    "add_entity": Route(
        "POST",
        "/entities",
        # NAMS declares no entityType.
        body={
            "name": "name",
            "entity_type": "entityType",
            "type": "type",
            "description": "description",
        },
        result=ENTITY,
    ),
    "search_entities": Route(
        "POST",
        "/entities/search",
        body={"query": "query", "limit": "limit", "type": "type"},
        result=list_of("entities", ENTITY),
    ),
    "add_preference": UNSUPPORTED,
    "add_fact": UNSUPPORTED,
    "search_preferences": UNSUPPORTED,
    "get_entity_by_name": UNSUPPORTED,
    "get_related_entities": UNSUPPORTED,
    "add_relationship": UNSUPPORTED,
    "merge_duplicate_entities": UNSUPPORTED,
    # Reasoning
    "start_trace": UNSUPPORTED,
    "add_step": UNSUPPORTED,
    "record_tool_call": Route(
        "POST",
        "/reasoning/tool-calls",
        # NAMS declares no arguments or result; it requires input.
        body={
            "step_id": "stepId",
            "tool_name": "toolName",
            "arguments": "arguments",
            "result": "result",
            "status": "status",
            "duration_ms": "durationMs",
            "error": "error",
        },
        result=TOOL_CALL,
    ),
    "complete_trace": UNSUPPORTED,
    "get_trace_with_steps": UNSUPPORTED,
    "list_traces": UNSUPPORTED,
    "get_tool_stats": UNSUPPORTED,
    "get_similar_traces": UNSUPPORTED,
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
        query={"limit": "limit", "cursor": "cursor"},
        result=_conversation_page,
    ),
    "get_conversation_metadata": Route(
        "GET",
        "/conversations/{id}",
        path_params={"conversation_id": "id"},
        result=CONVERSATION,
    ),
    "delete_conversation": Route(
        "DELETE", "/conversations/{id}", path_params={"conversation_id": "id"}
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
        query={"type": "type", "limit": "limit"},
        result=_entity_list,
    ),
    "get_entity": Route(
        "GET", "/entities/{id}", path_params={"entity_id": "id"}, result=ENTITY
    ),
    "update_entity": Route(
        "PUT",
        "/entities/{id}",
        path_params={"entity_id": "id"},
        body={"name": "name", "description": "description"},
        # NAMS answers {status}, so the client reads the entity back.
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
        result={"entity_id": "entityId", "mentions": ("mentions", MENTION)},
    ),
    "merge_entities": Route(
        "POST",
        "/entities/{id}/merge",
        path_params={"source_id": "id"},
        body={"target_id": "targetId"},
        result={"source_id": "sourceId", "target_id": "targetId", "status": "status"},
    ),
    "get_entity_graph": Route(
        "GET",
        "/entities/graph",
        query={"limit": "limit"},
        result=_entity_graph,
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
            "steps": ("steps", STEP),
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
            "reasoning": "reasoning",
            "action_taken": "actionTaken",
            "result": "result",
        },
        result=STEP,
    ),
    "list_steps": Route(
        "GET",
        "/reasoning/steps",
        query={"conversation_id": "conversation_id"},
        result=list_of("steps", STEP),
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
    "list_api_keys": Route(
        "GET",
        "/auth/api-keys",
        query={"workspace_id": "workspace_id"},
        result=list_of("keys", API_KEY),
    ),
    "create_api_key": Route(
        "POST",
        "/auth/api-keys",
        body={"label": "label", "scopes": "scopes", "workspace_id": "workspaceId"},
        result=API_KEY,
    ),
    "revoke_api_key": Route(
        "DELETE", "/auth/api-keys/{id}", path_params={"key_id": "id"}
    ),
    "reveal_api_key": Route(
        "GET",
        "/auth/api-keys/{id}/reveal",
        path_params={"key_id": "id"},
        query={"workspace_id": "workspace_id"},
        result=API_KEY,
    ),
    "refresh_access_token": Route(
        "POST",
        "/auth/refresh",
        # NAMS reads refresh_token and answers with token.
        body={"refresh_token": "refreshToken"},
        result={
            "access_token": "accessToken",
            "refresh_token": "refresh_token",
            "expires_in": "expiresIn",
        },
    ),
}
