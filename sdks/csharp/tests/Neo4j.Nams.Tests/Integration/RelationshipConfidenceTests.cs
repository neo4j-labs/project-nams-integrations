using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Integration;

/// <summary>
/// JSON has no NaN or infinity. The range that NAMS takes is checked against
/// the pinned spec in the contract tests.
/// </summary>
[Trait("Category", "Integration")]
public class RelationshipConfidenceTests
{
    public static TheoryData<double> NotFinite => new() { double.NaN, double.PositiveInfinity, double.NegativeInfinity };

    [Theory]
    [MemberData(nameof(NotFinite))]
    public async Task AddRelationshipAsync_RefusesAConfidenceThatIsNotFinite_BeforeAnyRequest(double confidence)
    {
        using var server = new OneReplyServer(201, "{}");
        using var client = server.Client();

        var error = await Assert.ThrowsAsync<ValidationException>(() =>
            client.LongTerm.AddRelationshipAsync("e1", "e2", "KNOWS", confidence: confidence));

        Assert.Equal("AddRelationshipAsync: confidence must be above 0 and at most 1", error.Message);
        Assert.Null(server.Sent);
    }

    [Theory]
    [MemberData(nameof(NotFinite))]
    public async Task BulkAddRelationshipsAsync_RefusesAnItemWhoseConfidenceIsNotFinite_BeforeAnyRequest(double confidence)
    {
        using var server = new OneReplyServer(200, "{}");
        using var client = server.Client();

        var error = await Assert.ThrowsAsync<ValidationException>(() => client.LongTerm.BulkAddRelationshipsAsync(new[]
        {
            new NewRelationship { SourceId = "e1", TargetId = "e2", RelationshipType = "KNOWS", Confidence = confidence },
        }));

        Assert.Equal("BulkAddRelationshipsAsync: confidence must be above 0 and at most 1", error.Message);
        Assert.Null(server.Sent);
    }
}
