# C# SDK

NuGet `Neo4j.Nams`, namespace `Neo4j.Nams` (`using Neo4j.Nams;`), for .NET 8.
The client is `MemoryClient`, configured with `MemoryClientOptions`. Paths
below are from `sdks/csharp`; paths that start with `.github/` or `contract/`
are from the repository root. The rules for every SDK are in the root
[`AGENTS.md`](../../AGENTS.md).

## Commands

From the repository root:

| Check | Command |
|---|---|
| Build | `dotnet build sdks/csharp/Neo4j.Nams.sln` |
| Unit, integration and contract tests | `dotnet test sdks/csharp/tests/Neo4j.Nams.Tests/ --filter "Category!=E2E"` |
| Contract tests only | `dotnet test sdks/csharp/tests/Neo4j.Nams.Tests/ --filter Category=Contract` |
| E2E (skips without `MEMORY_ENDPOINT` and `MEMORY_API_KEY`) | `dotnet test sdks/csharp/tests/Neo4j.Nams.Tests/ --filter Category=E2E` |

Without .NET installed, run each command in the SDK image:

```sh
docker run --rm -v "$PWD":"$PWD" -w "$PWD" mcr.microsoft.com/dotnet/sdk:8.0 <command>
```

CI runs no linter.

## Files

- `src/Neo4j.Nams/MemoryClient.cs`: `MemoryClient`, with `ShortTerm`,
  `LongTerm`, `Reasoning`, `Query` and `Auth`. It uses REST when the endpoint
  has a `/v1` segment. `src/Neo4j.Nams/Models/Options.cs`:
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
- `src/Neo4j.Nams/Errors/MemoryException.cs`: the exception types.
- `src/Neo4j.Nams/Integrations/SemanticKernel/`: the Semantic Kernel memory
  connector.
- `conformance/Neo4j.Nams.Conformance/Program.cs`: the TCK conformance server.
  Run it as the `csharp-conformance` job of `.github/workflows/tck-tests.yml`
  does.
- `tests/Neo4j.Nams.Tests/Contract/ContractTests.cs`: one case per mapped
  method; `tests/Neo4j.Nams.Tests/Contract/Harness.cs` validates against the
  pinned spec with `NSwag.Core`. A test class has `[Trait("Category", …)]`:
  `Unit`, `Integration`, `Contract` or `E2E`.

## Routes

A `Routes` value is `Noop` (sends nothing), `Unsupported` (the REST transport
throws `NotSupportedException`), or a `Route(HttpMethod, Path, PathParams:,
Query:, Body:, Result:)`, with `Path` below `/v1` and the spec's placeholders.
A `FieldMap` is `new() { ["sdk_name"] = "namsName" }`, with the NAMS name as
the spec spells it. `new Nest(name, fields)` maps a nested object, or each
object of a list; `ReadObject(map)` reads an object and `ListOf(key, map)` the
list of an envelope. A route that reshapes uses a function:
`get_conversation` reverses the page (`ConversationMessages`).

## Adding a method

1. Add its case to `Cases` in
   `tests/Neo4j.Nams.Tests/Contract/ContractTests.cs`, keyed as
   `contract/coverage.json` names it (`ShortTerm.CreateConversationAsync`).
2. Add the `Routes` entry.
3. Add the namespace method, named `…Async` with a `CancellationToken ct =
   default` last: `await _transport.RequestAsync<T>("<bridge_method>", new() {
   … }, ct)`. Add new models to `Models/`.
4. Bridge: `BridgeTransport` posts every method to the bridge server. A
   REST-only method throws `NotSupportedException` there before any request;
   the first PR that maps one adds that check.
5. Add an entry to `CHANGELOG.md` under `[Unreleased]`.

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
unsupported method throws the BCL `System.NotSupportedException`. The options
are `MaxRetries` and `MaxRetryWait`; cancelling the call's `CancellationToken`
stops a request and the wait before a retry.
