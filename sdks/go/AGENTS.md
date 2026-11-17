# Go SDK

Module `github.com/neo4j-labs/project-nams-integrations/sdks/go`, package
`nams`: `import "github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"`,
then `nams.New(opts...)`. A release is the tag `sdks/go/vX.Y.Z`; the module has
no version file. The `go` line of `go.mod` is the Go version that CI uses:
keep new code and dependencies within it. Paths below are from `sdks/go`. The
rules for every SDK are in the root [`AGENTS.md`](../../AGENTS.md).

- **Add or change a REST method:** read [Adding a method](ADDING_A_METHOD.md):
  the route table and the steps, with an example.

## Commands

From `sdks/go`:

| Check | Command |
|---|---|
| Lint | `go vet ./...` and `gofmt -l .` (lists nothing) |
| Unit, integration and contract tests | `go test -count=1 ./nams/` |
| Contract tests only | `go test -count=1 -run Contract ./nams/` |
| E2E | `go test -count=1 -tags=e2e -v -run TestE2E ./nams/` |

## Files

- `nams/client.go`: `Client`, with `ShortTerm`, `LongTerm`, `Reasoning`,
  `Query` and `Auth`; `nams/options.go`: the `With…` options. It uses the REST
  transport when the endpoint has a `/v1` segment.
- `nams/rest_routes.go`: the route table, `restRoutes`, keyed by bridge method
  name. `nams/transport_rest.go`: the REST transport, its errors and retry.
  `nams/transport_bridge.go`: the bridge transport.
- Namespaces: `nams/shortterm.go`, `nams/longterm.go`, `nams/reasoning.go`,
  `nams/query.go`, `nams/auth.go`. Result types, with the json tags that a
  route's result fills, are in `nams/types.go`.
- `nams/errors.go`: the error types.
- `conformance/main.go`: the conformance server.
- `nams/contract_test.go`: one case per mapped method;
  `nams/contract_harness_test.go` validates against the pinned spec with
  `kin-openapi`, which only tests import.
- `CHANGELOG.md`: the changelog, under `[Unreleased]`.

## Errors

A REST failure is a `*TransportError` (`StatusCode`, `Code`, `RetryAfter`,
`Body`, and `Max` for `invalid_limit`) or, for 401 and 403, an
`*AuthenticationError` (`StatusCode`, `Body`); match them with `errors.As`.
Match a status with `errors.Is`: `ErrBadRequest` (400), `ErrInvalidLimit` (400
`invalid_limit`, also `ErrBadRequest`), `ErrForbidden` (403), `ErrConflict`
(409), `ErrUnprocessableEntity` (422), `ErrExternalDatabase` (424),
`ErrRateLimited` (429) and `ErrServiceUnavailable` (503). Any other status,
404 included, matches no kind. `*ConnectionError` and `*NotSupportedError`
complete the set. The client options are `WithMaxRetries` and
`WithMaxRetryWait`; cancelling the context stops a request and the wait before
a retry.
