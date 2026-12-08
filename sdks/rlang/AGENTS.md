# R SDK

The rules for every SDK are in [`sdks/AGENTS.md`](../AGENTS.md).

R package `neo4j.nams`. Classes are R6, and HTTP is httr2.

CI: `rlang-tests` and `rlang-check` in Client Tests, `rlang-conformance` in
TCK Tests, and `rlang` and `rlang-ontology` in E2E.

## Public API

- **`MemoryClient` holds the namespaces** (`short_term`, `long_term`,
  `reasoning`, `query`, `auth`, `ontology`), reached with `$`. Methods are
  snake_case. R6 reserves `clone`, so no method has that name.
- **Optional arguments are named, with a `NULL` default.** An absent value is
  `NULL`.
- **A read keeps the order in which NAMS sent the fields.**
- **A result names its fields as the other SDKs do, in snake_case**, on both
  transports: a graph edge's `source` and `target`, not NAMS's `sourceId` and
  `targetId`.
- **A failure is a condition of class `nams_error`**, matched by class. A 401
  is a `nams_authentication_error`, and a 403 a `nams_forbidden_error`, which
  is also a `nams_authentication_error`; both carry `status` and `body`. Any
  other status is a `nams_transport_error`, with `status`, `body`, `code`,
  `retry_after` (seconds) and, for `invalid_limit`, `max`. A 400, 409, 422,
  424, 429 or 503 has its own class first, as `nams_bad_request_error` (and
  `nams_invalid_limit_error`) does. The SDK's own check of an argument, before
  any request, stops with a `nams_validation_error`.
- **R has no `NotSupported` class.** The REST transport's unsupported route
  stops with a plain error. A REST-only method on the bridge transport, or a
  value that only REST carries, stops with a `nams_rest_only_error`, before
  any request, and so does a `user_id` on any method but
  `create_conversation()`.
- **The client options are `max_retries` and `max_retry_wait` (seconds).** An
  interrupt stops a request and the wait before a retry. The workspace option
  is `workspace_id`.
- **`NAMESPACE` is kept by hand.** Export a new public name there, and give
  it the `@export` tag that the others have.
- **`man/` is roxygen's, from its Rd roclet only.** Document each export, its
  `@param`s and its `@return` in the roxygen comment, run
  `Rscript -e 'roxygen2::roxygenise(roclets = "rd")'` in
  `sdks/rlang/neo4j.nams` with the roxygen2 version that `rlang-check` pins,
  and commit `man/`. `rlang-check` fails when `man/` differs from what that
  run writes, and on any `R CMD check --as-cran` warning.

## Tests

- **`rlang-tests` runs a test file only when its name is in the job's
  filter.** Add each new test file there, or it never runs in CI.
- **The E2E job runs only the `e2e-hosted` tests**, `rlang-ontology` only the
  `e2e-ontology` test, which resets the workspace's ontology, and
  `rlang-conformance` the integration test, which needs a bridge server.
- **The tests source the package code without installing it**, so they do
  not catch a missing export.
- **`rlang-check` runs every test file from the built package**, where
  `contract/` is absent: a contract test skips there, and any other test
  needs neither the network nor a file outside the package.

The changelog is the package's NEWS file, under the development version.
