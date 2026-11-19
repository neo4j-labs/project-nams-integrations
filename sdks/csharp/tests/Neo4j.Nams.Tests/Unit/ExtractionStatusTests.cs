using System.Text.Json;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class ExtractionStatusTests
{
    // Nothing listens on the endpoint, so a request would fail with a ConnectionException instead.
    [Fact]
    public async Task GetExtractionStatus_IsNotSupportedOnTheBridge_BeforeAnyRequest()
    {
        using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = "http://127.0.0.1:9",
            Transport = TransportMode.Bridge,
        });

        await Assert.ThrowsAsync<NotSupportedException>(() => client.ShortTerm.GetExtractionStatusAsync("c1"));
    }

    [Fact]
    public void AStateThisSdkDoesNotKnow_ReadsAsUnknown()
    {
        var message = JsonSerializer.Deserialize<MessageExtractionStatus>("""{"status":"queued"}""")!;

        Assert.Equal(ExtractionState.Unknown, message.Status);
    }
}
