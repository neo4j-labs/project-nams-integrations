# C# SDK

NuGet `Neo4j.Nams`, namespace `Neo4j.Nams` (`using Neo4j.Nams;`), for .NET 8.
The client is `MemoryClient`, configured with `MemoryClientOptions`. Paths
below are from `sdks/csharp`. The rules for every SDK are in the root
[`AGENTS.md`](../../AGENTS.md).

- **Add or change a REST method:** read [Adding a method](ADDING_A_METHOD.md):
  the route table and the steps, with an example.

## Commands

From the repository root:

| Check | Command |
|---|---|
| Build | `dotnet build sdks/csharp/Neo4j.Nams.sln` |
| Unit, integration and contract tests | `dotnet test sdks/csharp/tests/Neo4j.Nams.Tests/ --filter "Category!=E2E"` |
| Contract tests only | `dotnet test sdks/csharp/tests/Neo4j.Nams.Tests/ --filter Category=Contract` |
| E2E | `dotnet test sdks/csharp/tests/Neo4j.Nams.Tests/ --filter Category=E2E` |

Without .NET installed, run each command in the SDK image:

```sh
docker run --rm -v "$PWD":"$PWD" -w "$PWD" mcr.microsoft.com/dotnet/sdk:8.0 <command>
```

CI runs no linter.

## Files

- `src/Neo4j.Nams/MemoryClient.cs`: `MemoryClient`, with `ShortTerm`,
  `LongTerm`, `Reasoning`, `Query` and `Auth`. It uses the REST transport when
  the endpoint has a `/v1` segment. `src/Neo4j.Nams/Models/Options.cs`:
  `MemoryClientOptions`.
- `src/Neo4j.Nams/Transport/RestRoutes.cs`: the route table,
  `RestRoutes.Routes`, keyed by bridge method name.
  `src/Neo4j.Nams/Transport/RestTransport.cs`: the REST transport, its errors
  and retry. `src/Neo4j.Nams/Transport/BridgeTransport.cs`: the bridge
  transport.
- Namespaces: `src/Neo4j.Nams/ShortTerm/ShortTermMemory.cs`,
  `LongTerm/LongTermMemory.cs`, `Reasoning/ReasoningMemory.cs`,
  `Query/QueryConsole.cs` and `Auth/AuthClient.cs`. Models, with the JSON names
  that a route's result fills, are in `src/Neo4j.Nams/Models/`.
- `src/Neo4j.Nams/Errors/MemoryException.cs`: the error types.
- `src/Neo4j.Nams/Integrations/SemanticKernel/`: the Semantic Kernel memory
  connector.
- `conformance/Neo4j.Nams.Conformance/Program.cs`: the conformance server.
- `tests/Neo4j.Nams.Tests/Contract/ContractTests.cs`: one case per mapped
  method; `tests/Neo4j.Nams.Tests/Contract/Harness.cs` validates against the
  pinned spec with `NSwag.Core`. A test class has `[Trait("Category", …)]`:
  `Unit`, `Integration`, `Contract` or `E2E`.
- `CHANGELOG.md`: the changelog, under `[Unreleased]`.

## Errors

`MemoryException` is the base. A REST failure throws `BadRequestException`
(400), `InvalidLimitException` (400 `invalid_limit`, with `Max`),
`AuthenticationException` (401, with `StatusCode` and `ResponseBody`),
`ForbiddenException` (403, an `AuthenticationException`), `NotFoundException`
(404), `ConflictException` (409), `UnprocessableEntityException` (422),
`ExternalDatabaseException` (424), `RateLimitException` (429) or
`ServiceUnavailableException` (503). Any other status throws
`TransportException`, the base of the 400, 409, 422, 424, 429 and 503 types,
with `StatusCode`, `ResponseBody`, `Code` and `RetryAfter`.
`ConnectionException` and `ValidationException` complete the set; an
unsupported method throws the BCL `System.NotSupportedException`. The client
options are `MaxRetries` and `MaxRetryWait`; cancelling the call's
`CancellationToken` stops a request and the wait before a retry.
