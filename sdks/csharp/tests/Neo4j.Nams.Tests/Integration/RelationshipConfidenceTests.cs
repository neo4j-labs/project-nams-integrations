using Neo4j.Nams.Errors;
using Xunit;

namespace Neo4j.Nams.Tests.Integration;

/// <summary>
/// NAMS answers 400 to a relationship confidence above 1, and stores 1 for one
/// of 0 or below; JSON has no NaN or infinity.
/// </summary>
[Trait("Category", "Integration")]
public class RelationshipConfidenceTests
{
    private const string Relationship = """{"id":"r1","sourceId":"e1","targetId":"e2","relationshipType":"KNOWS"}""";

    public static TheoryData<double> Refused => new() { 1.5, double.NaN, double.PositiveInfinity, double.NegativeInfinity };

    [Theory]
    [MemberData(nameof(Refused))]
    public async Task AddRelationshipAsync_RefusesAConfidenceAbove1OrNotFinite_BeforeAnyRequest(double confidence)
    {
        using var server = new OneReplyServer(201, Relationship);
        using var client = server.Client();

        var error = await Assert.ThrowsAsync<ValidationException>(() =>
            client.LongTerm.AddRelationshipAsync("e1", "e2", "KNOWS", confidence: confidence));

        Assert.Equal("AddRelationshipAsync: confidence must be a finite number of at most 1", error.Message);
        Assert.Null(server.Sent);
    }

    [Theory]
    [InlineData(1.0)]
    [InlineData(0.0)]
    [InlineData(-0.5)]
    public async Task AddRelationshipAsync_Sends1And0OrBelow_WhichNamsStoresAs1(double confidence)
    {
        using var server = new OneReplyServer(201, Relationship);
        using var client = server.Client();

        await client.LongTerm.AddRelationshipAsync("e1", "e2", "KNOWS", confidence: confidence);

        Assert.Equal(confidence, server.Sent!.Value.GetProperty("confidence").GetDouble());
    }
}
