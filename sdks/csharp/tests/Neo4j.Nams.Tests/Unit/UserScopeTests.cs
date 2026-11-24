using System.Text.Json;
using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class UserScopeTests
{
    private const string Entity = "3f2b8c1e-5d4a-4e7b-9c6f-000000000011";

    public static TheoryData<string> ScopedMethods => new()
    {
        "ShortTerm.ListConversationsAsync", "ShortTerm.SearchMessagesAsync", "LongTerm.AddEntityAsync",
        "LongTerm.SearchEntitiesAsync", "LongTerm.ListEntitiesAsync", "LongTerm.GetEntityAsync",
        "LongTerm.GetEntityHistoryAsync", "LongTerm.GetEntityGraphAsync", "LongTerm.GetEntityByNameAsync",
        "LongTerm.GetRelatedEntitiesAsync", "LongTerm.AddRelationshipAsync", "Reasoning.GetSimilarTracesAsync", "Reasoning.ListTracesAsync",
        "Reasoning.SearchStepsAsync", "DeleteUserMemoryAsync", "LongTerm.BulkAddEntitiesAsync", "LongTerm.BulkAddRelationshipsAsync",
        "LongTerm.ExpandGraphAsync", "LongTerm.CountEntitiesAsync",
    };

    private static Task Call(MemoryClient c, string method, string userId) => method switch
    {
        "ShortTerm.ListConversationsAsync" => c.ShortTerm.ListConversationsAsync(userId: userId),
        "ShortTerm.SearchMessagesAsync" => c.ShortTerm.SearchMessagesAsync("hotels", userId: userId),
        "LongTerm.AddEntityAsync" => c.LongTerm.AddEntityAsync("Alice", "PERSON", userId: userId),
        "LongTerm.SearchEntitiesAsync" => c.LongTerm.SearchEntitiesAsync("Alice", userId: userId),
        "LongTerm.ListEntitiesAsync" => c.LongTerm.ListEntitiesAsync(userId: userId),
        "LongTerm.GetEntityAsync" => c.LongTerm.GetEntityAsync(Entity, userId: userId),
        "LongTerm.GetEntityHistoryAsync" => c.LongTerm.GetEntityHistoryAsync(Entity, userId: userId),
        "LongTerm.GetEntityGraphAsync" => c.LongTerm.GetEntityGraphAsync(userId: userId),
        "LongTerm.GetEntityByNameAsync" => c.LongTerm.GetEntityByNameAsync("Alice", userId: userId),
        "LongTerm.GetRelatedEntitiesAsync" => c.LongTerm.GetRelatedEntitiesAsync(Entity, userId: userId),
        "LongTerm.AddRelationshipAsync" => c.LongTerm.AddRelationshipAsync(Entity, Entity, "KNOWS", userId: userId),
        "Reasoning.GetSimilarTracesAsync" => c.Reasoning.GetSimilarTracesAsync("Find a hotel", userId: userId),
        "Reasoning.ListTracesAsync" => c.Reasoning.ListTracesAsync(userId: userId),
        "Reasoning.SearchStepsAsync" => c.Reasoning.SearchStepsAsync("hotels", userId: userId),
        "DeleteUserMemoryAsync" => c.DeleteUserMemoryAsync(userId),
        "LongTerm.BulkAddEntitiesAsync" => c.LongTerm.BulkAddEntitiesAsync([new NewEntity { Name = "Alice", Type = "PERSON", UserId = userId }]),
        "LongTerm.BulkAddRelationshipsAsync" => c.LongTerm.BulkAddRelationshipsAsync(
            [new NewRelationship { SourceId = Entity, TargetId = Entity, RelationshipType = "KNOWS", UserId = userId }]),
        "LongTerm.ExpandGraphAsync" => c.LongTerm.ExpandGraphAsync(Entity, userId: userId),
        "LongTerm.CountEntitiesAsync" => c.LongTerm.CountEntitiesAsync(userId: userId),
        _ => throw new ArgumentOutOfRangeException(nameof(method)),
    };

    // Nothing listens on the endpoint, so a request would fail with a ConnectionException instead.
    private static MemoryClient Client(TransportMode transport) => new(new MemoryClientOptions
    {
        Endpoint = transport == TransportMode.Rest ? "http://127.0.0.1:9/v1" : "http://127.0.0.1:9",
        ApiKey = "nams_test",
        Transport = transport,
        MaxRetries = 0,
    });

    [Theory]
    [MemberData(nameof(ScopedMethods))]
    public async Task AUserOnTheBridgeIsNotSupported_BeforeAnyRequest(string method)
    {
        using var client = Client(TransportMode.Bridge);

        await Assert.ThrowsAsync<NotSupportedException>(() => Call(client, method, "alice"));
    }

    [Theory]
    [InlineData("\"alice\"", "alice")]
    [InlineData("\"\"", null)]
    [InlineData("null", null)]
    public void AnEntityWithAnEmptyUser_IsShared(string userId, string? expected)
    {
        var entity = JsonSerializer.Deserialize<Entity>($$"""{"id":"e1","name":"Alice","type":"PERSON","user_id":{{userId}}}""");

        Assert.Equal(expected, entity!.UserId);
    }

    [Theory]
    [MemberData(nameof(ScopedMethods))]
    public async Task ABlankUserIsRefused_BeforeAnyRequest_OnBothTransports(string method)
    {
        foreach (var transport in new[] { TransportMode.Rest, TransportMode.Bridge })
        {
            foreach (var blank in new[] { "", " \t" })
            {
                using var client = Client(transport);

                await Assert.ThrowsAsync<ValidationException>(() => Call(client, method, blank));
            }
        }
    }
}
