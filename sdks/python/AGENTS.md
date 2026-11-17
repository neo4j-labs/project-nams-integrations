# Python SDK

PyPI `neo4j-nams`, imported as `neo4j_nams`: `from neo4j_nams import
MemoryClient`. The client is async, built on `httpx`. Paths below are from
`sdks/python`; paths that start with `.github/` or `contract/` are from the
repository root. The rules for every SDK are in the root
[`AGENTS.md`](../../AGENTS.md).

## Commands

From `sdks/python`, after `uv sync --extra dev`:

| Check | Command |
|---|---|
| Unit, integration and contract tests | `uv run pytest -m unit`, `uv run pytest -m integration`, `uv run pytest -m contract` |
| E2E (skips without `MEMORY_ENDPOINT` and `MEMORY_API_KEY`) | `uv run pytest -m e2e -rs` |
| Lint | `uv run ruff check <files you changed>` |
| Build | `uv build` |

CI selects tests by marker. A test file sets `pytestmark`, or marks each test,
with `unit`, `integration`, `contract` or `e2e`; an unmarked test does not run
in CI. CI runs no linter, and the package as a whole does not pass
`ruff check .` or `ruff format --check .`: do not reformat code that you do
not change.

## Files

- `neo4j_nams/client.py`: `MemoryClient` and its namespaces `short_term`,
  `long_term`, `reasoning`, `query` and `auth` (`_ShortTerm`, `_LongTerm`, …).
  It uses REST when the endpoint has a `/v1` segment.
- `neo4j_nams/_routes.py`: the route table, `ROUTES`, keyed by bridge method
  name. `neo4j_nams/transport.py`: `RestTransport`, with its errors and
  retry, and `BridgeTransport`.
- `neo4j_nams/types.py`: the result dataclasses; `neo4j_nams/_parse.py` turns
  a route's result into them.
- `neo4j_nams/errors.py`: the error types. `neo4j_nams/__init__.py` exports
  the public names in `__all__`.
- `neo4j_nams/integrations/`: LangGraph and Pydantic AI.
- `conformance/server.py`: the TCK conformance server. Run it as the
  `python-conformance` job of `.github/workflows/tck-tests.yml` does.
- `tests/contract/test_contract.py`: one case per mapped method;
  `tests/contract/harness.py` validates against the pinned spec with
  `openapi-core`.

## Routes

A `ROUTES` value is `NOOP` (sends nothing), `UNSUPPORTED` (the REST transport
raises `NotSupportedError`), or a `Route(method, path, path_params=, query=,
body=, result=)`, with `path` below `/v1` and the spec's placeholders. A field
map is a dict `{"sdk_name": "namsName"}`, with the NAMS name as the spec
spells it. `("namsName", map)` maps a nested object, or each object of a list,
and `list_of(key, map)` reads the list of an envelope. A route that reshapes
uses a function: `get_conversation` reverses the page
(`_conversation_messages`).

## Adding a method

1. Add its `Case` to `CASES` in `tests/contract/test_contract.py`, keyed as
   `contract/coverage.json` names it (`short_term.create_conversation`):
   `call`, `maps`, and `sent` for a body that carries user data.
2. Add the `ROUTES` entry.
3. Add the namespace method in `client.py`:
   `await self._t.request("<bridge_method>", params)`, then a `parse_…`
   function from `_parse.py`. Add new types to `types.py` and export them from
   `__init__.py`.
4. Bridge: `BridgeTransport.request` posts every method to the bridge server.
   A REST-only method raises `NotSupportedError` there before any request; the
   first PR that maps one adds that check.
5. Python keeps no changelog: record a behaviour change in `README.md`.

## Errors

`MemoryError` is the base. A REST failure raises `BadRequestError` (400),
`InvalidLimitError` (400 `invalid_limit`, with `max`), `AuthenticationError`
(401), `ForbiddenError` (403, an `AuthenticationError`), `ConflictError` (409),
`UnprocessableEntityError` (422), `ExternalDatabaseError` (424),
`RateLimitError` (429) or `ServiceUnavailableError` (503). Any other status,
404 included, raises `TransportError`, the base of the 400, 409, 422, 424, 429
and 503 types, with `status_code`, `body`, `code` and `retry_after`.
`AuthenticationError` carries `status_code` and `body`. `ConnectionError`
(exported as `MemoryConnectionError`), `ValidationError` (the SDK's own check,
before a request) and `NotSupportedError` complete the set. The client options
are `max_retries` and `max_retry_wait` (seconds); cancelling the task stops a
request and the wait before a retry.
