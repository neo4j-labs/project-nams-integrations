using System.Text.Json;
using Neo4j.Nams.Transport;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

/// <summary>The bridge protocol answers a list method with the list alone.</summary>
[Trait("Category", "Unit")]
public class BridgeListTests
{
    [Fact]
    public async Task ListConversationsAsyncReadsTheBareList()
    {
        using var client = new MemoryClient(new ReplyTransport(
            """[{"id":"c1","session_id":"c1","messages":[],"created_at":"2026-05-07T00:00:00Z"}]"""));

        var page = await client.ShortTerm.ListConversationsAsync(5);

        Assert.Equal("c1", Assert.Single(page.Conversations).Id);
        Assert.Null(page.NextCursor);
    }

    [Fact]
    public async Task ListEntitiesAsyncReadsTheBareList()
    {
        using var client = new MemoryClient(new ReplyTransport(
            """[{"id":"e1","name":"Alice","type":"PERSON","created_at":"2026-05-07T00:00:00Z"}]"""));

        var page = await client.LongTerm.ListEntitiesAsync(limit: 5);

        Assert.Equal("Alice", Assert.Single(page.Entities).Name);
        Assert.Null(page.NextCursor);
    }

    [Fact]
    public async Task ListTracesAsyncReadsTheBareList()
    {
        using var client = new MemoryClient(new ReplyTransport(
            """[{"id":"t1","session_id":"s1","task":"Find a hotel","steps":[],"started_at":"2026-05-07T00:00:00Z"}]"""));

        var page = await client.Reasoning.ListTracesAsync(limit: 5);

        Assert.Equal("Find a hotel", Assert.Single(page.Traces).Task);
        Assert.Null(page.HasMore);
    }

    [Fact]
    public async Task GetRelatedEntitiesAsyncReadsTheBareList()
    {
        using var client = new MemoryClient(new ReplyTransport(
            """[{"id":"e2","name":"Acme","type":"ORGANIZATION","created_at":"2026-05-07T00:00:00Z"}]"""));

        var related = await client.LongTerm.GetRelatedEntitiesAsync("e1");

        var entity = Assert.Single(related.Entities);
        Assert.Equal(("Acme", (int?)null), (entity.Name, entity.Hops));
        Assert.Null(related.Truncated);
    }

    private sealed class ReplyTransport(string json) : ITransport
    {
        public Task<T?> RequestAsync<T>(string method, Dictionary<string, object?>? parameters = null,
            CancellationToken ct = default) => Task.FromResult(JsonSerializer.Deserialize<T>(json));

        public Task RequestAsync(string method, Dictionary<string, object?>? parameters = null,
            CancellationToken ct = default) => Task.CompletedTask;

        public Task ConnectAsync(CancellationToken ct = default) => Task.CompletedTask;

        public Task CloseAsync(CancellationToken ct = default) => Task.CompletedTask;
    }
}
