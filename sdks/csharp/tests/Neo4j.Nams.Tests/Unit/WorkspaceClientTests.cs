using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Unit;

[Trait("Category", "Unit")]
public class WorkspaceClientTests
{
    private static readonly DatabaseConnectionInput Connection = new("neo4j+s://db.example.com", "nams", "secret");

    public static TheoryData<string> Methods => new()
    {
        "CreateAsync", "ListAsync", "GetAsync", "RenameAsync", "DeleteAsync", "ProvisionAsync", "ReprovisionAsync",
        "ListArchivesAsync", "ListMembersAsync", "InviteMemberAsync", "RemoveMemberAsync", "ListInvitationsAsync",
        "RevokeInvitationAsync", "ListMyInvitationsAsync", "AcceptInvitationAsync", "DeclineInvitationAsync",
        "LeaveAsync", "GetDatabaseAsync", "SwitchDatabaseAsync", "TestDatabaseConnectionAsync",
        "RevealDatabaseCredentialsAsync", "GetResolutionConfigAsync", "SetResolutionConfigAsync",
        "GetRelationsConfigAsync", "SetRelationsConfigAsync",
    };

    private static Task Call(MemoryClient client, string method) => method switch
    {
        "CreateAsync" => client.Workspace.CreateAsync("travel"),
        "ListAsync" => client.Workspace.ListAsync(),
        "GetAsync" => client.Workspace.GetAsync(),
        "RenameAsync" => client.Workspace.RenameAsync("travel"),
        "DeleteAsync" => client.Workspace.DeleteAsync(),
        "ProvisionAsync" => client.Workspace.ProvisionAsync(),
        "ReprovisionAsync" => client.Workspace.ReprovisionAsync(),
        "ListArchivesAsync" => client.Workspace.ListArchivesAsync(),
        "ListMembersAsync" => client.Workspace.ListMembersAsync(),
        "InviteMemberAsync" => client.Workspace.InviteMemberAsync(InviteRole.Viewer, email: "ivy@example.com"),
        "RemoveMemberAsync" => client.Workspace.RemoveMemberAsync("u-1"),
        "ListInvitationsAsync" => client.Workspace.ListInvitationsAsync(),
        "RevokeInvitationAsync" => client.Workspace.RevokeInvitationAsync("i-1"),
        "ListMyInvitationsAsync" => client.Workspace.ListMyInvitationsAsync(),
        "AcceptInvitationAsync" => client.Workspace.AcceptInvitationAsync("i-1"),
        "DeclineInvitationAsync" => client.Workspace.DeclineInvitationAsync("i-1"),
        "LeaveAsync" => client.Workspace.LeaveAsync("ws-1"),
        "GetDatabaseAsync" => client.Workspace.GetDatabaseAsync(),
        "SwitchDatabaseAsync" => client.Workspace.SwitchDatabaseAsync(DatabaseMode.External, Connection),
        "TestDatabaseConnectionAsync" => client.Workspace.TestDatabaseConnectionAsync(Connection),
        "RevealDatabaseCredentialsAsync" => client.Workspace.RevealDatabaseCredentialsAsync(),
        "GetResolutionConfigAsync" => client.Workspace.GetResolutionConfigAsync(),
        "SetResolutionConfigAsync" => client.Workspace.SetResolutionConfigAsync(new ResolutionConfig { TopK = 10 }),
        "GetRelationsConfigAsync" => client.Workspace.GetRelationsConfigAsync(),
        "SetRelationsConfigAsync" => client.Workspace.SetRelationsConfigAsync(new RelationsConfig { AllowedTypes = new() { "WORKS_AT" } }),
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
