"""Transport abstraction with two implementations: bridge and REST."""

from __future__ import annotations

import asyncio
import inspect
from abc import ABC, abstractmethod
from typing import Any, Awaitable, Callable
from urllib.parse import quote, urlencode

import httpx

from ._routes import NOOP, ROUTES, UNSUPPORTED, Route, read, send
from .errors import (
    AuthenticationError,
    BadRequestError,
    ConflictError,
    ConnectionError as MemoryConnectionError,
    ExternalDatabaseError,
    ForbiddenError,
    InvalidLimitError,
    NotSupportedError,
    RateLimitError,
    ServiceUnavailableError,
    TransportError,
    UnprocessableEntityError,
    ValidationError,
)


TokenProvider = Callable[[], str | Awaitable[str]]


class Transport(ABC):
    @abstractmethod
    async def connect(self) -> None: ...

    @abstractmethod
    async def close(self) -> None: ...

    @abstractmethod
    async def request(self, method: str, params: dict[str, Any] | None = None) -> Any: ...


# Methods of the hosted REST API that the TCK bridge protocol has no method for.
_REST_ONLY = frozenset(
    {
        "list_api_keys",
        "create_api_key",
        "revoke_api_key",
        "rotate_api_key",
        "reveal_api_key",
        "refresh_access_token",
        "delete_user_memory",
        "get_extraction_status",
        "expand_graph",
        "count_entities",
        "bulk_add_entities",
        "bulk_add_relationships",
        "search_steps",
        "link_trace_to_message",
        "get_skill_capabilities",
        "generate_skill",
        "get_skill_run",
        "list_skills",
        "get_skill",
        "review_skill",
        "publish_skill",
        "delete_skill",
        "list_published_skills",
        "download_skill",
        "verify_skill",
        "explain_skill_provenance",
        "get_skill_drift",
        "get_skill_governance",
        "preview_skill_edit",
        "commit_skill_edit",
        "extract_skill_subprocedure",
        "list_ontologies",
        "get_ontology",
        "get_ontology_version",
        "get_active_ontology",
        "clone_ontology",
        "create_ontology",
        "update_ontology",
        "activate_ontology",
        "delete_ontology",
        "import_ontology",
        "diff_ontology",
        "migrate_ontology",
        "get_ontology_migration",
        "list_pending_types",
        "map_pending_type",
        "create_workspace",
        "list_workspaces",
        "get_workspace",
        "rename_workspace",
        "delete_workspace",
        "provision_workspace",
        "reprovision_workspace",
        "list_workspace_archives",
        "list_workspace_members",
        "invite_workspace_member",
        "remove_workspace_member",
        "list_workspace_invitations",
        "revoke_workspace_invitation",
        "list_my_invitations",
        "accept_invitation",
        "decline_invitation",
        "leave_workspace",
        "get_workspace_database",
        "switch_workspace_database",
        "test_workspace_database_connection",
        "reveal_workspace_database_credentials",
        "get_resolution_config",
        "set_resolution_config",
        "get_relations_config",
        "set_relations_config",
        "list_reviews",
        "get_review_stats",
        "decide_review",
        "reopen_review",
    }
)

# The only bridge method that the TCK bridge protocol gives a user.
_TAKES_USER = "create_conversation"
# Params that only NAMS takes: the TCK bridge protocol has no field for them in
# these methods.
_REST_ONLY_PARAMS: dict[str, tuple[str, ...]] = {
    "list_conversations": ("cursor",),
    "delete_conversation": ("purge",),
    "add_entity": ("properties",),
    "search_entities": ("type",),
    "get_entity_by_name": ("type",),
    "get_related_entities": ("limit",),
    "list_entities": ("sort", "order", "cursor", "from_", "to"),
    "get_entity_graph": ("limit", "type", "from_", "to"),
    "add_relationship": ("confidence",),
    "start_trace": ("metadata", "triggered_by_message_id"),
    "record_step": ("trace_id", "metadata"),
    "record_tool_call": ("message_id", "touched_entity_ids"),
    "complete_trace": ("error_kind", "metrics", "related_entity_ids"),
    "list_traces": ("offset",),
    "get_similar_traces": ("min_score", "session_id"),
    "cypher_query": ("offset",),
}


class BridgeTransport(Transport):
    """TCK bridge protocol — POST {endpoint}/{snake_case_method}."""

    def __init__(
        self,
        endpoint: str,
        api_key: str | None = None,
        timeout: float = 30.0,
        headers: dict[str, str] | None = None,
    ):
        self._endpoint = endpoint.rstrip("/")
        self._api_key = api_key
        self._headers = dict(headers or {})
        self._client = httpx.AsyncClient(timeout=timeout)

    async def connect(self) -> None:
        try:
            await self.request("setup")
        except Exception:
            pass

    async def close(self) -> None:
        await self._client.aclose()

    async def request(self, method: str, params: dict[str, Any] | None = None) -> Any:
        if method in _REST_ONLY:
            raise NotSupportedError(
                f"Method '{method}' is not supported by BridgeTransport: it is REST-only"
            )
        if method != _TAKES_USER and (params or {}).get("user_id") is not None:
            raise NotSupportedError(
                f"Method '{method}' takes no user on BridgeTransport: a user is REST-only"
            )
        for param in _REST_ONLY_PARAMS.get(method, ()):
            if (params or {}).get(param) is not None:
                raise NotSupportedError(
                    f"Method '{method}' takes no '{param}' on BridgeTransport: it is REST-only"
                )
        url = f"{self._endpoint}/{method}"
        body = {k: v for k, v in (params or {}).items() if v is not None}

        try:
            resp = await self._client.post(url, json=body, headers=self._build_headers())
        except httpx.RequestError as e:
            raise MemoryConnectionError(f"Request to {url} failed: {e}") from e

        return _parse_response(resp, method)

    def _build_headers(self) -> dict[str, str]:
        headers = {"Content-Type": "application/json", **self._headers}
        if self._api_key:
            headers["Authorization"] = f"Bearer {self._api_key}"
        return headers


_DEFAULT_MAX_RETRIES = 2
_DEFAULT_MAX_RETRY_WAIT = 120.0


class RestTransport(Transport):
    """Hosted REST API at https://memory.neo4jlabs.com/v1."""

    def __init__(
        self,
        endpoint: str,
        api_key: str | None = None,
        timeout: float = 30.0,
        token_provider: TokenProvider | None = None,
        headers: dict[str, str] | None = None,
        max_retries: int = _DEFAULT_MAX_RETRIES,
        max_retry_wait: float = _DEFAULT_MAX_RETRY_WAIT,
        workspace_id: str | None = None,
    ):
        self._endpoint = endpoint.rstrip("/")
        self._api_key = api_key
        self._token_provider = token_provider
        self._headers = dict(headers or {})
        self._workspace_id = workspace_id or None
        self._timeout = timeout
        self._client = httpx.AsyncClient(timeout=timeout)
        self._max_retries = max_retries
        self._max_retry_wait = max_retry_wait

    async def connect(self) -> None:
        try:
            resp = await self._client.get(
                f"{self._endpoint}/conversations",
                params={"limit": 1},
                headers=await self._build_headers(),
            )
        except httpx.RequestError as e:
            raise MemoryConnectionError(f"Failed to connect: {e}") from e
        if resp.status_code in (401, 403):
            auth_error = ForbiddenError if resp.status_code == 403 else AuthenticationError
            raise auth_error(
                f"Authentication failed: {resp.status_code}", resp.status_code, _safe_json(resp)
            )
        if resp.status_code == 400:
            raise _rest_error("connect", resp)

    async def close(self) -> None:
        await self._client.aclose()

    async def request(self, method: str, params: dict[str, Any] | None = None) -> Any:
        route = ROUTES.get(method)
        if route is None:
            raise NotSupportedError(f"Method '{method}' not supported by RestTransport")
        if route is NOOP:
            return None
        if route is UNSUPPORTED:
            raise NotSupportedError(f"Method '{method}' has no equivalent in the hosted REST API")

        params = params or {}
        route = route.scoped(params)
        missing = route.missing_param(params)
        if missing is not None:
            raise ValidationError(
                f"Method '{method}' needs '{missing}' on the REST transport: NAMS requires it"
            )
        unserved = route.out_of_range(params)
        if unserved is not None:
            param, (low, high) = unserved
            raise ValidationError(
                f"Method '{method}' takes '{param}' from {low} to {high} on the REST "
                "transport: NAMS serves no other"
            )
        path = route.path
        for param, placeholder in route.path_params.items():
            v = params.get(param)
            if v is None or v == "":
                raise TransportError(
                    f"Missing path param '{param}' for method '{method}'", 400, params
                )
            path = path.replace("{" + placeholder + "}", quote(str(v), safe=""))

        query = send(params, route.query)
        body_obj: Any = None
        if callable(route.body):
            body_obj = route.body(params)
        elif route.body is not None:
            body_obj = send(params, route.body)

        url = f"{self._endpoint}{path}"
        if query:
            url = f"{url}?{urlencode(query)}"

        retries = 0
        while True:
            try:
                raw = await self._attempt(method, route, url, body_obj)
                break
            except (TransportError, MemoryConnectionError) as error:
                if (
                    route.not_found_is_none
                    and isinstance(error, TransportError)
                    and error.status_code == 404
                ):
                    return None
                wait = _retry_wait(
                    error, route.method, retries, self._max_retries, self._max_retry_wait
                )
                if wait is None:
                    raise
            await asyncio.sleep(wait)
            retries += 1
        result = raw
        if raw is not None and callable(route.result):
            result = route.result(raw, params)
        elif isinstance(raw, dict) and route.result is not None:
            result = read(raw, route.result)
        follow_up = route.followed_by(params, result) if route.followed_by else None
        if follow_up is None:
            return result
        return await self.request(*follow_up)

    async def _attempt(self, method: str, route: Route, url: str, body_obj: Any) -> Any:
        timeout = (
            httpx.USE_CLIENT_DEFAULT
            if route.min_timeout is None
            else max(self._timeout, route.min_timeout)
        )
        try:
            resp = await self._client.request(
                route.method,
                url,
                json=body_obj,
                headers=await self._build_headers(not route.account_level),
                timeout=timeout,
            )
        except httpx.RequestError as e:
            raise MemoryConnectionError(f"Request to {url} failed: {e}") from e

        if resp.status_code in (401, 403):
            auth_error = ForbiddenError if resp.status_code == 403 else AuthenticationError
            body = _safe_json(resp)
            raise auth_error(
                _failed_message(method, resp.status_code, *_code_and_text(body)),
                resp.status_code,
                body,
            )
        if resp.status_code == 204:
            return None
        if resp.status_code >= 400:
            raise _rest_error(method, resp)
        if route.binary:
            return resp.content

        if not resp.content:
            return None

        return resp.json()

    async def _build_headers(self, in_workspace: bool = True) -> dict[str, str]:
        headers = dict(self._headers)
        if (
            in_workspace
            and self._workspace_id
            and not any(k.lower() == "x-workspace-id" for k in headers)
        ):
            headers["X-Workspace-Id"] = self._workspace_id
        token: str | None = self._api_key
        if self._token_provider is not None:
            result = self._token_provider()
            if inspect.isawaitable(result):
                token = await result
            else:
                token = result  # type: ignore[assignment]
        if token:
            headers["Authorization"] = f"Bearer {token}"
        headers.setdefault("Content-Type", "application/json")
        return headers


_STATUS_ERRORS: dict[int, type[TransportError]] = {
    400: BadRequestError,
    409: ConflictError,
    422: UnprocessableEntityError,
    424: ExternalDatabaseError,
    429: RateLimitError,
    503: ServiceUnavailableError,
}


# Codes NAMS refuses with before it acts, by status, so a request refused with
# one and a Retry-After is safe to send again.
_REFUSALS: dict[int, tuple[str, ...]] = {
    409: ("database_busy",),
    429: ("rate_limited",),
    503: ("writes_paused", "user_partition_not_ready"),
}


def _retry_wait(
    error: TransportError | MemoryConnectionError,
    http_method: str,
    retries: int,
    max_retries: int,
    max_retry_wait: float,
) -> float | None:
    """Seconds to wait before sending again after error, or None to give up.

    A refusal waits its Retry-After. A timeout or a dropped connection may
    have reached NAMS, so only a GET, PUT or DELETE is sent again, after 0.5s
    and then 1s.
    """
    if retries >= max_retries:
        return None
    if isinstance(error, MemoryConnectionError):
        return 0.5 * 2**retries if http_method != "POST" else None
    if error.retry_after is None or error.code not in _REFUSALS.get(error.status_code or 0, ()):
        return None
    if error.retry_after > max_retry_wait:
        return None
    return error.retry_after


def _code_and_text(body: Any) -> tuple[Any, Any]:
    """The NAMS code and text of an error body: a code field wins over error, and message over error."""
    fields = body if isinstance(body, dict) else {}
    return fields.get("code") or fields.get("error"), fields.get("message") or fields.get("error")


def _failed_message(method: str, status: int, code: Any, said: Any) -> str:
    """``<method> failed: HTTP <status>``, then the code and the text where present, without repeating one."""
    detail = "".join(f": {part}" for part in dict.fromkeys((code, said)) if part)
    return f"{method} failed: HTTP {status}{detail}"


def _rest_error(method: str, resp: httpx.Response) -> TransportError:
    body = _safe_json(resp)
    fields = body if isinstance(body, dict) else {}
    code, said = _code_and_text(body)
    message = _failed_message(method, resp.status_code, code, said)
    retry_after = _retry_after_seconds(resp)
    if resp.status_code == 400 and code == "invalid_limit":
        return InvalidLimitError(
            message, 400, body, code=code, retry_after=retry_after, max=fields.get("max")
        )
    return _STATUS_ERRORS.get(resp.status_code, TransportError)(
        message, resp.status_code, body, code=code, retry_after=retry_after
    )


def _retry_after_seconds(resp: httpx.Response) -> int | None:
    """Retry-After in seconds; an HTTP date counts as no header."""
    value = resp.headers.get("Retry-After", "").strip()
    return int(value) if value.isdigit() else None


def _parse_response(resp: httpx.Response, method: str) -> Any:
    if resp.status_code in (401, 403):
        raise AuthenticationError(f"Authentication failed: {resp.status_code}")
    if resp.status_code == 204:
        return None
    if resp.status_code >= 400:
        raise TransportError(
            f"{method} failed: HTTP {resp.status_code}",
            resp.status_code,
            _safe_json(resp),
        )
    if not resp.content:
        return None
    text = resp.text
    if not text or text == "null":
        return None
    return resp.json()


def _safe_json(resp: httpx.Response) -> Any:
    try:
        return resp.json()
    except Exception:
        return resp.text
