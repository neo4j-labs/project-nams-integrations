using Neo4j.Nams.Models;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.Workspaces;

/// <summary>
/// Workspace administration: creating and provisioning workspaces, their
/// members and invitations, their database, and their resolution and
/// relations settings. Hosted service only: on the bridge transport each
/// method throws <see cref="NotSupportedException"/> before any request.
/// </summary>
/// <remarks>
/// NAMS decides which credential may call each method. Most refuse an API key
/// with 403 (<see cref="Errors.ForbiddenException"/>) and need a user token,
/// which the client sends where it sends an API key:
/// <see cref="MemoryClientOptions.ApiKey"/>, or
/// <see cref="MemoryClientOptions.TokenProvider"/>.
/// </remarks>
public class WorkspaceClient
{
    private readonly ITransport _transport;

    internal WorkspaceClient(ITransport transport) { _transport = transport; }

    /// <summary>
    /// Creates a workspace, owned by the caller, with status <c>pending</c>. A
    /// managed workspace has no database until <see cref="ProvisionAsync"/>.
    /// <para>
    /// Needs a user token, an Admin API key or a Lifecycle API key. A Lifecycle API
    /// key must send <paramref name="deleteAfterMinutes"/>: without it NAMS answers
    /// 400 <c>invalid_delete_after_minutes</c>
    /// (<see cref="Errors.BadRequestException"/>). A self-hosted NAMS answers a
    /// deadline, and a Lifecycle API key, with 409
    /// <c>managed_provisioning_disabled</c> (<see cref="Errors.ConflictException"/>).
    /// </para>
    /// </summary>
    /// <param name="name">
    /// The workspace's name, unique per owner. A deleted workspace keeps its own:
    /// NAMS answers 409 <c>name_taken</c> (<see cref="Errors.ConflictException"/>)
    /// for a name that is in use or was.
    /// </param>
    /// <param name="deleteAfterMinutes">
    /// Makes the workspace temporary: once this many minutes have passed, NAMS
    /// deletes it and its database, with no snapshot. NAMS looks for such workspaces
    /// about once an hour, so one can live longer. From 5 to 1440; another value
    /// throws <see cref="Errors.ValidationException"/>.
    /// </param>
    /// <param name="ct">Cancels the request and the wait before a retry.</param>
    public async Task<Workspace> CreateAsync(string name, int? deleteAfterMinutes = null, CancellationToken ct = default) =>
        (await _transport.RequestAsync<Workspace>("create_workspace",
            new() { ["name"] = name, ["delete_after_minutes"] = deleteAfterMinutes }, ct))!;

    /// <summary>
    /// The workspaces that the caller is a member of, with the caller's role. A
    /// Workspace API key sees only its own workspace.
    /// </summary>
    public async Task<List<Workspace>> ListAsync(CancellationToken ct = default) =>
        await _transport.RequestAsync<List<Workspace>>("list_workspaces", new(), ct) ?? new List<Workspace>();

    /// <summary>The client's workspace. Needs a user token or an Admin API key.</summary>
    public async Task<Workspace> GetAsync(CancellationToken ct = default) =>
        (await _transport.RequestAsync<Workspace>("get_workspace", new(), ct))!;

    /// <summary>Renames the client's workspace. Needs a user token of an owner or admin.</summary>
    public Task RenameAsync(string name, CancellationToken ct = default) =>
        _transport.RequestAsync("rename_workspace", new() { ["name"] = name }, ct);

    /// <summary>
    /// Deletes the client's workspace, and a managed database with it,
    /// permanently, and revokes the API keys bound to it. NAMS keeps a user's last
    /// workspace.
    /// <para>
    /// Needs a user token of an owner, or an API key of one: the key that created
    /// the workspace, or a key rotated from it. An Admin API key also deletes a
    /// workspace that has no creating key on record, such as one that a user made.
    /// </para>
    /// </summary>
    public Task DeleteAsync(CancellationToken ct = default) =>
        _transport.RequestAsync("delete_workspace", new(), ct);

    /// <summary>
    /// Creates the workspace's managed database, and answers once it serves.
    /// When it is still starting, the result has <see cref="ProvisionResult.Retry"/>:
    /// call again, and that call continues. A self-hosted NAMS has no managed
    /// database, and answers 409 <c>managed_provisioning_disabled</c>
    /// (<see cref="Errors.ConflictException"/>).
    /// <para>
    /// Needs a user token or an Admin API key of an owner or admin; a Workspace API
    /// key created with <c>allowProvision</c>; or the Lifecycle API key that created
    /// the workspace, or a key rotated from it. A Workspace or Lifecycle API key
    /// cannot choose a snapshot.
    /// </para>
    /// </summary>
    /// <param name="restoreFromArchive">A snapshot id from <see cref="ListArchivesAsync"/>, restored into the new database.</param>
    public async Task<ProvisionResult> ProvisionAsync(string? restoreFromArchive = null, CancellationToken ct = default) =>
        (await _transport.RequestAsync<ProvisionResult>("provision_workspace",
            new() { ["restore_from_archive"] = restoreFromArchive }, ct))!;

    /// <summary>
    /// Brings back a workspace whose database failed or was deleted for
    /// inactivity, as <see cref="ProvisionAsync"/> does. A Workspace or Lifecycle
    /// API key restores the newest snapshot, and cannot choose one.
    /// </summary>
    /// <param name="restoreFromArchive">A snapshot id from <see cref="ListArchivesAsync"/>, restored into the new database.</param>
    public async Task<ProvisionResult> ReprovisionAsync(string? restoreFromArchive = null, CancellationToken ct = default) =>
        (await _transport.RequestAsync<ProvisionResult>("reprovision_workspace",
            new() { ["restore_from_archive"] = restoreFromArchive }, ct))!;

    /// <summary>
    /// The snapshots that <see cref="ProvisionAsync"/> can restore, newest
    /// first. Needs a user token or an Admin API key.
    /// </summary>
    public async Task<List<WorkspaceArchive>> ListArchivesAsync(CancellationToken ct = default) =>
        await _transport.RequestAsync<List<WorkspaceArchive>>("list_workspace_archives", new(), ct) ?? new List<WorkspaceArchive>();

    /// <summary>The workspace's members. Needs a user token or an Admin API key.</summary>
    public async Task<List<WorkspaceMember>> ListMembersAsync(CancellationToken ct = default) =>
        await _transport.RequestAsync<List<WorkspaceMember>>("list_workspace_members", new(), ct) ?? new List<WorkspaceMember>();

    /// <summary>
    /// Invites a user by <paramref name="email"/> or by <paramref name="userId"/>,
    /// or gives a member a new role. A user becomes a member only by accepting.
    /// Needs a user token of an owner or admin. On the REST transport, a call
    /// with neither or both throws <see cref="Errors.ValidationException"/>
    /// before any request.
    /// </summary>
    public async Task<MemberInvite> InviteMemberAsync(InviteRole role, string? email = null, string? userId = null,
        CancellationToken ct = default) =>
        (await _transport.RequestAsync<MemberInvite>("invite_workspace_member", new()
        {
            ["role"] = role.ToString().ToLowerInvariant(),
            ["email"] = email,
            ["user_id"] = userId,
        }, ct))!;

    /// <summary>Removes a member. Needs a user token of an owner or admin.</summary>
    public Task RemoveMemberAsync(string userId, CancellationToken ct = default) =>
        _transport.RequestAsync("remove_workspace_member", new() { ["user_id"] = userId }, ct);

    /// <summary>The workspace's open invitations, newest first. Needs a user token of an owner or admin.</summary>
    public async Task<List<WorkspaceInvitation>> ListInvitationsAsync(CancellationToken ct = default) =>
        await _transport.RequestAsync<List<WorkspaceInvitation>>("list_workspace_invitations", new(), ct)
            ?? new List<WorkspaceInvitation>();

    /// <summary>Closes a pending invitation. Needs a user token of an owner or admin.</summary>
    public Task RevokeInvitationAsync(string invitationId, CancellationToken ct = default) =>
        _transport.RequestAsync("revoke_workspace_invitation", new() { ["invitation_id"] = invitationId }, ct);

    /// <summary>The invitations that the caller can accept. An API key lists those of its owner.</summary>
    public async Task<List<WorkspaceInvitation>> ListMyInvitationsAsync(CancellationToken ct = default) =>
        await _transport.RequestAsync<List<WorkspaceInvitation>>("list_my_invitations", new(), ct)
            ?? new List<WorkspaceInvitation>();

    /// <summary>Joins the workspace of an invitation addressed to the caller. Needs a user token.</summary>
    public async Task<WorkspaceInvitation> AcceptInvitationAsync(string invitationId, CancellationToken ct = default) =>
        (await _transport.RequestAsync<WorkspaceInvitation>("accept_invitation", new() { ["invitation_id"] = invitationId }, ct))!;

    /// <summary>Closes an invitation addressed to the caller. Needs a user token.</summary>
    public Task DeclineInvitationAsync(string invitationId, CancellationToken ct = default) =>
        _transport.RequestAsync("decline_invitation", new() { ["invitation_id"] = invitationId }, ct);

    /// <summary>Leaves a workspace. Needs a user token. NAMS keeps a workspace's last owner.</summary>
    public Task LeaveAsync(string workspaceId, CancellationToken ct = default) =>
        _transport.RequestAsync("leave_workspace", new() { ["workspace_id"] = workspaceId }, ct);

    /// <summary>
    /// The workspace's database mode and connection, without the password.
    /// Needs a user token or an Admin API key.
    /// </summary>
    public async Task<DatabaseConfig> GetDatabaseAsync(CancellationToken ct = default) =>
        (await _transport.RequestAsync<DatabaseConfig>("get_workspace_database", new(), ct))!;

    /// <summary>
    /// Switches between a managed database and an external Neo4j. NAMS tests an
    /// external one before it switches, and copies no data. When a managed
    /// database is still starting, the result has <see cref="DatabaseSwitch.Retry"/>:
    /// the workspace is managed, and <see cref="ProvisionAsync"/> continues the
    /// work. A self-hosted NAMS answers a switch to managed with 409
    /// <c>managed_provisioning_disabled</c>.
    /// Needs a user token of an owner or admin. On the REST transport, a switch
    /// to external without <paramref name="connection"/> throws
    /// <see cref="Errors.ValidationException"/> before any request.
    /// </summary>
    public async Task<DatabaseSwitch> SwitchDatabaseAsync(DatabaseMode mode, DatabaseConnectionInput? connection = null,
        CancellationToken ct = default) =>
        (await _transport.RequestAsync<DatabaseSwitch>("switch_workspace_database", new()
        {
            ["mode"] = mode.ToString().ToLowerInvariant(),
            ["connection"] = connection == null ? null : ConnectionParams(connection),
        }, ct))!;

    /// <summary>Tests an external Neo4j without storing anything. Needs a user token of an owner or admin.</summary>
    public async Task<DatabaseConnectionTest> TestDatabaseConnectionAsync(DatabaseConnectionInput connection,
        CancellationToken ct = default) =>
        (await _transport.RequestAsync<DatabaseConnectionTest>("test_workspace_database_connection",
            ConnectionParams(connection), ct))!;

    /// <summary>
    /// The workspace's database with its password. NAMS audits each call. The
    /// client never logs a response body, and keeps no copy: do not log the
    /// result. Needs a user token of an owner or admin.
    /// </summary>
    public async Task<DatabaseConfig> RevealDatabaseCredentialsAsync(CancellationToken ct = default) =>
        (await _transport.RequestAsync<DatabaseConfig>("reveal_workspace_database_credentials", new(), ct))!;

    /// <summary>The workspace's entity-resolution thresholds, or NAMS's defaults.</summary>
    public async Task<ResolutionConfig> GetResolutionConfigAsync(CancellationToken ct = default) =>
        (await _transport.RequestAsync<ResolutionConfig>("get_resolution_config", new(), ct))!;

    /// <summary>
    /// Sets the entity-resolution thresholds. A null property takes NAMS's
    /// default, not its stored value. NAMS corrects a combination that cannot
    /// work, and returns what it stored. Needs a user token of an owner or admin.
    /// </summary>
    public async Task<ResolutionConfig> SetResolutionConfigAsync(ResolutionConfig config, CancellationToken ct = default) =>
        (await _transport.RequestAsync<ResolutionConfig>("set_resolution_config", new()
        {
            ["enabled"] = config.Enabled,
            ["auto_merge_threshold"] = config.AutoMergeThreshold,
            ["review_threshold"] = config.ReviewThreshold,
            ["embedding_weight"] = config.EmbeddingWeight,
            ["fuzzy_weight"] = config.FuzzyWeight,
            ["fuzzy_min_score"] = config.FuzzyMinScore,
            ["semantic_min_score"] = config.SemanticMinScore,
            ["top_k"] = config.TopK,
            ["type_strict"] = config.TypeStrict,
            ["coref_merge"] = config.CorefMerge,
            ["vector_overfetch"] = config.VectorOverfetch,
        }, ct))!;

    /// <summary>The workspace's typed-relation allowlist, or NAMS's defaults, with what the active ontology adds.</summary>
    public async Task<RelationsConfig> GetRelationsConfigAsync(CancellationToken ct = default) =>
        (await _transport.RequestAsync<RelationsConfig>("get_relations_config", new(), ct))!;

    /// <summary>
    /// Sets the typed-relation allowlist. A null property takes NAMS's default,
    /// not its stored value; <see cref="RelationsConfig.OntologyTypes"/> and
    /// <see cref="RelationsConfig.EffectiveAllowedTypes"/> are not sent. Needs a
    /// user token of an owner or admin.
    /// </summary>
    public async Task<RelationsConfig> SetRelationsConfigAsync(RelationsConfig config, CancellationToken ct = default) =>
        (await _transport.RequestAsync<RelationsConfig>("set_relations_config", new()
        {
            ["enabled"] = config.Enabled,
            ["allowed_types"] = config.AllowedTypes,
            ["fallback_type"] = config.FallbackType,
            ["min_confidence"] = config.MinConfidence,
            ["custom_descriptions"] = config.CustomDescriptions,
        }, ct))!;

    private static Dictionary<string, object?> ConnectionParams(DatabaseConnectionInput connection) => new()
    {
        ["uri"] = connection.Uri,
        ["username"] = connection.Username,
        ["password"] = connection.Password,
        ["database"] = connection.Database,
    };
}
