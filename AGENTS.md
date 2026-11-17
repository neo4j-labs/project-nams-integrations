# AGENTS.md - project-nams-integrations

Instructions for AI agents when working in this repository. A template or an
SDK with constraints of its own keeps them in its `AGENTS.md`; read it before
you change that template or SDK.

## Public repository

- **Nothing here links to or names the private NAMS repository**: none of its
  documents, file paths, function names, issues or pull requests, in files,
  commit messages or PR descriptions. This repository is meant to be public and
  that one never will be. Name a NAMS release, a setting, an operation or a
  behaviour instead. The one exception is the record of the NAMS commit and PR
  that the pinned spec came from: `contract/nams-source.json`, and the sync
  scripts and bot PR that write it.
- **No internal hostname**, such as the host of the NAMS dev environment. CI
  reads the dev endpoint from the `MEMORY_ENDPOINT` repository variable.

## Source Comments

- Skip obvious comments. Write one only where the WHY is non-obvious: a hidden constraint, a subtle invariant, a workaround for a specific bug. Never restate what well-named code already says.
- Never narrate the current task, incident or fix. Why a change was made belongs in the commit message or the PR, not in the file.
- No future work in a comment: no "a later refactor could ...", no TODO for something nobody has committed to.
- No editorialising a decision you just made ("this exposure is accepted"). State the constraint, not the deliberation.

## Terraform templates

- **Every directory under `terraform/` is a root module for one cloud**, and
  `.github/workflows/terraform.yml` runs `fmt`, `validate`, `tflint` and
  `terraform test` on each. A new directory is picked up without a workflow
  change.
- **The templates follow NAMS, not the other way round.** A setting that a
  self-hosted NAMS deployment requires must be written by every template here,
  or a deployment does not start. A NAMS release that adds one needs a change
  to each template, which then names that release as its minimum.
- **The templates read the same variables where the concept is the same**
  (`name_prefix`, `deployment_size`, `secret_version`, `image_repository`,
  `image_version`, `allowed_database_cidrs`, `oidc_*`).
- **Generated keys and supplied passwords never reach the state.** Generated
  keys are ephemeral values written as write-only secret versions, supplied
  passwords are ephemeral variables, and `for_each` runs over secret names,
  never values. The credential encryption key is written once: a new value
  makes every stored workspace-database password unreadable.

## SDKs

The six SDKs are in `sdks/`. Each has a REST transport for NAMS and a bridge
transport for the TCK. The terms are in [`CONTEXT.md`](CONTEXT.md) and the sync
design in [ADR-0001](docs/adr/0001-sync-the-sdks-with-nams-through-a-pinned-spec.md).

- **Read the SDK's `AGENTS.md` before you change that SDK:**
  [TypeScript](sdks/typescript/AGENTS.md), [Python](sdks/python/AGENTS.md),
  [Go](sdks/go/AGENTS.md), [C#](sdks/csharp/AGENTS.md),
  [R](sdks/rlang/AGENTS.md), [Java](sdks/java/AGENTS.md).
- **A PR that changes a rule in this file or in an SDK's `AGENTS.md` updates
  that file.**
- The density of the `AGENTS.md` files is not a model for source comments.

### Contract

- **`contract/nams-openapi.json` is the pinned spec** (OpenAPI 3.0.x). Do not
  edit it or `contract/nams-source.json` by hand. The bot PR of the NAMS sync
  job updates both with `.github/scripts/sync-spec.js`, which pins the spec
  with `.github/scripts/pin-spec.js` (the production host in place of the host
  that generated it), adds each new operation to the coverage manifest as
  `pending`, and removes each removed operation that no SDK maps.
- **`contract/coverage.json` is the coverage manifest**: one entry per
  operation, keyed `METHOD /path` as the spec writes the path. An entry is
  `{"excluded": "<reason>"}`, or has one value per language (`typescript`,
  `python`, `go`, `csharp`, `r`, `java`): `"pending"`, or the method that sends
  the operation, as a caller writes it (`shortTerm.listConversations`,
  `short_term.list_conversations`, `ShortTerm.ListConversations`,
  `ShortTerm.ListConversationsAsync`, `short_term$list_conversations`,
  `shortTerm().listConversations`). A PR that changes what an SDK sends updates
  it.
- **`node .github/scripts/check-coverage.js`**, which the Contract workflow runs
  on every PR, fails when the manifest and the pinned spec disagree, when an
  `excluded` entry has no reason, or when the file is not in canonical form
  (operations sorted, languages in the order above, two-space indent, final
  newline). `pending` does not fail it; it lists the pending operations.
- **`contract/fixtures/`** holds one success response per operation that any
  SDK maps, named `<method>-<path>.json`
  (`post-v1-conversations-id-messages.json`) and shared by the six SDKs.
  `node --test 'contract/*.test.js'` checks each against the spec.

### Six SDKs, one PR

- **One PR changes all six SDKs for one chunk of work**, with one commit per
  SDK.
- **A REST-only operation fails with the SDK's `NotSupported` error on the
  bridge transport, before any request.** An operation is REST-only when the
  TCK bridge protocol (`tck/bridge/protocol.md` in `neo4j-labs/agent-memory-tck`
  at `.github/tck-ref`) has no bridge method for it. Java does this with
  `BridgeCalls.notSupported`, for `deleteUserMemory`. The bridge transports of
  the other five send every method; the first PR that maps a REST-only
  operation adds the check to the bridge transport that the SDK's `AGENTS.md`
  names. Methods mapped before this rule, such as the API-key methods, still
  go to the bridge.

### TDD

- **Red first.** For a change on the wire, the first failing test is a
  contract test against the pinned spec: the method's case in the SDK's
  contract test, with the operation's fixture. Watch it fail, then change the
  code. If you have written implementation before a failing test exists, stop
  and start again from a test.
- **Each SDK has one contract test per method that `coverage.json` maps for
  its language**, and a test that fails when the two differ.
- **An expected failure names its plan item** (`it.fails`, `xfail(strict=True)`,
  `expectGap`, `Gap.Expect`, `expect_gap`, `Gap.expect`). A marked test that
  passes fails the build, so the PR that fixes the gap removes the marker.

### REST mapping

- **Each REST route maps its fields explicitly**: path, query, body and result,
  each NAMS field named as the pinned spec spells it. NAMS mixes camelCase and
  snake_case (`next_cursor`, `refresh_token`), and no SDK converts case on the
  REST path. A result reads only the fields that the spec declares.
- **User data passes unchanged** in both directions: `metadata`, `properties`,
  Cypher `params`, `rows` and `stats`, and tool-call `arguments`, `result`,
  `input` and `output`. A route copies these values and never maps the keys
  inside them.

### Errors and retry

- **A REST failure has the SDK's type for its status:** 400, 400
  `invalid_limit` (with the service's `max`), 401, 403 (a subtype of the 401
  type), 409, 422, 424, 429 and 503. Other statuses keep the type that the
  SDK's `AGENTS.md` lists. Each carries the status and the body. The SDK's
  base REST error type, and each type under it, also carries the NAMS code
  (the body's `code`, else its `error`) and the retry delay (`Retry-After` in
  seconds; an HTTP date counts as absent). A new error type goes into all six
  SDKs.
- **The message reads `<method> failed: HTTP <status>: <code>: <text>`**,
  leaving out the code and text when the body has neither. `connect()` and the
  bridge transport keep their own messages.
- **The REST transport retries at most `maxRetries` times** (default 2; 0 turns
  it off; Python and R spell it `max_retries` and `max_retry_wait`):
  - a refusal that carries `Retry-After`, for any method: 409 `database_busy`,
    429 `rate_limited`, 503 `writes_paused` or `user_partition_not_ready`. It
    waits the `Retry-After` delay; a delay above `maxRetryWait` (default 120
    seconds) fails the call at once. The code and the header are checked
    together;
  - an unknown outcome (a timeout or a lost connection) on GET, PUT or DELETE
    only, after 0.5 seconds and then 1 second. A POST is never sent again
    after one;
  - nothing else: no 5xx, no 429 with another code, no refusal without
    `Retry-After`.

  Cancelling a call stops the wait and any further attempt. The bridge
  transport never retries.

### Conformance and e2e

- **Conformance:** `.github/workflows/tck-tests.yml` runs the TCK Bronze suite
  against each SDK's conformance server, with the TCK at the commit in
  `.github/tck-ref`. The TCK Pin workflow moves the pin in a PR. To run it
  locally, follow the SDK's `<language>-conformance` job. Do not change the
  TCK repository.
- **E2E:** `.github/workflows/e2e.yml` runs each SDK's e2e suite against the
  NAMS dev environment: on a PR that changes the SDK or `contract/`, on a push
  to `main` and each night. The suites read `MEMORY_ENDPOINT` and
  `MEMORY_API_KEY`, skip when either is missing, and never fall back to
  production.
- **Each e2e test job has its own workspace**, `sdk-e2e-<job>`, and a workspace
  key that the `mint` job creates for the run and the `revoke` job revokes. A
  test job never holds the admin key: only `mint` and `revoke` get
  `MEMORY_ADMIN_API_KEY`, and they run only the checkout and
  `.github/scripts/e2e-workspace.js`. Wire a new test job as
  `.github/scripts/e2e-workspace.test.js` checks.

### Versions, changelogs, Node

- **The six SDKs have one version.** A feature PR does not change it. A
  version PR sets it with `node .github/scripts/release-version.js set X.Y.Z`
  before the `vX.Y.Z` tag. `.github/workflows/release.yml` checks it, then
  publishes all six. It stops while `coverage.json` maps an operation that
  production does not serve yet.
- **Changelogs:** `sdks/typescript/CHANGELOG.md`,
  `sdks/typescript/packages/vercel-ai-provider/CHANGELOG.md`,
  `sdks/go/CHANGELOG.md`, `sdks/csharp/CHANGELOG.md` and
  `sdks/rlang/neo4j.nams/NEWS.md`, under the unreleased heading. Python and
  Java keep none: Python records a behaviour change in `sdks/python/README.md`,
  Java in `sdks/java/README.md` and, for a design decision, in an ADR in
  `sdks/java/docs/adr/`.
- **CI runs Node 24.** `engines.node` in the TypeScript packages and examples
  is the published minimum; do not raise it to match CI.

### Mapping a `pending` operation

`check-coverage.js` lists the pending operations, and a bot PR's description
lists the ones it added. Map each in all six SDKs, in one PR:

1. **Read the operation** in `contract/nams-openapi.json`: parameters, request
   body, success response and security. Use one namespace and method name in
   every SDK, each in its own casing. When an SDK maps the operation already,
   use its names.
2. **Contract test and fixture (red).** Add
   `contract/fixtures/<method>-<path>.json` unless it exists, set the
   language's entry in `coverage.json` to the method name, and add the
   method's case to the SDK's contract test. Run it and watch it fail.
3. **Route entry.** Add the route to the SDK's route table (Java: its `Rest*`
   class), with each field named as the spec spells it.
4. **Namespace method.** Add the method, its types and its exports. In
   TypeScript, Python, Go, C# and R it calls the transport with a snake_case
   method name, which keys the route table: the TCK protocol's name when the
   protocol has one.
5. **Bridge behaviour.** When the TCK protocol has a bridge method for the
   operation, the bridge transport sends it. When it has none, the method
   fails with `NotSupported` on the bridge, before any request.
6. **Green.** Run the SDK's unit and contract tests and its build, then
   `node .github/scripts/check-coverage.js` and
   `node --test 'contract/*.test.js'`.
7. **Changelog.** Add an entry to the SDK's changelog, or to its README for
   Python and Java, and add the method to the README where it lists methods.
