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
is missing; no suite falls back to production. In CI they come from the
`MEMORY_ENDPOINT` repository variable and the `MEMORY_API_KEY` secret, a
workspace key for the dev workspace `sdk-e2e`. Runs queue, because they share
that workspace. Each run's user IDs start with `e2e-<run id>-`, and the last
job deletes only that run's data.
