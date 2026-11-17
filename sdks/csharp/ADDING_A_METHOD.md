# Adding a method to the C# SDK

How a C# method reaches its REST operation through the route table, and the
steps to add one, with an example: read it before you add or change a method
that the REST transport sends.

Paths are from `sdks/csharp`.

## Routes

A route in `RestRoutes.Routes` (`src/Neo4j.Nams/Transport/RestRoutes.cs`) is
`Noop` (sends nothing), `Unsupported` (the REST transport throws
`NotSupportedException`), or a `Route(HttpMethod, Path, PathParams:, Query:,
Body:, Result:)`, with `Path` below `/v1` and the pinned spec's placeholders.
A `FieldMap` is `new() { ["sdk_name"] = "namsName" }`, with the NAMS name as
the pinned spec spells it. `new Nest(name, fields)` maps a nested object, or
each object of a list; `ReadObject(map)` reads an object and `ListOf(key, map)`
the list of an envelope. A route that reshapes uses a function:
`get_conversation` reverses the page (`ConversationMessages`).

## Steps

1. Add the method's case to `Cases` in
   `tests/Neo4j.Nams.Tests/Contract/ContractTests.cs`, keyed as the coverage
   manifest names it.
2. Add its route to `RestRoutes.Routes`.
3. Add the namespace method, named `…Async` with a `CancellationToken ct =
   default` last: `await _transport.RequestAsync<T>("<bridge_method>", new() {
   … }, ct)`. Add new models to `src/Neo4j.Nams/Models/`.
4. Bridge transport: a REST-only method throws `NotSupportedException` in
   `BridgeTransport.RequestAsync`, before any request.
5. Add a changelog entry.

## Example: `ShortTerm.CreateConversationAsync`

The contract test case:

```csharp
["ShortTerm.CreateConversationAsync"] = new(
    async c => await c.ShortTerm.CreateConversationAsync("alice", SentMetadata()),
    r =>
    {
        var conv = (Conversation)r!;
        Assert.Equal((Conv, "alice", Ws), (conv.Id, conv.UserId, conv.WorkspaceId));
        Assert.Equal(ReturnedMetadata, Strings(conv.Metadata));
    },
    body => Assert.Equal(SentStrings, Strings(body!["metadata"]))),
```

The route:

```csharp
["create_conversation"] = new("POST", "/conversations",
    Body: new() { ["user_id"] = "userId", ["metadata"] = "metadata" },
    Result: ReadObject(Conversation)),
```

The namespace method in `src/Neo4j.Nams/ShortTerm/ShortTermMemory.cs`:

```csharp
var result = await _transport.RequestAsync<Conversation>("create_conversation", new()
{
    ["user_id"] = userId,
    ["metadata"] = metadata,
}, ct);
return result!;
```
