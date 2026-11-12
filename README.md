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
