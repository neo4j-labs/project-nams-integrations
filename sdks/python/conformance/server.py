"""TCK bridge conformance server for the Python client.

Serves the TCK HTTP bridge protocol (POST /{snake_case_method}, JSON bodies)
and answers each request by calling the matching MemoryClient method.

Usage, from sdks/python:

    MEMORY_ENDPOINT=http://localhost:3001 TCK_BRIDGE_PORT=3002 \\
        uv run python -m conformance.server
    # Then from the TCK repo:
    uv run pytest -m bronze --bridge-url http://localhost:3002
"""

from __future__ import annotations

import asyncio
import dataclasses
import json
import logging
import os
import sys
from collections.abc import Awaitable, Callable, Coroutine
from dataclasses import dataclass
from http.server import BaseHTTPRequestHandler, HTTPServer
from typing import Any, TypeVar
from urllib.parse import urlsplit

from neo4j_nams import MemoryClient, NotSupportedError
from neo4j_nams import MemoryError as ClientError

PROTOCOL_VERSION = "0.2.0"

logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class Reply:
    status: int
    body: bytes = b""


Args = dict[str, Any]
Method = Callable[[MemoryClient, Args], Awaitable[Any]]

_NO_CONTENT = object()


def _opt(args: Args, *names: str) -> Args:
    """The optional arguments the caller sent, so the client's defaults apply to the rest."""
    return {n: args[n] for n in names if args.get(n) is not None}


def _void(call: Method) -> Method:
    async def run(c: MemoryClient, a: Args) -> Any:
        await call(c, a)
        return _NO_CONTENT

    return run


def _deleted(call: Method) -> Method:
    async def run(c: MemoryClient, a: Args) -> Any:
        return {"deleted": await call(c, a)}

    return run


async def _setup(c: MemoryClient, a: Args) -> Any:
    return {"ok": True, "protocol_version": PROTOCOL_VERSION}


async def _teardown(c: MemoryClient, a: Args) -> Any:
    return _NO_CONTENT


_LIFECYCLE: dict[str, Method] = {
    "setup": _setup,
    "teardown": _teardown,
    "clear_all_data": _void(lambda c, a: c.clear_all_data()),
}

_SHORT_TERM: dict[str, Method] = {
    "add_message": lambda c, a: c.short_term.add_message(
        a["session_id"], a["role"], a["content"], **_opt(a, "metadata")
    ),
    "get_conversation": lambda c, a: c.short_term.get_conversation(
        a["session_id"], **_opt(a, "limit")
    ),
    "search_messages": lambda c, a: c.short_term.search_messages(
        a["query"], **_opt(a, "session_id", "limit", "threshold")
    ),
    "list_sessions": lambda c, a: c.short_term.list_sessions(**_opt(a, "limit")),
    "delete_message": _deleted(lambda c, a: c.short_term.delete_message(a["message_id"])),
    "clear_session": _void(lambda c, a: c.short_term.clear_session(a["session_id"])),
}

_LONG_TERM: dict[str, Method] = {
    "add_entity": lambda c, a: c.long_term.add_entity(
        a["name"], a["entity_type"], **_opt(a, "description")
    ),
    "add_preference": lambda c, a: c.long_term.add_preference(
        a["category"], a["preference"], **_opt(a, "context")
    ),
    "add_fact": lambda c, a: c.long_term.add_fact(a["subject"], a["predicate"], a["obj"]),
    "search_entities": lambda c, a: c.long_term.search_entities(a["query"], **_opt(a, "limit")),
    "search_preferences": lambda c, a: c.long_term.search_preferences(
        a["query"], **_opt(a, "category", "limit")
    ),
    "get_entity_by_name": lambda c, a: c.long_term.get_entity_by_name(a["name"]),
    "get_related_entities": lambda c, a: _related(c, a),
}

_REASONING: dict[str, Method] = {
    "start_trace": lambda c, a: c.reasoning.start_trace(a["session_id"], a["task"]),
    "add_step": lambda c, a: c.reasoning.add_step(
        a["trace_id"], **_opt(a, "thought", "action", "observation")
    ),
    "record_tool_call": lambda c, a: c.reasoning.record_tool_call(
        a["step_id"],
        a["tool_name"],
        a.get("arguments", {}),
        **_opt(a, "result", "status", "duration_ms", "error"),
    ),
    "complete_trace": lambda c, a: c.reasoning.complete_trace(
        a["trace_id"], **_opt(a, "outcome", "success")
    ),
    "get_trace_with_steps": lambda c, a: c.reasoning.get_trace_with_steps(a["trace_id"]),
    "list_traces": lambda c, a: _traces(c, a),
    "get_tool_stats": lambda c, a: c.reasoning.get_tool_stats(**_opt(a, "tool_name")),
}

_GOLD: dict[str, Method] = {
    "add_relationship": lambda c, a: c.long_term.add_relationship(
        a["source_id"], a["target_id"], a["relationship_type"], **_opt(a, "properties")
    ),
    "merge_duplicate_entities": lambda c, a: c.long_term.merge_duplicate_entities(
        a["source_id"], a["target_id"], **_opt(a, "canonical_name")
    ),
    "get_similar_traces": lambda c, a: c.reasoning.get_similar_traces(
        a["task"], **_opt(a, "limit", "success_only")
    ),
}

async def _traces(c: MemoryClient, a: Args) -> Any:
    return (await c.reasoning.list_traces(**_opt(a, "session_id", "limit"))).traces


async def _conversations(c: MemoryClient, a: Args) -> Any:
    return (await c.short_term.list_conversations(**_opt(a, "limit"))).conversations


async def _related(c: MemoryClient, a: Args) -> Any:
    return (
        await c.long_term.get_related_entities(
            a["entity_id"], **_opt(a, "relationship_type", "depth")
        )
    ).entities


async def _entities(c: MemoryClient, a: Args) -> Any:
    return (await c.long_term.list_entities(**_opt(a, "type", "limit"))).entities


_PLATINUM: dict[str, Method] = {
    "create_conversation": lambda c, a: c.short_term.create_conversation(
        user_id=a["user_id"], **_opt(a, "metadata")
    ),
    "list_conversations": lambda c, a: _conversations(c, a),
    "get_conversation_metadata": lambda c, a: c.short_term.get_conversation_metadata(
        a["conversation_id"]
    ),
    "delete_conversation": _void(
        lambda c, a: c.short_term.delete_conversation(a["conversation_id"])
    ),
    "get_context": lambda c, a: c.short_term.get_context(a["conversation_id"]),
    "bulk_add_messages": lambda c, a: c.short_term.bulk_add_messages(
        a["conversation_id"], a["messages"]
    ),
    "get_observations": lambda c, a: c.short_term.get_observations(
        a["conversation_id"], **_opt(a, "limit")
    ),
    "get_reflections": lambda c, a: c.short_term.get_reflections(a["conversation_id"]),
    "list_entities": lambda c, a: _entities(c, a),
    "get_entity": lambda c, a: c.long_term.get_entity(a["entity_id"]),
    "update_entity": lambda c, a: c.long_term.update_entity(
        a["entity_id"], **_opt(a, "name", "description")
    ),
    "delete_entity": _void(lambda c, a: c.long_term.delete_entity(a["entity_id"])),
    "set_entity_feedback": lambda c, a: c.long_term.set_entity_feedback(
        a["entity_id"], user_score=a["user_score"], confirmed=a["confirmed"]
    ),
    "get_entity_history": lambda c, a: c.long_term.get_entity_history(a["entity_id"]),
    "merge_entities": lambda c, a: c.long_term.merge_entities(a["source_id"], a["target_id"]),
    "get_entity_graph": lambda c, a: c.long_term.get_entity_graph(),
    "record_step": lambda c, a: c.reasoning.record_step(
        conversation_id=a["conversation_id"],
        reasoning=a["reasoning"],
        action_taken=a["action_taken"],
        **_opt(a, "result"),
    ),
    "list_steps": lambda c, a: c.reasoning.list_steps(a["conversation_id"]),
    "explain_step": lambda c, a: c.reasoning.explain_step(a["step_id"]),
    "get_trace_by_conversation": lambda c, a: c.reasoning.get_trace_by_conversation(
        a["conversation_id"]
    ),
    "get_entity_provenance": lambda c, a: c.reasoning.get_entity_provenance(a["entity_id"]),
    "cypher_query": lambda c, a: c.query.cypher(a["cypher"], **_opt(a, "params")),
}

METHODS: dict[str, Method] = {
    **_LIFECYCLE,
    **_SHORT_TERM,
    **_LONG_TERM,
    **_REASONING,
    **_GOLD,
    **_PLATINUM,
}


class _MissingParameter(Exception):
    pass


class _Args(dict):
    def __missing__(self, name: str) -> Any:
        raise _MissingParameter(name)


def _to_json(value: Any) -> Any:
    """Dataclasses to dicts, without None fields.

    The TCK reads optional fields with a default, such as
    `d.get("properties", {})`, and its models reject an explicit null there.
    """
    if dataclasses.is_dataclass(value) and not isinstance(value, type):
        return {
            f.name: _to_json(getattr(value, f.name))
            for f in dataclasses.fields(value)
            if getattr(value, f.name) is not None
        }
    if isinstance(value, list):
        return [_to_json(v) for v in value]
    return value


def _json(status: int, value: Any) -> Reply:
    return Reply(status, json.dumps(value).encode())


def _error(status: int, message: str) -> Reply:
    return _json(status, {"error": message})


async def handle(client: MemoryClient, method: str, body: bytes) -> Reply:
    """Answer one bridge request: POST /{method} with a JSON object body."""
    call = METHODS.get(method)
    if call is None:
        return _error(404, f"Unknown method: {method}")
    try:
        args = json.loads(body) if body else {}
    except ValueError as e:
        return _error(400, f"Body is not JSON: {e}")
    if not isinstance(args, dict):
        return _error(400, "Body must be a JSON object")

    try:
        result = await call(client, _Args(args))
    except _MissingParameter as e:
        return _error(400, f"Missing parameter: {e}")
    except NotSupportedError as e:
        return _error(501, f"{type(e).__name__}: {e}")
    except Exception as e:
        logger.exception("%s failed", method)
        return _error(500, f"{type(e).__name__}: {e}")

    if result is _NO_CONTENT:
        return Reply(204)
    return _json(200, _to_json(result))


T = TypeVar("T")


class BridgeServer(HTTPServer):
    """Serves the bridge protocol on one thread and one event loop.

    The client's HTTP connections belong to the loop they were opened on, so
    every request runs on the same loop, one at a time.
    """

    def __init__(self, client: MemoryClient, address: tuple[str, int]):
        super().__init__(address, _RequestHandler)
        self.client = client
        self._loop = asyncio.new_event_loop()

    def run(self, coro: Coroutine[Any, Any, T]) -> T:
        return self._loop.run_until_complete(coro)

    def server_close(self) -> None:
        super().server_close()
        self._loop.close()


class _RequestHandler(BaseHTTPRequestHandler):
    server: BridgeServer

    def do_POST(self) -> None:
        method = urlsplit(self.path).path.lstrip("/")
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        reply = self.server.run(handle(self.server.client, method, body))

        self.send_response(reply.status)
        if reply.status != 204:
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(reply.body)))
        self.end_headers()
        self.wfile.write(reply.body)


def main() -> None:
    logging.basicConfig(level=logging.INFO)
    endpoint = os.environ.get("MEMORY_ENDPOINT")
    if not endpoint:
        sys.exit("Set MEMORY_ENDPOINT to the upstream service URL")
    port = int(os.environ.get("TCK_BRIDGE_PORT", "3001"))

    client = MemoryClient(endpoint, api_key=os.environ.get("MEMORY_API_KEY") or None)
    server = BridgeServer(client, ("0.0.0.0", port))
    try:
        server.run(client.connect())
    except ClientError as e:
        logger.warning("connect failed: %s", e)

    print(f"Python conformance server running on http://localhost:{port}", flush=True)
    print(f"Upstream: {endpoint}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.run(client.close())
        server.server_close()


if __name__ == "__main__":
    main()
