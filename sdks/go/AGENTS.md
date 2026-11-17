# Go SDK

Module `github.com/neo4j-labs/project-nams-integrations/sdks/go`, package
`nams`: `import "github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"`,
then `nams.New(opts...)`. A release is the tag `sdks/go/vX.Y.Z`; the module has
no version file. `go.mod` says `go 1.22`, which CI uses: keep new code and
dependencies within it. Paths below are from `sdks/go`; paths that start with
`.github/` or `contract/` are from the repository root. The rules for every
SDK are in the root [`AGENTS.md`](../../AGENTS.md).

## Commands

From `sdks/go`:

| Check | Command |
|---|---|
| Lint | `go vet ./...` and `gofmt -l .` (lists nothing) |
| Unit, integration and contract tests | `go test -count=1 ./nams/` |
| Contract tests only | `go test -count=1 -run Contract ./nams/` |
| E2E (skips without `MEMORY_ENDPOINT` and `MEMORY_API_KEY`) | `go test -count=1 -tags=e2e -v -run TestE2E ./nams/` |

## Files

- `nams/client.go`: `Client`, with `ShortTerm`, `LongTerm`, `Reasoning`,
  `Query` and `Auth`; `nams/options.go`: the `With…` options. It uses REST
  when the endpoint has a `/v1` segment.
- `nams/rest_routes.go`: the route table, `restRoutes`, keyed by bridge method
  name. `nams/transport_rest.go`: the REST transport, its errors and retry.
  `nams/transport_bridge.go`: the bridge transport.
- Namespaces: `nams/shortterm.go`, `nams/longterm.go`, `nams/reasoning.go`,
  `nams/query.go`, `nams/auth.go`. Result types, with the json tags that a
  route's result fills, are in `nams/types.go`.
- `nams/errors.go`: the error types.
- `conformance/main.go`: the TCK conformance server. Run it as the
  `go-conformance` job of `.github/workflows/tck-tests.yml` does.
- `nams/contract_test.go`: one case per mapped method;
  `nams/contract_harness_test.go` validates against the pinned spec with
  `kin-openapi`, which only tests import.

## Routes

A `restRoutes` value is `noopRoute` (sends nothing), `unsupportedRoute` (the
REST transport returns `*NotSupportedError`), or a `&restRoute{}`: `method`,
`path` below `/v1` with the spec's placeholders, `pathParams`, `query`, `body`
and `result`. A `fieldMap` is `fieldMap{"sdk_name": "namsName"}`, with the
NAMS name as the spec spells it. `nest{name, fields}` maps a nested object, or
each object of a list; `object(map)` reads an object and `listOf(key, map)` the
list of an envelope. A route that reshapes uses a function:
`get_conversation` reverses the page (`conversationMessages`).

## Adding a method

1. Add its case to `contractCases` in `nams/contract_test.go`, keyed as
   `contract/coverage.json` names it (`ShortTerm.CreateConversation`): `call`,
   `maps`, and `sent` for a body that carries user data.
2. Add the `restRoutes` entry.
3. Add the namespace method: `s.transport.Call(ctx, "<bridge_method>", params,
   &result)`, with a params struct for optional arguments and a result type in
   `types.go` whose json tags match the route's result.
4. Bridge: `bridgeTransport.Call` in `nams/transport_bridge.go` posts every
   method to the bridge server. A REST-only method returns
   `*NotSupportedError` there before any request; the first PR that maps one
   adds that check.
5. Add an entry to `CHANGELOG.md` under `[Unreleased]`, and the method to the
   API Reference in `README.md`.

## Errors

A REST failure is a `*TransportError` (`StatusCode`, `Code`, `RetryAfter`,
`Body`, and `Max` for `invalid_limit`) or, for 401 and 403, an
`*AuthenticationError` (`StatusCode`, `Body`); match them with `errors.As`.
Match a status with `errors.Is`: `ErrBadRequest` (400), `ErrInvalidLimit` (400
`invalid_limit`, also `ErrBadRequest`), `ErrForbidden` (403), `ErrConflict`
(409), `ErrUnprocessableEntity` (422), `ErrExternalDatabase` (424),
`ErrRateLimited` (429) and `ErrServiceUnavailable` (503). Any other status,
404 included, matches no kind. `*ConnectionError` and `*NotSupportedError`
complete the set. The options are `WithMaxRetries` and `WithMaxRetryWait`;
cancelling the context stops a request and the wait before a retry.
