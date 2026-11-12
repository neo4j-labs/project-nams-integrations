using Xunit;

namespace Neo4j.Nams.Tests.Contract;

[Trait("Category", "Contract")]
public class HarnessTests
{
    private static readonly Dictionary<string, string> Auth = new() { ["Authorization"] = "Bearer nams_contract-test" };

    [Fact]
    public void AcceptsARequestThatThePinnedSpecDeclares()
    {
        var request = new CapturedRequest("POST", "/v1/conversations/c-1/search", Headers: Auth,
            Body: """{"query":"hotels","limit":5}""");

        Assert.Equal("POST /v1/conversations/{id}/search", PinnedSpec.Instance.OperationOf(request));
        Assert.Equal(new List<string>(), PinnedSpec.Instance.ValidateRequest(request));
    }

    [Theory]
    [InlineData("POST", "/v1/conversations/c-1/search", "", """{"query":"hotels","threshold":0.5}""", true, "threshold")]
    [InlineData("GET", "/v1/conversations/c-1/messages", "limit=many", null, true, "limit")]
    [InlineData("GET", "/v1/auth/api-keys", "workspace_id=w-1", null, true, "workspace_id")]
    [InlineData("GET", "/v1/conversations/c-1/messages", "", null, false, "Authorization")]
    [InlineData("GET", "/v1/nowhere", "", null, true, "no operation of the pinned spec matches")]
    public void RejectsWhatThePinnedSpecDoesNotDeclare(
        string method, string path, string query, string? body, bool authorized, string named)
    {
        var request = new CapturedRequest(method, path,
            Query: CapturedRequest.ParseQuery(query),
            Headers: authorized ? Auth : new Dictionary<string, string>(),
            Body: body);

        Assert.Contains(named, string.Join("\n", PinnedSpec.Instance.ValidateRequest(request)));
    }

    [Fact]
    public void ChecksAResponseBodyAgainstTheSpec()
    {
        var fixture = Fixture.For("POST /v1/conversations/{id}/search");
        Assert.Equal(new List<string>(), PinnedSpec.Instance.ValidateResponse(fixture.Operation, fixture.Status, fixture.Body));

        var errors = PinnedSpec.Instance.ValidateResponse(fixture.Operation, 200, """{"messages":[{"id":1}]}""");
        Assert.Contains("id", string.Join("\n", errors));
    }
}
