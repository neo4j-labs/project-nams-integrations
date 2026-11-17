using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class AuthTests
{
    public static TheoryData<string> KeyMethods => new()
    {
        "ListApiKeysAsync", "CreateApiKeyAsync", "RevokeApiKeyAsync", "RotateApiKeyAsync", "RevealApiKeyAsync",
    };

    private static Task Call(MemoryClient client, string method) => method switch
    {
        "ListApiKeysAsync" => client.Auth.ListApiKeysAsync(),
        "CreateApiKeyAsync" => client.Auth.CreateApiKeyAsync("ci", ApiKeyCategory.Admin),
        "RevokeApiKeyAsync" => client.Auth.RevokeApiKeyAsync("k1"),
        "RotateApiKeyAsync" => client.Auth.RotateApiKeyAsync("k1"),
        "RevealApiKeyAsync" => client.Auth.RevealApiKeyAsync("k1"),
        _ => throw new ArgumentOutOfRangeException(nameof(method)),
    };

    // Nothing listens on the endpoint, so a request would fail with a ConnectionException instead.
    [Theory]
    [MemberData(nameof(KeyMethods))]
    public async Task KeyMethod_IsNotSupportedOnTheBridge_BeforeAnyRequest(string method)
    {
        using var client = new MemoryClient(new MemoryClientOptions
        {
            Endpoint = "http://127.0.0.1:9",
            Transport = TransportMode.Bridge,
        });

        await Assert.ThrowsAsync<NotSupportedException>(() => Call(client, method));
    }
}
