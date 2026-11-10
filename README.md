# project-nams-integrations

Templates and integrations that run alongside
[NAMS](https://github.com/neo4j-labs/project-nams), the Neo4j Agent Memory
Service.

## SDKs

Client SDKs for the NAMS REST API. TypeScript, Python, Go, C# and R also have
a bridge transport, which the
[agent-memory-tck](https://github.com/neo4j-labs/agent-memory-tck) conformance
suite uses.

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
change that breaks an SDK shows up without an SDK PR. Each job logs the NAMS
version and commit it ran against.

The suites read `MEMORY_ENDPOINT` and `MEMORY_API_KEY`, and skip when either
is missing; no suite falls back to production. In CI, `MEMORY_ENDPOINT` is a
repository variable, and each e2e job gets a dev workspace of its own. Its
first step uses the `MEMORY_ADMIN_API_KEY` secret, an account-wide admin key,
to create and provision `sdk-e2e-<run id>-<run attempt>-<job>` and a
workspace key for it, which the tests get as `MEMORY_API_KEY`. Its last step
revokes the key and deletes the workspace, also when the job fails. Without
the secret, every e2e job skips.

The [E2E Sweep](.github/workflows/e2e-sweep.yml) workflow deletes the
workspaces and keys that a lost runner left behind. It runs each day and
before the nightly e2e run. It removes only what has a CI name and is older
than any e2e job can run, because the account also owns workspaces that are
not from CI. Run it by hand with `dry-run` to see what it would remove.
