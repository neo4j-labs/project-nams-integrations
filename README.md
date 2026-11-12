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

## TCK version

Conformance CI runs the TCK at the commit in [`.github/tck-ref`](.github/tck-ref).
The [TCK Pin](.github/workflows/tck-pin.yml) workflow checks TCK `main` each
day. When `main` has new commits, it opens a PR that moves the pin, or updates
its open PR.

## E2E tests

The [E2E](.github/workflows/e2e.yml) workflow runs the e2e suite of every SDK
against the NAMS dev environment, which the NAMS `development` branch deploys
to. It runs on PRs and pushes to `main`, and each night on `main`, so a NAMS
change that breaks an SDK shows up without an SDK PR. On a PR, only the suites
of the SDKs that the PR changes run. Each job logs the NAMS version and commit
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

## Terraform templates

Each directory under `terraform/` is a root module that deploys NAMS in
self-hosted mode (`NAMS_DEPLOYMENT=self-hosted`) in the operator's own cloud
account. The templates need NAMS 2.2.0 or later. Each template's README and
`docs/infrastructure.md` describe what it deploys.

| Template | Runs NAMS on |
|---|---|
| [`terraform/aws`](terraform/aws) | ECS Fargate, ElastiCache for Valkey, Cognito or your OIDC provider, Bedrock |
| [`terraform/gcp`](terraform/gcp) | Cloud Run, Memorystore for Valkey, your OIDC provider (Google accounts included), Vertex AI or OpenAI |

No template deploys Neo4j: the ops database and the workspace databases are the
operator's.
