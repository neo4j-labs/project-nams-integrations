using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

/// <summary>
/// The TCK bridge protocol has no cursor, offset, entity type filter, graph
/// limit or related-entities limit for these methods: the bridge refuses each
/// before any request rather than drop it.
/// </summary>
[Trait("Category", "Unit")]
public class BridgeOptionsTests
{
    // Nothing listens on the endpoint, so a request would fail with a ConnectionException instead.
    private static MemoryClient BridgeClient() => new(new MemoryClientOptions
    {
        Endpoint = "http://127.0.0.1:9",
        Transport = TransportMode.Bridge,
    });

    public static TheoryData<string, string, string> RestOnlyOptions => new()
    {
        { "ListConversationsAsync from a cursor", "list_conversations", "cursor" },
        { "SearchEntitiesAsync of one type", "search_entities", "type" },
        { "GetEntityByNameAsync of one type", "get_entity_by_name", "type" },
        { "GetEntityGraphAsync with a limit", "get_entity_graph", "limit" },
        { "GetRelatedEntitiesAsync with a limit", "get_related_entities", "limit" },
        { "ListTracesAsync from an offset", "list_traces", "offset" },
        { "CypherAsync from an offset", "cypher_query", "offset" },
    };

    private static Task CallWithRestOnlyOption(MemoryClient client, string call) => call switch
    {
        "ListConversationsAsync from a cursor" => client.ShortTerm.ListConversationsAsync(cursor: "cur-1"),
        "SearchEntitiesAsync of one type" => client.LongTerm.SearchEntitiesAsync("Alice", type: "PERSON"),
        "GetEntityByNameAsync of one type" => client.LongTerm.GetEntityByNameAsync("Alice", type: "PERSON"),
        "GetEntityGraphAsync with a limit" => client.LongTerm.GetEntityGraphAsync(limit: 10),
        "GetRelatedEntitiesAsync with a limit" => client.LongTerm.GetRelatedEntitiesAsync("e1", limit: 10),
        "ListTracesAsync from an offset" => client.Reasoning.ListTracesAsync(offset: 0),
        "CypherAsync from an offset" => client.Query.CypherAsync("RETURN 1", offset: 1000),
        _ => throw new ArgumentOutOfRangeException(nameof(call)),
    };

    [Theory]
    [MemberData(nameof(RestOnlyOptions))]
    public async Task OptionTheBridgeProtocolLacks_IsNotSupportedOnTheBridge_BeforeAnyRequest(string call, string bridgeMethod, string param)
    {
        using var client = BridgeClient();

        var error = await Assert.ThrowsAsync<NotSupportedException>(() => CallWithRestOnlyOption(client, call));
        Assert.Equal($"Method '{bridgeMethod}' takes no '{param}' on BridgeTransport: it is REST-only.", error.Message);
    }
}
