using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

/// <summary>
/// The TCK bridge protocol has no cursor, offset, entity type filter, entity
/// properties, entity sort or order, creation-time bounds, graph limit,
/// related-entities limit or relationship confidence for these methods: the bridge refuses each before any request rather than
/// drop it.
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
        { "AddEntityAsync with properties", "add_entity", "properties" },
        { "SearchEntitiesAsync of one type", "search_entities", "type" },
        { "GetEntityByNameAsync of one type", "get_entity_by_name", "type" },
        { "GetEntityGraphAsync with a limit", "get_entity_graph", "limit" },
        { "GetEntityGraphAsync of one type", "get_entity_graph", "type" },
        { "GetEntityGraphAsync from a time", "get_entity_graph", "from" },
        { "GetEntityGraphAsync to a time", "get_entity_graph", "to" },
        { "ListEntitiesAsync sorted", "list_entities", "sort" },
        { "ListEntitiesAsync in an order", "list_entities", "order" },
        { "ListEntitiesAsync from a cursor", "list_entities", "cursor" },
        { "ListEntitiesAsync from a time", "list_entities", "from" },
        { "ListEntitiesAsync to a time", "list_entities", "to" },
        { "AddRelationshipAsync with a confidence", "add_relationship", "confidence" },
        { "GetRelatedEntitiesAsync with a limit", "get_related_entities", "limit" },
        { "ListTracesAsync from an offset", "list_traces", "offset" },
        { "CypherAsync from an offset", "cypher_query", "offset" },
    };

    private static Task CallWithRestOnlyOption(MemoryClient client, string call) => call switch
    {
        "ListConversationsAsync from a cursor" => client.ShortTerm.ListConversationsAsync(cursor: "cur-1"),
        "AddEntityAsync with properties" => client.LongTerm.AddEntityAsync("Alice", "PERSON",
            properties: new Dictionary<string, string> { ["home_town"] = "Bern" }),
        "SearchEntitiesAsync of one type" => client.LongTerm.SearchEntitiesAsync("Alice", type: "PERSON"),
        "GetEntityByNameAsync of one type" => client.LongTerm.GetEntityByNameAsync("Alice", type: "PERSON"),
        "GetEntityGraphAsync with a limit" => client.LongTerm.GetEntityGraphAsync(limit: 10),
        "GetEntityGraphAsync of one type" => client.LongTerm.GetEntityGraphAsync(type: "PERSON"),
        "GetEntityGraphAsync from a time" => client.LongTerm.GetEntityGraphAsync(from: DateTimeOffset.UnixEpoch),
        "GetEntityGraphAsync to a time" => client.LongTerm.GetEntityGraphAsync(to: DateTimeOffset.UnixEpoch),
        "ListEntitiesAsync sorted" => client.LongTerm.ListEntitiesAsync(sort: EntitySort.Name),
        "ListEntitiesAsync in an order" => client.LongTerm.ListEntitiesAsync(order: SortOrder.Asc),
        "ListEntitiesAsync from a cursor" => client.LongTerm.ListEntitiesAsync(cursor: "cur-1"),
        "ListEntitiesAsync from a time" => client.LongTerm.ListEntitiesAsync(from: DateTimeOffset.UnixEpoch),
        "ListEntitiesAsync to a time" => client.LongTerm.ListEntitiesAsync(to: DateTimeOffset.UnixEpoch),
        "AddRelationshipAsync with a confidence" => client.LongTerm.AddRelationshipAsync("e1", "e2", "KNOWS", confidence: 0.8),
        "GetRelatedEntitiesAsync with a limit" => client.LongTerm.GetRelatedEntitiesAsync("e1", limit: 10),
        "ListTracesAsync from an offset" => client.Reasoning.ListTracesAsync(offset: 0),
        "CypherAsync from an offset" => client.Query.CypherAsync("RETURN 1", offset: 1000),
        _ => throw new ArgumentOutOfRangeException(nameof(call)),
    };

    public static TheoryData<string> RestOnlyMethods => new() { "expand_graph", "bulk_add_entities", "bulk_add_relationships", "count_entities" };

    private static Task CallRestOnly(MemoryClient client, string method) => method switch
    {
        "expand_graph" => client.LongTerm.ExpandGraphAsync("n1"),
        "count_entities" => client.LongTerm.CountEntitiesAsync(),
        "bulk_add_entities" => client.LongTerm.BulkAddEntitiesAsync([new NewEntity { Name = "Alice", Type = "PERSON" }]),
        "bulk_add_relationships" => client.LongTerm.BulkAddRelationshipsAsync(
            [new NewRelationship { SourceId = "e1", TargetId = "e2", RelationshipType = "KNOWS" }]),
        _ => throw new ArgumentOutOfRangeException(nameof(method)),
    };

    [Theory]
    [MemberData(nameof(RestOnlyMethods))]
    public async Task MethodTheBridgeProtocolLacks_IsNotSupportedOnTheBridge_BeforeAnyRequest(string method)
    {
        using var client = BridgeClient();

        var error = await Assert.ThrowsAsync<NotSupportedException>(() => CallRestOnly(client, method));
        Assert.Equal($"Method '{method}' is not supported by BridgeTransport: it is REST-only.", error.Message);
    }

    [Theory]
    [MemberData(nameof(RestOnlyOptions))]
    public async Task OptionTheBridgeProtocolLacks_IsNotSupportedOnTheBridge_BeforeAnyRequest(string call, string bridgeMethod, string param)
    {
        using var client = BridgeClient();

        var error = await Assert.ThrowsAsync<NotSupportedException>(() => CallWithRestOnlyOption(client, call));
        Assert.Equal($"Method '{bridgeMethod}' takes no '{param}' on BridgeTransport: it is REST-only.", error.Message);
    }
}
