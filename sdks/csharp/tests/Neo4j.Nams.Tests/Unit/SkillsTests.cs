using Neo4j.Nams.Models;
using Neo4j.Nams.Skills;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class SkillsTests
{
    public static TheoryData<string> Methods => new()
    {
        "GetCapabilitiesAsync", "GenerateAsync", "GetRunAsync", "ListAsync", "GetAsync", "ReviewAsync", "PublishAsync",
        "DeleteAsync", "ListPublishedAsync", "DownloadAsync", "VerifyAsync", "ExplainProvenanceAsync", "GetDriftAsync",
        "GetGovernanceAsync", "PreviewEditAsync", "CommitEditAsync", "ExtractSubprocedureAsync",
    };

    private static Task Call(MemoryClient client, string method) => method switch
    {
        "GetCapabilitiesAsync" => client.Skills.GetCapabilitiesAsync(),
        "GenerateAsync" => client.Skills.GenerateAsync(new SkillScope(SkillScopeType.Workspace)),
        "GetRunAsync" => client.Skills.GetRunAsync("run-1"),
        "ListAsync" => client.Skills.ListAsync(),
        "GetAsync" => client.Skills.GetAsync("sk-1"),
        "ReviewAsync" => client.Skills.ReviewAsync("sk-1", SkillReviewDecision.Approve),
        "PublishAsync" => client.Skills.PublishAsync("sk-1"),
        "DeleteAsync" => client.Skills.DeleteAsync("sk-1"),
        "ListPublishedAsync" => client.Skills.ListPublishedAsync(),
        "DownloadAsync" => client.Skills.DownloadAsync("sk-1"),
        "VerifyAsync" => client.Skills.VerifyAsync("sk-1"),
        "ExplainProvenanceAsync" => client.Skills.ExplainProvenanceAsync("sk-1"),
        "GetDriftAsync" => client.Skills.GetDriftAsync("sk-1"),
        "GetGovernanceAsync" => client.Skills.GetGovernanceAsync(),
        "PreviewEditAsync" => client.Skills.PreviewEditAsync("sk-1", [new SkillEditOp(SkillEditOpKind.Remove, "step-1")]),
        "CommitEditAsync" => client.Skills.CommitEditAsync("sk-1", [new SkillEditOp(SkillEditOpKind.Remove, "step-1")]),
        "ExtractSubprocedureAsync" => client.Skills.ExtractSubprocedureAsync("sk-1", ["step-1"]),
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
