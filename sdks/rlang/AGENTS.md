# R SDK

R package `neo4j.nams` in `neo4j.nams/`: `library(neo4j.nams)`, then
`MemoryClient$new(endpoint, api_key = …)`. Classes are R6 and HTTP is httr2.
Paths below are from `sdks/rlang/neo4j.nams`. The rules for every SDK are in
the root [`AGENTS.md`](../../AGENTS.md).

- **Add or change a REST method:** read [Adding a method](ADDING_A_METHOD.md):
  the route table and the steps, with an example.

## Commands

The tests source `R/` and run testthat, without installing the package. From
`sdks/rlang/neo4j.nams`, the unit and contract tests, as CI runs them:

```sh
Rscript -e 'library(R6); library(httr2); library(jsonlite); library(testthat); for (f in list.files("R", full.names = TRUE)) source(f); test_dir("tests/testthat", reporter = "summary", filter = "integration|e2e-hosted", invert = TRUE, stop_on_failure = TRUE)'
```

For the contract tests only, use `filter = "^contract"`; for the e2e tests,
`filter = "e2e-hosted"`. Both without `invert`.

CI runs a test file only when its name is in the `filter` of the last step of
the `rlang-tests` job in `.github/workflows/client-tests.yml`: add a new
`tests/testthat/test-<name>.R` there. `tests/testthat/test-integration.R`
needs a bridge server and runs in the `rlang-conformance` job of
`.github/workflows/tck-tests.yml`. CI runs no linter.

Without R installed, build an image once, with R 4.4.0 and packages from CRAN
as CI installs them (the image's default repository is a dated snapshot):

```sh
docker build -t nams-sdk-r - <<'EOF'
FROM rocker/r-ver:4.4.0
ENV DOWNLOAD_STATIC_LIBV8=1
RUN apt-get update && apt-get install -y --no-install-recommends libcurl4-openssl-dev libssl-dev libsodium-dev libuv1-dev \
    && rm -rf /var/lib/apt/lists/* \
    && install2.r --error --repos https://cloud.r-project.org R6 httr2 jsonlite testthat jsonvalidate V8 webfakes withr
EOF
```

Then run each command in it, from the repository root:

```sh
docker run --rm -v "$PWD":"$PWD" -w "$PWD/sdks/rlang/neo4j.nams" nams-sdk-r <command>
```

## Files

- `R/memory_client.R`: `MemoryClient`, with `short_term`, `long_term`,
  `reasoning`, `query` and `auth`. It uses the REST transport when the
  endpoint has a `/v1` segment.
- `R/rest_routes.R`: the route table, `rest_routes`, keyed by bridge method
  name. `R/transport_rest.R`: `RestTransport`. `R/errors.R`: the error types
  and the retry rule. `R/transport.R`: `BridgeTransport`.
- Namespaces: `R/short_term.R`, `R/long_term.R`, `R/reasoning.R`, `R/query.R`
  and `R/auth.R`. `R/models.R` holds the `parse_…` helpers.
- `NAMESPACE` is kept by hand; roxygen is not run. Export a new public
  function or class there, and give it the `#' @export` tag that the others
  have.
- `../conformance/server.R`: the conformance server (plumber).
- `tests/testthat/test-contract.R`: one case per mapped method;
  `tests/testthat/helper-contract.R` validates against the pinned spec with
  `jsonvalidate` and stubs NAMS with `webfakes`.
- `NEWS.md`: the changelog, under the development version.

## Errors

Every REST failure is a condition of class `nams_error`. A 401 is a
`nams_authentication_error`, and a 403 a `nams_forbidden_error`, which is also
a `nams_authentication_error`; both carry `status` and `body`. Any other
status is a `nams_transport_error`, with `status`, `body`, `code`,
`retry_after` (seconds) and, for `invalid_limit`, `max`. A 400, 409, 422,
424, 429 or 503 has a more specific class first: `nams_bad_request_error`
(and `nams_invalid_limit_error`), `nams_conflict_error`,
`nams_unprocessable_entity_error`, `nams_external_database_error`,
`nams_rate_limit_error` or `nams_service_unavailable_error`. A route of kind
`unsupported` stops with a plain error, which has no class of its own. The
client options are `max_retries` and `max_retry_wait` (seconds); an interrupt
stops a request and the wait before a retry.
