# TypeScript SDK

npm `@neo4j-labs/nams`, an ES module: `import { MemoryClient } from
"@neo4j-labs/nams"`, with the subpaths in `package.json` `exports`. The Vercel
AI SDK provider, npm `@neo4j-labs/nams-ai-provider`, is its own package in
`packages/vercel-ai-provider`. Paths below are from `sdks/typescript`. The
rules for every SDK are in the root [`AGENTS.md`](../../AGENTS.md).

- **Add or change a REST method:** read [Adding a method](ADDING_A_METHOD.md):
  the route table and the steps, with an example.

## Commands

From `sdks/typescript`, after `npm ci`:

| Check | Command |
|---|---|
| Lint (type-checks `src` and the tests) | `npm run lint` |
| Unit, integration and contract tests | `npm run test:unit`, `npm run test:integration`, `npm run test:contract` |
| Build (fails when `src/version.ts` and `package.json` differ) | `npm run build`, then `npm pack --dry-run` |
| E2E | `npx vitest run test/e2e` |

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

- `src/client.ts`: `MemoryClient`. It uses the REST transport when the
  endpoint has a `/v1` segment.
- `src/transport/rest-routes.ts`: the route table, `ROUTES`, keyed by bridge
  method name. `src/transport/rest.ts`: the REST transport, its errors and
  retry. `src/transport/bridge.ts`: the bridge transport, exported only from
  the `./testing` subpath.
- Namespaces: `index.ts` in `src/short-term`, `src/long-term`, `src/reasoning`,
  `src/query`, `src/auth` and `src/ontology`. Public types are in
  `src/types.ts`, and `src/index.ts` exports them.
- `src/errors.ts`: the error types.
- `conformance/server.ts`: the conformance server.
- `test/contract/contract.test.ts`: one case per mapped method;
  `test/contract/harness.ts` validates against the pinned spec.
- Changelogs: `CHANGELOG.md`, and `packages/vercel-ai-provider/CHANGELOG.md`
  when the provider changes, each under `[Unreleased]`.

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
- `engines.node` in `package.json` and in the examples is the published
  minimum: do not raise it to match the Node version that CI runs.
- The examples keep the lockfile policy in `examples/README.md`.
- `npm run docs:api` builds the TypeDoc site, which
  `.github/workflows/ts-typedoc.yml` publishes on a push to `main`.
