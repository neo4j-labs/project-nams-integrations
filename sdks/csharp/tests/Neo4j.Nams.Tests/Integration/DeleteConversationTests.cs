using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Integration;

[Trait("Category", "Integration")]
public class DeleteConversationTests
{
    [Fact]
    public async Task RestDelete_PurgesNothingUnlessAsked()
    {
        using var server = new OneReplyServer(200, """{"status":"deleted"}""");
        using var client = server.Client();

        var result = await client.ShortTerm.DeleteConversationAsync("c1");

        Assert.Null(result.Purged);
        Assert.Equal("", server.SentQuery);
    }

    [Fact]
    public async Task BridgeDelete_SendsTheConversationIdAlone()
    {
        using var server = new OneReplyServer(204, "");
        using var client = server.Client("");

        var result = await client.ShortTerm.DeleteConversationAsync("c1");

        Assert.Null(result.Purged);
        Assert.Equal("""{"conversation_id":"c1"}""", server.Sent?.GetRawText());
    }

    // Nothing listens on the endpoint, so a request would fail with a ConnectionException instead.
    [Fact]
    public async Task BridgeDelete_RefusesAPurge_BeforeAnyRequest()
    {
        using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = "http://127.0.0.1:9",
            Transport = TransportMode.Bridge,
        });

        await Assert.ThrowsAsync<NotSupportedException>(
            () => client.ShortTerm.DeleteConversationAsync("c1", ConversationPurge.Extracted));
    }
}
