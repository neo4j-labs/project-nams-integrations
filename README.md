# project-nams-integrations

Templates and integrations that run alongside NAMS, the Neo4j Agent Memory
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

## Terraform templates

Each directory under `terraform/` is a root module that deploys NAMS in
self-hosted mode (`NAMS_DEPLOYMENT=self-hosted`) in the operator's own cloud
account. The templates need NAMS 2.2.0 or later. Each template's README and
`docs/infrastructure.md` describe what it deploys.

| Template | Runs NAMS on |
|---|---|
| [`terraform/aws`](terraform/aws) | ECS Fargate, ElastiCache for Valkey, Cognito or your OIDC provider, Bedrock |

No template deploys Neo4j: the ops database and the workspace databases are the
operator's.
