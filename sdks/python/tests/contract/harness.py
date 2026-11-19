"""Contract-test harness: validates captured REST requests, and response
bodies, against the pinned spec (``contract/nams-openapi.json``)."""

from __future__ import annotations

import copy
import json
import re
from dataclasses import dataclass, field
from functools import cache
from pathlib import Path
from typing import Any
from urllib.parse import parse_qsl, urlsplit

import httpx
from openapi_core import OpenAPI
from openapi_core.testing import MockRequest, MockResponse

CONTRACT_DIR = Path(__file__).resolve().parents[4] / "contract"
HTTP_METHODS = ("get", "put", "post", "delete", "options", "head", "patch", "trace")


def close_object_schemas(spec: dict[str, Any]) -> dict[str, Any]:
    """Make each object schema that lists properties, and sets no
    additionalProperties, closed: NAMS decodes request bodies strictly, and the
    spec cannot say so."""
    closed = copy.deepcopy(spec)

    def close(schema: Any) -> None:
        if not isinstance(schema, dict):
            return
        if isinstance(schema.get("properties"), dict):
            schema.setdefault("additionalProperties", False)
            for child in schema["properties"].values():
                close(child)
        if isinstance(schema.get("additionalProperties"), dict):
            close(schema["additionalProperties"])
        close(schema.get("items"))
        for key in ("allOf", "oneOf", "anyOf"):
            for part in schema.get(key) or []:
                close(part)

    for schema in (closed.get("components", {}).get("schemas") or {}).values():
        close(schema)
    for item in closed["paths"].values():
        for method, operation in item.items():
            if method not in HTTP_METHODS:
                continue
            for parameter in operation.get("parameters") or []:
                close(parameter.get("schema"))
            bodies = [
                operation.get("requestBody"),
                *(operation.get("responses") or {}).values(),
            ]
            for body in bodies:
                for media in ((body or {}).get("content") or {}).values():
                    close(media.get("schema"))
    return closed


@dataclass
class CapturedRequest:
    method: str
    path: str
    query: dict[str, str] = field(default_factory=dict)
    headers: dict[str, str] = field(default_factory=dict)
    body: Any = None

    @classmethod
    def of(cls, request: httpx.Request) -> CapturedRequest:
        url = urlsplit(str(request.url))
        content = request.content
        return cls(
            method=request.method,
            path=url.path,
            query=dict(parse_qsl(url.query)),
            headers=dict(request.headers),
            body=json.loads(content) if content else None,
        )


def _template_pattern(template: str) -> re.Pattern[str]:
    parts = re.split(r"(\{[^}]+\})", template)
    return re.compile(
        "^"
        + "".join("[^/]+" if p.startswith("{") else re.escape(p) for p in parts)
        + "$"
    )


def _causes(error: BaseException) -> list[BaseException]:
    chain: list[BaseException] = []
    current: BaseException | None = error
    while current is not None and current not in chain:
        chain.append(current)
        current = current.__cause__ or current.__context__
    return chain


def _messages(error: BaseException) -> list[str]:
    """openapi-core wraps the error that matters; this names it."""
    chain = _causes(error)
    if any(type(e).__name__ == "SecurityNotFound" for e in chain):
        return [
            "the Authorization header that the operation's security requires is missing"
        ]
    where = next(
        (
            f"{e.location} parameter {e.name}"
            for e in chain
            if hasattr(e, "location") and hasattr(e, "name")
        ),
        "",
    )
    leaves = [
        f"{'/'.join(str(p) for p in nested.absolute_path) or '/'}: {nested.message}"
        for e in chain
        for nested in getattr(e, "schema_errors", None) or []
    ]
    if leaves:
        return [f"{where}: {leaf}" if where else leaf for leaf in leaves]
    return [
        f"{where}: {chain[-1]}" if where else f"{type(chain[-1]).__name__}: {chain[-1]}"
    ]


class Contract:
    def __init__(self, spec: dict[str, Any]):
        self._spec = spec
        self._openapi = OpenAPI.from_dict(close_object_schemas(spec))
        self._host = spec["servers"][0]["url"].rstrip("/")
        # A literal segment wins over a parameter: /v1/entities/graph over /v1/entities/{id}.
        templates = sorted(spec["paths"], key=lambda t: (t.count("{"), t))
        self._templates = [(t, _template_pattern(t)) for t in templates]

    @classmethod
    def load(cls) -> Contract:
        return cls(_pinned_spec())

    def operation_of(self, request: CapturedRequest) -> str | None:
        """The operation (``METHOD /path``) that a request matches, or None."""
        method = request.method.lower()
        for template, pattern in self._templates:
            if pattern.match(request.path) and method in self._spec["paths"][template]:
                return f"{request.method.upper()} {template}"
        return None

    def validate_request(self, request: CapturedRequest) -> list[str]:
        """The ways a request breaks the spec: an empty list when it matches."""
        operation = self.operation_of(request)
        if operation is None:
            return [
                f"{request.method} {request.path}: no operation of the pinned spec matches"
            ]
        method, template = operation.split(" ", 1)
        declared = self._spec["paths"][template][method.lower()]
        errors = [
            f"query parameter {name} is not declared"
            for name in request.query
            if not any(
                p["in"] == "query" and p["name"] == name
                for p in declared.get("parameters") or []
            )
        ]
        if request.body is not None and "requestBody" not in declared:
            errors.append(f"{operation} declares no request body")
        result = self._openapi.unmarshal_request(self._mock_request(request))
        for error in result.errors:
            errors.extend(_messages(error))
        return errors

    def validate_response(self, operation: str, status: int, body: Any) -> list[str]:
        """The ways a response body breaks the schema of one status of an operation."""
        method, template = operation.split(" ", 1)
        declared = (self._spec["paths"].get(template) or {}).get(method.lower())
        if declared is None:
            return [f"the pinned spec has no {operation}"]
        response = (declared.get("responses") or {}).get(str(status))
        if response is None:
            return [f"{operation} declares no {status} response"]
        if not response.get("content"):
            return [] if body is None else [f"{operation} {status} declares no body"]
        if "application/json" not in response["content"]:
            return [] if body is None else [f"{operation} {status} declares no JSON body"]
        request = MockRequest(self._host, method.lower(), template)
        mock = MockResponse(
            json.dumps(body).encode(),
            status_code=status,
            content_type="application/json",
        )
        result = self._openapi.unmarshal_response(request, mock)
        return [m for error in result.errors for m in _messages(error)]

    def _mock_request(self, request: CapturedRequest) -> MockRequest:
        data = None if request.body is None else json.dumps(request.body).encode()
        return MockRequest(
            self._host,
            request.method.lower(),
            request.path,
            args=request.query,
            data=data,
            headers={
                k: v for k, v in request.headers.items() if k.lower() != "content-type"
            },
            content_type="application/json",
        )


@cache
def _pinned_spec() -> dict[str, Any]:
    return json.loads((CONTRACT_DIR / "nams-openapi.json").read_text())


def fixture_name(operation: str) -> str:
    method, path = operation.split(" ", 1)
    return (
        method.lower()
        + path.replace("{", "").replace("}", "").replace("/", "-")
        + ".json"
    )


def fixture(operation: str) -> dict[str, Any]:
    return json.loads((CONTRACT_DIR / "fixtures" / fixture_name(operation)).read_text())


def coverage(language: str) -> dict[str, str]:
    """The methods that coverage.json maps for a language, each with its
    operation. A method that sends two operations has one entry for each,
    named ``method (OPERATION)``."""
    manifest = json.loads((CONTRACT_DIR / "coverage.json").read_text())
    by_method: dict[str, list[str]] = {}
    for operation, entry in manifest.items():
        method = entry.get(language)
        if method not in (None, "pending"):
            by_method.setdefault(method, []).append(operation)
    return {
        (method if len(operations) == 1 else f"{method} ({operation})"): operation
        for method, operations in by_method.items()
        for operation in operations
    }


class Stub:
    """A local NAMS stand-in for respx: captures each request, and answers it
    with the fixture of the operation it matches (404 when there is none)."""

    def __init__(self, contract: Contract):
        self._contract = contract
        self.requests: list[CapturedRequest] = []

    def __call__(self, request: httpx.Request) -> httpx.Response:
        captured = CapturedRequest.of(request)
        self.requests.append(captured)
        operation = self._contract.operation_of(captured)
        path = (
            CONTRACT_DIR / "fixtures" / fixture_name(operation) if operation else None
        )
        if path is None or not path.exists():
            return httpx.Response(404, json={"error": "no fixture"})
        reply = json.loads(path.read_text())
        if reply["body"] is None:
            return httpx.Response(reply["status"])
        return httpx.Response(reply["status"], json=reply["body"])
