# project-nams-integrations

Templates and integrations that run alongside NAMS, the Neo4j Agent Memory
Service.

## SDKs

Client SDKs for the NAMS REST API. Each SDK also has a bridge transport, which
the [agent-memory-tck](https://github.com/neo4j-labs/agent-memory-tck)
conformance suite uses.

| SDK | Package | Path | Moved from |
|---|---|---|---|
| TypeScript, with the Vercel AI SDK provider in `packages/vercel-ai-provider` | npm `@neo4j-labs/nams`, `@neo4j-labs/nams-ai-provider` | [`sdks/typescript`](sdks/typescript) | `neo4j-labs/agent-memory`: `typescript/` |
| Python | PyPI `neo4j-nams` | [`sdks/python`](sdks/python) | `neo4j-labs/agent-memory-tck`: `clients/python/` |
| Go | Go module `github.com/neo4j-labs/project-nams-integrations/sdks/go` | [`sdks/go`](sdks/go) | `neo4j-labs/agent-memory-tck`: `clients/go/` |
| C# | NuGet `Neo4j.Nams` | [`sdks/csharp`](sdks/csharp) | `neo4j-labs/agent-memory-tck`: `clients/csharp/` |
| R | CRAN `neo4j.nams` | [`sdks/rlang`](sdks/rlang) | `neo4j-labs/agent-memory-tck`: `clients/rlang/` |
| Java | Maven `com.neo4jlabs:neo4j-nams` | [`sdks/java`](sdks/java) | `neo4j-labs/agent-memory-tck`: `clients/java/` |

Each SDK kept its git history. The tags `typescript-v0.6.0`,
`nams-ai-provider-v0.4.0` and `java-v0.1.1` are the last releases made from
the old repositories.

The six SDKs are released together, at one version. No package has been
published from this repository yet. Install an SDK with:

- TypeScript: `npm install @neo4j-labs/nams`
- The Vercel AI SDK provider: `npm install @neo4j-labs/nams-ai-provider @neo4j-labs/nams ai@^7 zod@^4`
- Python: `pip install neo4j-nams`
- Go: `go get github.com/neo4j-labs/project-nams-integrations/sdks/go/nams`
- C#: `dotnet add package Neo4j.Nams`
- R: `install.packages("neo4j.nams")`
- Java: `<dependency><groupId>com.neo4jlabs</groupId><artifactId>neo4j-nams</artifactId><version>${nams-version}</version></dependency>`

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

How the repository is maintained, from the pinned spec to releases, is in
[`docs/maintaining.md`](docs/maintaining.md).
