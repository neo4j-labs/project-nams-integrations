# C# SDK

The rules for every SDK are in [`sdks/AGENTS.md`](../AGENTS.md).

NuGet `Neo4j.Nams`, namespace `Neo4j.Nams`, for .NET 8. The client is
`MemoryClient`, configured with `MemoryClientOptions`.

CI: `csharp-tests` in Client Tests, `csharp-conformance` in TCK Tests, and
`csharp` and `csharp-ontology` in E2E.

## Public API

- **`MemoryClient` holds the namespaces** (`ShortTerm`, `LongTerm`,
  `Reasoning`, `Query`, `Auth`, `Ontology`). Methods are PascalCase, end in `Async`, and
  return a `Task`.
- **Optional arguments are parameters with defaults**, and a
  `CancellationToken ct = default` comes last. Cancelling it stops a request
  and the wait before a retry.
- **An absent value is `null`**, in a nullable type.
- **Errors are exceptions under `MemoryException`.** The 400, 409, 422, 424,
  429 and 503 kinds derive from `TransportException` (`StatusCode`, `ResponseBody`, `Code`,
  `RetryAfter`); `ForbiddenException` derives from `AuthenticationException`
  (`StatusCode`, `ResponseBody`). A 404 throws `NotFoundException`; any other
  status a plain `TransportException`. `ValidationException` is the SDK's own
  check, before any request. An unsupported method throws the BCL
  `System.NotSupportedException`.
- **The client options are `MaxRetries` and `MaxRetryWait`.** The workspace option is
  `WorkspaceId`.

## Tests

- **Each test class has a `Category` trait**: `Unit`, `Integration`,
  `Contract` or `E2E`. `csharp-tests` runs every category but `E2E`, and the
  E2E job only `E2E`, so an e2e test without its trait runs in the wrong job.
- **The ontology pending-type e2e test runs only in `csharp-ontology`**,
  which resets the workspace's ontology; the other e2e jobs skip it.

The changelog is the SDK's, under `[Unreleased]`.
