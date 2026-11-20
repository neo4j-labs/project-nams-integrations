using Neo4j.Nams.Models;
using Xunit;

namespace Neo4j.Nams.Tests.Integration;

/// <summary>The workspace a client acts on, sent as X-Workspace-Id.</summary>
[Trait("Category", "Integration")]
public class WorkspaceTests
{
    private const string Workspace = "6f1c2a7e-0d4b-4c8e-9a51-3b7d2e8f4c10";
    private const string NoConversations = """{"conversations":[]}""";
    private const string OneWorkspace =
        """{"id":"w2","name":"travel","status":"active","workspaces":[],"invitations":[],"invitation":{"id":"i1"}}""";

    public static TheoryData<string, Func<MemoryClient, Task>> WorkspaceRoutes => new()
    {
        { "Connect", c => c.ConnectAsync() },
        { "ListConversations", c => c.ShortTerm.ListConversationsAsync() },
    };

    [Theory]
    [MemberData(nameof(WorkspaceRoutes))]
    public async Task SendsWorkspaceIdAsXWorkspaceId(string _, Func<MemoryClient, Task> call)
    {
        using var server = new OneReplyServer(200, NoConversations);
        using var client = server.Client(configure: o => o.WorkspaceId = Workspace);

        await call(client);

        Assert.Equal(new string?[] { Workspace }, server.WorkspaceHeaders);
    }

    [Fact]
    public async Task KeepsAnXWorkspaceIdOfHeadersOverWorkspaceId()
    {
        using var server = new OneReplyServer(200, NoConversations);
        using var client = server.Client(configure: o =>
        {
            o.WorkspaceId = Workspace;
            o.Headers = new Dictionary<string, string> { ["x-workspace-id"] = "explicit" };
        });

        await client.ShortTerm.ListConversationsAsync();

        Assert.Equal(new string?[] { "explicit" }, server.WorkspaceHeaders);
    }

    public static TheoryData<string, Func<MemoryClient, Task>> AccountLevelRoutes => new()
    {
        { "ListApiKeys", c => c.Auth.ListApiKeysAsync() },
        { "CreateApiKey", c => c.Auth.CreateApiKeyAsync("ci", ApiKeyCategory.Admin) },
        { "RevokeApiKey", c => c.Auth.RevokeApiKeyAsync("k1") },
        { "RevealApiKey", c => c.Auth.RevealApiKeyAsync("k1") },
        { "RotateApiKey", c => c.Auth.RotateApiKeyAsync("k1") },
        { "RefreshAccessToken", c => c.Auth.RefreshAccessTokenAsync("r1") },
    };

    [Theory]
    [MemberData(nameof(AccountLevelRoutes))]
    public async Task SendsNoXWorkspaceIdOnTheAccountLevelAuthRoutes(string _, Func<MemoryClient, Task> call)
    {
        using var server = new OneReplyServer(200, """{"keys":[],"id":"k1","label":"ci","token":"t","refresh_token":"r"}""");
        using var client = server.Client(configure: o => o.WorkspaceId = Workspace);

        await call(client);

        Assert.Equal(new string?[] { null }, server.WorkspaceHeaders);
    }

    public static TheoryData<string, Func<MemoryClient, Task>> AccountLevelWorkspaceRoutes => new()
    {
        { "Workspace.Create", c => c.Workspace.CreateAsync("travel") },
        { "Workspace.List", c => c.Workspace.ListAsync() },
        { "Workspace.ListMyInvitations", c => c.Workspace.ListMyInvitationsAsync() },
        { "Workspace.AcceptInvitation", c => c.Workspace.AcceptInvitationAsync("i1") },
        { "Workspace.DeclineInvitation", c => c.Workspace.DeclineInvitationAsync("i1") },
        { "Workspace.Leave", c => c.Workspace.LeaveAsync("w2") },
    };

    [Theory]
    [MemberData(nameof(AccountLevelWorkspaceRoutes))]
    public async Task SendsNoXWorkspaceIdOnTheAccountLevelWorkspaceRoutes(string _, Func<MemoryClient, Task> call)
    {
        using var server = new OneReplyServer(200, OneWorkspace);
        using var client = server.Client(configure: o => o.WorkspaceId = Workspace);

        await call(client);

        Assert.Equal(new string?[] { null }, server.WorkspaceHeaders);
    }

    public static TheoryData<string, Func<MemoryClient, Task>> WorkspaceAdministrationRoutes => new()
    {
        { "Workspace.Get", c => c.Workspace.GetAsync() },
        { "Workspace.Provision", c => c.Workspace.ProvisionAsync() },
        { "Workspace.GetResolutionConfig", c => c.Workspace.GetResolutionConfigAsync() },
    };

    [Theory]
    [MemberData(nameof(WorkspaceAdministrationRoutes))]
    public async Task SendsWorkspaceIdOnTheRoutesThatActOnTheWorkspace(string _, Func<MemoryClient, Task> call)
    {
        using var server = new OneReplyServer(200, OneWorkspace);
        using var client = server.Client(configure: o => o.WorkspaceId = Workspace);

        await call(client);

        Assert.Equal(new string?[] { Workspace }, server.WorkspaceHeaders);
    }

    [Fact]
    public async Task SendsNoXWorkspaceIdOnTheBridgeTransportWhichHasNoWorkspaces()
    {
        using var server = new OneReplyServer(200, "[]");
        using var client = server.Client(path: "", configure: o => o.WorkspaceId = Workspace);

        await client.ShortTerm.ListSessionsAsync();

        Assert.Equal(new string?[] { null }, server.WorkspaceHeaders);
    }
}

[CollectionDefinition(Name, DisableParallelization = true)]
public class WorkspaceEnvironment
{
    public const string Name = "MEMORY_WORKSPACE_ID";
}

/// <summary>Sets MEMORY_WORKSPACE_ID, which every client of the process reads, so it runs alone.</summary>
[Trait("Category", "Integration")]
[Collection(WorkspaceEnvironment.Name)]
public class WorkspaceEnvironmentTests : IDisposable
{
    private const string Workspace = "6f1c2a7e-0d4b-4c8e-9a51-3b7d2e8f4c10";
    private readonly string? _saved = Environment.GetEnvironmentVariable(WorkspaceEnvironment.Name);

    public void Dispose() => Environment.SetEnvironmentVariable(WorkspaceEnvironment.Name, _saved);

    [Theory]
    [InlineData(Workspace, Workspace)]
    [InlineData(null, null)]
    public async Task ReadsTheWorkspaceFromMemoryWorkspaceIdWhenTheOptionIsNull(string? environment, string? sent)
    {
        Environment.SetEnvironmentVariable(WorkspaceEnvironment.Name, environment);
        using var server = new OneReplyServer(200, """{"conversations":[]}""");
        using var client = server.Client();

        await client.ShortTerm.ListConversationsAsync();

        Assert.Equal(new[] { sent }, server.WorkspaceHeaders);
    }
}
