# Python SDK

The rules for every SDK are in [`sdks/AGENTS.md`](../AGENTS.md).

PyPI `neo4j-nams`, imported as `neo4j_nams`. The client is async, on `httpx`.

CI: `python-tests` in Client Tests, `python-conformance` in TCK Tests, and
`python` and `python-ontology` in E2E.

## Public API

- **`MemoryClient` holds the namespaces** (`short_term`, `long_term`,
  `reasoning`, `query`, `auth`, `ontology`). Methods are snake_case
  coroutines.
- **A field that NAMS names with a Python keyword takes a trailing
  underscore**: `from` is `from_`. A route's field map names both.
- **Required arguments are positional; optional ones are keyword-only**, with
  a default.
- **An absent value is `None`.**
- **A public name is exported from the package and listed in `__all__`.**
- **Errors are classes under the SDK's `MemoryError`**, whose name, like
  `ConnectionError`'s, shadows a builtin; the package exports the latter as
  `MemoryConnectionError`. The 400, 409, 422, 424, 429 and 503 kinds subclass
  `TransportError` (`status_code`, `body`, `code`, `retry_after`);
  `ForbiddenError` subclasses `AuthenticationError` (`status_code`, `body`).
  Any other status, 404 included, is a plain `TransportError`, not
  `NotFoundError`. `ValidationError` is the SDK's own check, before
  any request.
- **The client options are `max_retries` and `max_retry_wait` (seconds).**
  Cancelling the task stops a request and the wait before a retry. The
  workspace option is `workspace_id`.

## Tests

- **CI selects tests by marker.** A test file sets `pytestmark`, or marks each
  test, with `unit`, `integration`, `contract` or `e2e`; an unmarked test runs
  in no CI job.
- **CI runs no linter.** Check only the files that you change with Ruff.
- **The ontology pending-type e2e test runs only in `python-ontology`**,
  which resets the workspace's ontology; the other e2e jobs skip it.

The changelog is the SDK's, under `[Unreleased]`.
