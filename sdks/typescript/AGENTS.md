# TypeScript SDK

The rules for every SDK are in [`sdks/AGENTS.md`](../AGENTS.md).

npm `@neo4j-labs/nams`, an ES module with subpath exports. The Vercel AI SDK
provider is its own package, `@neo4j-labs/nams-ai-provider`.

CI: `lint-test`, `type-check-examples`, `vercel-ai-provider` and
`eve-memory-eval` in TypeScript CI, `typescript-conformance` in TCK Tests, and
`typescript`, `vercel-ai-provider` and `typescript-ontology` in E2E.

## Public API

- **`MemoryClient` holds the namespaces** (`shortTerm`, `longTerm`,
  `reasoning`, `query`, `auth`, `ontology`). Methods are camelCase and return a
  `Promise`.
- **Optional arguments go in a trailing options object**, typed per method;
  follow the nearest existing method.
- **An absent value is an optional property**, left `undefined`, not `null`.
- **Errors are classes under `MemoryError`**, matched with `instanceof`. The
  400, 409, 422, 424, 429 and 503 kinds extend `TransportError` (`statusCode`,
  `responseBody`, `code`, `retryAfter`); `ForbiddenError` extends
  `AuthenticationError`. Any other status, 404 included, is a plain
  `TransportError`, not `NotFoundError`. A request timeout rejects
  with the `DOMException` `TimeoutError` once its retries are used.
  `ValidationError` is the SDK's own check, before any request.
- **The client options are `maxRetries`, `maxRetryWait` (seconds) and
  `signal`.** Aborting the `AbortSignal` stops a request and the wait before a
  retry. The workspace option is `workspaceId`.
- **The endpoint is the `endpoint` option, else `MEMORY_ENDPOINT`, else the
  hosted service.** A blank variable counts as not set; an empty option never
  falls back. The provider leaves this to the client.
- **The bridge transport is exported only from the testing subpath.**

## Tests

- **`lint-test` runs only the unit, integration and contract test folders.** A
  test anywhere else does not run there, but `npm run lint` type-checks it.
- **The ontology e2e test runs only in `typescript-ontology`**, which resets
  the workspace's ontology; the other e2e jobs skip it.
- **A test that builds a client without an endpoint clears or stubs
  `MEMORY_ENDPOINT`**, so that it does not depend on the machine's environment.

## Provider and examples

- **The provider accepts the SDK's minor version only (`~X.Y.0`)**, which the
  release version script writes. A change to an SDK API that the provider uses
  changes the provider in the same PR.
- **A change to the public API updates the examples that use it.**
  `type-check-examples` type-checks, tests and builds each example against the
  SDK.
- **A page of `docs/modules/typescript` that shows an example program shows it
  as it is**: the four tutorials, the four provider modes, and the functions in
  the Next.js guide. The examples' tests compare them, so a PR changes both.
- **A person's PR that changes the public API updates the pages that show it**,
  `reference/api.adoc` among them. Claude's commits cannot change `docs/`.
- **`engines.node` is the published range**, the same in the SDK, the provider
  and the examples, but for the 22.x part in the two eve apps, as eve needs
  Node.js 24. It leaves out the releases of a line before its security fix: do
  not raise it to match the Node version that CI runs, and keep that version
  inside it. The READMEs and the docs site's `node-versions` attribute state it.
- **The examples keep the lockfile policy in their README.**
- **The public API's doc comments are published as the TypeDoc site.**
- **The changelog is the SDK's, under `[Unreleased]`**, and the provider's
  when the provider changes.
