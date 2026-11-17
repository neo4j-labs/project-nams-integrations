# TypeScript SDK

npm `@neo4j-labs/nams`, an ES module: `import { MemoryClient } from
"@neo4j-labs/nams"`, with the subpaths in `package.json` `exports`. The Vercel
AI SDK provider, npm `@neo4j-labs/nams-ai-provider`, is its own package in
`packages/vercel-ai-provider`. Paths below are from `sdks/typescript`; paths
that start with `.github/` or `contract/` are from the repository root. The
rules for every SDK are in the root [`AGENTS.md`](../../AGENTS.md).

## Commands

From `sdks/typescript`, after `npm ci`:

| Check | Command |
|---|---|
| Lint (type-checks `src` and the tests) | `npm run lint` |
| Unit, integration and contract tests | `npm run test:unit`, `npm run test:integration`, `npm run test:contract` |
| Build (fails when `src/version.ts` and `package.json` differ) | `npm run build`, then `npm pack --dry-run` |
| E2E (skips without `MEMORY_ENDPOINT` and `MEMORY_API_KEY`) | `npx vitest run test/e2e` |

The provider, from `packages/vercel-ai-provider`, after `npm run build` in
`sdks/typescript` (its dev dependency on `@neo4j-labs/nams` is `file:../..`):
`npm ci`, `npm run typecheck`, `npm test`, `npm run build` and
`npm run test:e2e`.

An example, from `examples/<name>`, after `npm run build` in `sdks/typescript`,
and in the provider when the example's `package.json` links it: `npm ci`,
`npx tsc --noEmit`, `npm test --if-present` and `npm run build --if-present`.
The `type-check-examples` job of `.github/workflows/ci-typescript.yml` does
this for every example, so a change to the SDK's API that breaks an example
fails the PR.

## Files

- `src/client.ts`: `MemoryClient`. It uses REST when the endpoint has a `/v1`
  segment.
- `src/transport/rest-routes.ts`: the route table, `ROUTES`, keyed by bridge
  method name. `src/transport/rest.ts`: the REST transport, its errors and
  retry. `src/transport/bridge.ts`: the bridge transport, exported only from
  the `./testing` subpath.
- Namespaces: `index.ts` in `src/short-term`, `src/long-term`, `src/reasoning`,
  `src/query`, `src/auth` and `src/ontology` (TypeScript only). Public types
  are in `src/types.ts`, and `src/index.ts` exports them.
- `src/errors.ts`: the error types.
- `conformance/server.ts`: the TCK conformance server. Run it as the
  `typescript-conformance` job of `.github/workflows/tck-tests.yml` does.
- `test/contract/contract.test.ts`: one case per mapped method;
  `test/contract/harness.ts` validates against the pinned spec.

## Routes

A `ROUTES` entry is `"noop"` (sends nothing), `"unsupported"` (the REST
transport throws `NotSupportedError`), or a `RestRoute`: `method`, `path` below
`/v1` with the spec's placeholders, and `pathParams`, `query`, `body` and
`result`. A `FieldMap` is `{ sdkName: "namsName" }`, with the NAMS name as the
spec spells it. `[namsName, map]` maps a nested object, or each object of a
list, and `listOf(key, map)` reads the list of an envelope. A route that
reshapes uses a function: `get_conversation` reverses the page. `pageLimit`
clamps `limit`, and `paginate` follows `next_cursor`. The ontology routes send
the body that `src/ontology/index.ts` builds (`prebuiltBody`).

## Adding a method

1. Add its case to `cases` in `test/contract/contract.test.ts`, keyed as
   `contract/coverage.json` names it (`shortTerm.createConversation`): `call`,
   `maps`, and `sent` for a body that carries user data.
2. Add the `ROUTES` entry.
3. Add the namespace method: `this.transport.request<Wire…>("<bridge_method>",
   params)`, then convert the wire value into the public type. Export new
   types from `src/index.ts`.
4. Bridge: `src/transport/bridge.ts` posts every method to the bridge server.
   A REST-only method fails there with `NotSupportedError` before any request;
   the first PR that maps one adds that check to `request`.
5. Add an entry to `CHANGELOG.md` under `[Unreleased]`, and to
   `packages/vercel-ai-provider/CHANGELOG.md` when the provider changes.

## Errors

`MemoryError` is the base. A REST failure throws `BadRequestError` (400),
`InvalidLimitError` (400 `invalid_limit`, with `max`), `AuthenticationError`
(401), `ForbiddenError` (403, an `AuthenticationError`), `ConflictError` (409),
`UnprocessableEntityError` (422), `ExternalDatabaseError` (424),
`RateLimitError` (429) or `ServiceUnavailableError` (503). Any other status,
404 included, throws `TransportError`, the base of the 400, 409, 422, 424, 429
and 503 types, with `statusCode`, `responseBody`, `code` and `retryAfter`. A
request timeout rejects with the `DOMException` `TimeoutError` once its
retries are used.
`ConnectionError`, `ValidationError` (the SDK's own check, before a request)
and `NotSupportedError` complete the set. The client options are `maxRetries`,
`maxRetryWait` (seconds) and `signal`.

## Also

- The provider's peer range on `@neo4j-labs/nams` is `~X.Y.0`, and
  `.github/scripts/release-version.js set` writes it. A change to an SDK API
  that the provider uses changes the provider in the same PR.
- The examples keep the lockfile policy in `examples/README.md`.
- `npm run docs:api` builds the TypeDoc site, which
  `.github/workflows/ts-typedoc.yml` publishes on a push to `main`.
