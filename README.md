# project-nams-integrations

Templates and integrations that run alongside NAMS, the Neo4j Agent Memory
Service.

## SDKs

Client SDKs for the NAMS REST API. Each SDK also has a bridge transport, which
the [agent-memory-tck](https://github.com/neo4j-labs/agent-memory-tck)
conformance suite uses.

| SDK | Path | Moved from |
|---|---|---|
| TypeScript, with the Vercel AI SDK provider in `packages/vercel-ai-provider` | [`sdks/typescript`](sdks/typescript) | `neo4j-labs/agent-memory`: `typescript/` |
| Python | [`sdks/python`](sdks/python) | `neo4j-labs/agent-memory-tck`: `clients/python/` |
| Go | [`sdks/go`](sdks/go) | `neo4j-labs/agent-memory-tck`: `clients/go/` |
| C# | [`sdks/csharp`](sdks/csharp) | `neo4j-labs/agent-memory-tck`: `clients/csharp/` |
| R | [`sdks/rlang`](sdks/rlang) | `neo4j-labs/agent-memory-tck`: `clients/rlang/` |
| Java | [`sdks/java`](sdks/java) | `neo4j-labs/agent-memory-tck`: `clients/java/` |

Each SDK kept its git history. The tags `typescript-v0.6.0`,
`nams-ai-provider-v0.4.0` and `java-v0.1.1` are the last releases made from
the old repositories.

## Contract

The [`contract/`](contract) directory holds what the SDKs are checked against.
The terms are in [`CONTEXT.md`](CONTEXT.md), and the design is in
[ADR-0001](docs/adr/0001-sync-the-sdks-with-nams-through-a-pinned-spec.md).

| File | What it is |
|---|---|
| `nams-openapi.json` | The pinned spec: the NAMS OpenAPI 3.0.x spec, from `make generate-openapi` in NAMS, with the production host in place of the host that generated it. [`pin-spec.js`](.github/scripts/pin-spec.js) writes it. |
| `nams-source.json` | The NAMS commit and PR that the pinned spec came from, its `info.version`, and its SHA-256. It has no `pullRequest` when the commit is a push to NAMS `development` that no PR made. |
| `coverage.json` | The coverage manifest. For each operation of the pinned spec, keyed `METHOD /path`, either `{"excluded": "<reason>"}`, or the SDK method that sends it in each language (`typescript`, `python`, `go`, `csharp`, `r`, `java`), or `"pending"`. |

A method is named as a caller writes it, from the client: `shortTerm.listConversations`
(TypeScript), `short_term.list_conversations` (Python), `ShortTerm.ListConversations`
(Go), `ShortTerm.ListConversationsAsync` (C#), `short_term$list_conversations` (R)
and `shortTerm().listConversations` (Java).

Every PR that changes what an SDK sends updates `coverage.json`. The
[Contract](.github/workflows/contract.yml) workflow runs
[`check-coverage.js`](.github/scripts/check-coverage.js) on every PR and push to
`main`. It fails when an operation of the pinned spec has no entry, an entry
names an operation that the spec does not have, an entry has a missing or
unknown language, an `excluded` entry has no reason, the spec is not OpenAPI
3.0.x, `nams-source.json` does not match the spec, or `coverage.json` is not
sorted in its canonical form (`JSON.stringify(manifest, null, 2)` with sorted
operations and the languages in the order above). It does not fail on
`pending`: it writes the mapped and pending counts of each language and the
pending operations to the job summary.

The NAMS sync job runs [`sync-spec.js`](.github/scripts/sync-spec.js) at the
root of a checkout of `main`:

```sh
node .github/scripts/sync-spec.js <generated-spec.json> --commit <NAMS sha> [--pr <number>] --body <path>
```

When the generated spec, with the production host, has the SHA-256 in
`nams-source.json`, it changes nothing and writes no `--body`. Otherwise it
pins the spec, adds each new operation to `coverage.json` as `pending`, and
removes each removed operation that no language maps. A removed operation that
a language still maps stays, so the coverage check fails until a person removes
it from the SDKs. It writes the bot PR description to `--body`: the NAMS commit
and PR, and the added, changed and removed operations. An operation has changed
when its parameters, request body, responses or security differ, with every
`$ref` inlined; a change to a description, summary, title or example alone does
not count.

## Contract tests

Each SDK checks its REST transport against the pinned spec with a test-only
OpenAPI validator: vitest with `openapi-backend` (TypeScript), pytest with
`openapi-core` (Python), `kin-openapi` (Go), xUnit with `NSwag.Core` (C#),
testthat with `jsonvalidate` and `webfakes` (R), and JUnit with
`swagger-request-validator` and WireMock (Java). None of them is a dependency
of a published package.

For each method that `coverage.json` maps for its language, the SDK has one
contract test. The test calls the method through the REST transport against a
local stub, which captures the request and replies with the operation's
fixture from [`contract/fixtures/`](contract/fixtures), one file per mapped
operation and shared by the six SDKs. The test then checks that:

- the request is the operation that `coverage.json` names, and matches the
  pinned spec: path, query parameters (an undeclared one fails), the
  `Authorization` header, and the body;
- the fixture matches the spec's schema for its status;
- the SDK maps the fixture into its result.

An object schema that lists properties and sets no `additionalProperties` is
read as closed, because NAMS decodes request bodies strictly. Another test in
each SDK fails when a mapped method has no contract test, so the manifest and
the tests cannot drift. `node --test 'contract/*.test.js'`, which the Contract
workflow runs, checks each fixture against the spec, with no dependencies.

A request or response that does not match the spec today is a known gap that
a later PR fixes. Its test is an expected failure that names the plan item:
`it.fails` in vitest, `xfail(strict=True)` in pytest, and `expectGap`,
`Gap.Expect`, `expect_gap` and `Gap.expect` in Go, C#, R and Java. An expected
failure that passes fails the build, so the PR that fixes the gap removes the
marker.

Every workflow that runs SDK tests also runs when `contract/` changes, so a
bot PR that changes only the pinned spec runs the contract tests of all six
SDKs.

## Releasing

All six SDKs are released together, at one version, from a `vX.Y.Z` tag on
`main`. The first shared version is 0.7.0.

1. Open a PR that sets the version in every package, and merge it:

   ```sh
   node .github/scripts/release-version.js set X.Y.Z
   ```

   It writes `package.json`, `package-lock.json` and `src/version.ts` of the
   TypeScript SDK, `package.json` and `package-lock.json` of the provider,
   with its peer range `~X.Y.0` on `@neo4j-labs/nams`, `pyproject.toml` and
   `__init__.py` of the Python SDK, `Neo4j.Nams.csproj`, the R `DESCRIPTION`
   and the Java `revision`. Go has no version file: its tag is its version.
2. Tag the merged commit on `main` and push the tag:

   ```sh
   git tag -a vX.Y.Z -m "NAMS SDKs X.Y.Z" && git push origin vX.Y.Z
   ```

3. The [Release](.github/workflows/release.yml) workflow checks that the tag
   is on `main` and that every package carries its version
   (`release-version.js check`). It then runs the production gate,
   [`production-gate.js`](.github/scripts/production-gate.js): it reads
   `https://memory.neo4jlabs.com/openapi.json`, Swagger 2.0 or OpenAPI 3, and
   fails, naming each one, when `coverage.json` maps an operation in any
   language that production does not serve. Such an SDK method would fail for
   every user until a NAMS release serves it. Meanwhile it builds every
   package without secrets.
4. Approve the `release` environment. The publish jobs then run together:
   npm (`@neo4j-labs/nams`, then `@neo4j-labs/nams-ai-provider`, with
   provenance), PyPI (`neo4j-nams`), NuGet (`Neo4j.Nams`), Maven Central
   (`com.neo4jlabs:neo4j-nams`, signed by JReleaser), and the Go module tag
   `sdks/go/vX.Y.Z`. npm, PyPI and NuGet use trusted publishing; the
   `NPM_TOKEN` secret is only for the first publish of a name.
5. Approve the `release` environment again for the GitHub Release `vX.Y.Z`.
   It carries the R source package, the Java jars and POM, and `SHA256SUMS`,
   and its notes state the NAMS version that production runs (from
   `/v1/version`) and the NAMS commit of the pinned spec.
6. Submit `neo4j.nams_X.Y.Z.tar.gz` from the GitHub Release to CRAN.

Each publish step skips a version that its registry already has, so a run
that failed part-way is re-run with "Re-run failed jobs".

## TCK version

Conformance CI runs the TCK at the commit in [`.github/tck-ref`](.github/tck-ref).
The [TCK Pin](.github/workflows/tck-pin.yml) workflow checks TCK `main` each
day. When `main` has new commits, it opens a PR that moves the pin, or updates
its open PR.

## E2E tests

The [E2E](.github/workflows/e2e.yml) workflow runs the e2e suite of every SDK
against the NAMS dev environment, which runs the latest unreleased NAMS build.
It runs on PRs and pushes to `main`, and each night on `main`, so a NAMS
change that breaks an SDK shows up without an SDK PR. On a PR, only the suites
of the SDKs that the PR changes run, and all of them when it changes
`contract/`. Each job logs the NAMS version and commit
it ran against.

The suites read `MEMORY_ENDPOINT` and `MEMORY_API_KEY`, and skip when either
is missing; no suite falls back to production. In CI, `MEMORY_ENDPOINT` is a
repository variable, and each e2e job has a fixed dev workspace,
`sdk-e2e-<job>`. The workspaces stay, because NAMS does not let an API key
delete a workspace. A `mint` job uses the `MEMORY_ADMIN_API_KEY` secret, an
account-wide admin key, to ready those workspaces and create a workspace key
for each job of the run. The key reaches its job encrypted with the
`E2E_KEY_PASSPHRASE` secret, and the job gets it as `MEMORY_API_KEY`. Each job
deletes all memory of its workspace before its tests, and runs of the same job
take turns. A `revoke` job revokes the run's keys at the end, also when a job
fails. Without either secret, as on a PR from a fork, every e2e job skips. To
re-run a failed run, re-run all jobs: "Re-run failed jobs" reuses the keys
that `revoke` revoked at the end of the earlier attempt.

The [E2E Sweep](.github/workflows/e2e-sweep.yml) workflow revokes the keys
that a lost runner or a failed `revoke` left behind. It runs each day. It
revokes only keys with a CI label that are older than any e2e job can run and
whose run has completed, because the account also has keys that are not from
CI. Run it by hand with `dry-run` to see what it would revoke.

## Claude

The [Claude](.github/workflows/claude.yml) workflow runs Claude Code on Amazon
Bedrock for the SDK work of a NAMS sync:

- **Chunk PR.** When a bot PR merges into `main`, Claude maps the operations
  that it added as `pending` in all six SDKs, on the branch
  `claude/nams-sync-<bot PR>`. The job checks Claude's commits, pushes the
  branch and opens the chunk PR, which links the bot PR and the NAMS PR.
  To run it again, delete the branch and run the workflow from `main` with
  the bot PR's number (`gh workflow run claude.yml -f bot-pr=<number>`).
- **`@claude` on a PR.** A comment on a PR's conversation that mentions
  `@claude` starts Claude on that PR's branch, and Claude pushes its commits
  to it. It needs write access, and a PR from a branch of this repository
  that is not a bot PR; a review comment does not start it. The `audit` job
  then checks what Claude pushed.

The jobs read the variables `CLAUDE_AWS_ROLE_ARN`, `CLAUDE_AWS_REGION` and
`CLAUDE_MODEL`, an inference profile ID such as
`us.anthropic.claude-sonnet-5-5`, from the `claude` environment, which only
`main` may deploy to. The role may only call Bedrock models, and trusts only
this workflow on `main` in that environment;
its credentials last an hour, so a run that does not finish in 50 minutes
stops. With the `nams-sdk-sync` App (`SDK_SYNC_APP_ID` and
`SDK_SYNC_APP_PRIVATE_KEY`), Claude's pushes start CI; without it, the
workflow token pushes, and CI starts when the PR is closed and reopened.
The rules that Claude follows in these runs are in [`AGENTS.md`](AGENTS.md).

## Terraform templates

Each directory under `terraform/` is a root module that deploys NAMS in
self-hosted mode (`NAMS_DEPLOYMENT=self-hosted`) in the operator's own cloud
account. The templates need NAMS 2.3.0 or later. Each template's README and
`docs/infrastructure.md` describe what it deploys.

| Template | Runs NAMS on |
|---|---|
| [`terraform/aws`](terraform/aws) | ECS Fargate, ElastiCache for Valkey, Cognito or your OIDC provider, Bedrock |
| [`terraform/gcp`](terraform/gcp) | Cloud Run, Memorystore for Valkey, your OIDC provider (Google accounts included), Vertex AI or OpenAI |

No template deploys Neo4j: the ops database and the workspace databases are the
operator's.

## Contributing

The repository's commit hooks run with [pre-commit](https://pre-commit.com).
Install pre-commit, then install the hooks once in each clone:

```sh
pre-commit install
```

The hooks are in [`.pre-commit-config.yaml`](.pre-commit-config.yaml). When a
commit stages a Go file under `sdks/go`, the Go lint hook runs what the
`go-tests` job of [Client Tests](.github/workflows/client-tests.yml) runs
before its tests: gofmt, `go vet ./...` and golangci-lint with
`sdks/go/.golangci.yml`, and reports only what it finds in the staged files
and any compile error. It prints nothing when the code is clean; otherwise it
prints one line per issue, with the fix, and blocks the commit. It needs Go,
Node and golangci-lint at the version that the `go-tests` job pins, and blocks
the commit with the install command when that version is missing.
