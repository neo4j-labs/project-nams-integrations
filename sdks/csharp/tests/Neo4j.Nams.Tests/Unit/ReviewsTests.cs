using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class ReviewsTests
{
    public static TheoryData<string> Methods => new() { "ListAsync", "GetStatsAsync", "DecideAsync", "ReopenAsync" };

    private static Task Call(MemoryClient client, string method) => method switch
    {
        "ListAsync" => client.Reviews.ListAsync(),
        "GetStatsAsync" => client.Reviews.GetStatsAsync(),
        "DecideAsync" => client.Reviews.DecideAsync("e-2", "e-1", ReviewAction.Reject),
        "ReopenAsync" => client.Reviews.ReopenAsync("e-2", "e-1"),
        _ => throw new ArgumentOutOfRangeException(nameof(method)),
    };

    // Nothing listens on the endpoint, so a request would fail with a ConnectionException instead.
    [Theory]
    [MemberData(nameof(Methods))]
    public async Task Method_IsNotSupportedOnTheBridge_BeforeAnyRequest(string method)
    {
        using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = "http://127.0.0.1:9",
            Transport = TransportMode.Bridge,
        });

        await Assert.ThrowsAsync<NotSupportedException>(() => Call(client, method));
    }
}
