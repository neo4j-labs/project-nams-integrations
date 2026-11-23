using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class OntologyPendingTypeTests
{
    // Nothing listens on the endpoint, so a request would fail with a ConnectionException instead.
    private static MemoryClient Client(TransportMode transport) => new(new MemoryClientOptions
    {
        Endpoint = transport == TransportMode.Rest ? "http://127.0.0.1:9/v1" : "http://127.0.0.1:9",
        ApiKey = "nams_test",
        Transport = transport,
        MaxRetries = 0,
    });

    [Theory]
    [InlineData(TransportMode.Rest, "")]
    [InlineData(TransportMode.Rest, " \t")]
    [InlineData(TransportMode.Bridge, "")]
    [InlineData(TransportMode.Bridge, " \t")]
    public async Task ABlankOntologyId_IsRefused_BeforeAnyRequest(TransportMode transport, string ontologyId)
    {
        using var client = Client(transport);

        var error = await Assert.ThrowsAsync<ValidationException>(() => client.Ontology.ListPendingTypesAsync(ontologyId));

        Assert.Equal("ListPendingTypesAsync: ontologyId must not be blank", error.Message);
    }
}
