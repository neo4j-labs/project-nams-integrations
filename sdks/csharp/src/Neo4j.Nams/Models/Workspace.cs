using System.Text.Json.Serialization;

namespace Neo4j.Nams.Models;

/// <summary>The roles that an invitation can give: an owner is never invited.</summary>
public enum InviteRole
{
    Admin,
    Developer,
    Viewer
}

/// <summary>Where a workspace's memory is stored.</summary>
public enum DatabaseMode
{
    Managed,
    External
}

/// <summary>A workspace. Each method fills the properties that its NAMS operation returns.</summary>
public class Workspace
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("name")] public string Name { get; set; } = "";

    /// <summary><c>pending</c>, <c>active</c>, <c>restoring</c> or <c>error</c>.</summary>
    [JsonPropertyName("status")] public string? Status { get; set; }

    /// <summary>Why the workspace is in <c>error</c>.</summary>
    [JsonPropertyName("status_message")] public string? StatusMessage { get; set; }

    /// <summary>The caller's role, from <c>ListAsync</c>.</summary>
    [JsonPropertyName("role")] public string? Role { get; set; }

    /// <summary><c>managed</c> or <c>external</c>.</summary>
    [JsonPropertyName("db_mode")] public string? DbMode { get; set; }

    [JsonPropertyName("plan")] public string? Plan { get; set; }
    [JsonPropertyName("created_at")] public string? CreatedAt { get; set; }

    /// <summary>The time from which NAMS deletes the workspace; null for a workspace that stays.</summary>
    [JsonPropertyName("delete_at")] public string? DeleteAt { get; set; }

    /// <summary>Days without activity after which NAMS deletes a managed database, keeping a snapshot.</summary>
    [JsonPropertyName("managed_db_inactivity_days")] public int? ManagedDbInactivityDays { get; set; }
}

/// <summary>The answer to <c>ProvisionAsync</c> or <c>ReprovisionAsync</c>.</summary>
public class ProvisionResult
{
    /// <summary><c>active</c>, <c>restoring</c> or <c>provisioning</c>.</summary>
    [JsonPropertyName("status")] public string Status { get; set; } = "";

    /// <summary>Whether NAMS reused a database that it had already started.</summary>
    [JsonPropertyName("adopted")] public bool Adopted { get; set; }

    /// <summary>The database is still starting: call again, and that call continues the work.</summary>
    [JsonPropertyName("retry")] public bool Retry { get; set; }

    [JsonPropertyName("message")] public string? Message { get; set; }
}

/// <summary>A snapshot of the workspace's database, written when NAMS deleted it for inactivity.</summary>
public class WorkspaceArchive
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("created_at")] public string? CreatedAt { get; set; }
    [JsonPropertyName("expires_at")] public string? ExpiresAt { get; set; }
    [JsonPropertyName("nodes")] public long Nodes { get; set; }
    [JsonPropertyName("relationships")] public long Relationships { get; set; }
}

/// <summary>A member of a workspace; <see cref="Id"/> is the member's user id.</summary>
public class WorkspaceMember
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("email")] public string? Email { get; set; }
    [JsonPropertyName("name")] public string? Name { get; set; }
    [JsonPropertyName("role")] public string? Role { get; set; }
    [JsonPropertyName("joined_at")] public string? JoinedAt { get; set; }
}

/// <summary>An invitation to a workspace, addressed by <see cref="Email"/> or by <see cref="InviteeUserId"/>.</summary>
public class WorkspaceInvitation
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("workspace_id")] public string WorkspaceId { get; set; } = "";
    [JsonPropertyName("workspace_name")] public string? WorkspaceName { get; set; }
    [JsonPropertyName("email")] public string? Email { get; set; }
    [JsonPropertyName("invitee_user_id")] public string? InviteeUserId { get; set; }
    [JsonPropertyName("role")] public string Role { get; set; } = "";

    /// <summary><c>pending</c>, <c>accepted</c>, <c>declined</c>, <c>revoked</c> or <c>expired</c>.</summary>
    [JsonPropertyName("status")] public string Status { get; set; } = "";

    [JsonPropertyName("invited_by")] public string? InvitedBy { get; set; }
    [JsonPropertyName("invited_by_name")] public string? InvitedByName { get; set; }
    [JsonPropertyName("created_at")] public string? CreatedAt { get; set; }
    [JsonPropertyName("expires_at")] public string? ExpiresAt { get; set; }
}

/// <summary>
/// The answer to <c>InviteMemberAsync</c>: <c>invited</c>, with the invitation,
/// or <c>updated</c> when the user was a member and has the new role.
/// </summary>
public class MemberInvite
{
    [JsonPropertyName("status")] public string Status { get; set; } = "";
    [JsonPropertyName("invitation")] public WorkspaceInvitation? Invitation { get; set; }

    /// <summary>Accepts the invitation for whoever holds it: send it only to the invitee.</summary>
    [JsonPropertyName("invite_token")] public string? InviteToken { get; set; }

    [JsonPropertyName("invite_url")] public string? InviteUrl { get; set; }
}

/// <summary>A connection to the workspace's database, as NAMS reports it.</summary>
public class DatabaseConnection
{
    [JsonPropertyName("uri")] public string? Uri { get; set; }
    [JsonPropertyName("database")] public string? Database { get; set; }
    [JsonPropertyName("username")] public string? Username { get; set; }

    /// <summary>Set only by <c>RevealDatabaseCredentialsAsync</c>.</summary>
    [JsonPropertyName("password")] public string? Password { get; set; }
}

/// <summary>The connections of a managed database.</summary>
public class DatabaseConnections
{
    [JsonPropertyName("rw")] public DatabaseConnection? Rw { get; set; }
}

/// <summary>
/// The workspace's database: <see cref="Connections"/> for a managed one,
/// <see cref="Connection"/> for an external one.
/// </summary>
public class DatabaseConfig
{
    /// <summary><c>managed</c> or <c>external</c>.</summary>
    [JsonPropertyName("mode")] public string Mode { get; set; } = "";

    [JsonPropertyName("connection")] public DatabaseConnection? Connection { get; set; }
    [JsonPropertyName("connections")] public DatabaseConnections? Connections { get; set; }
}

/// <summary>An external Neo4j. A null <see cref="Database"/> is the instance's home database.</summary>
public sealed record DatabaseConnectionInput(string Uri, string Username, string Password)
{
    public string? Database { get; init; }
}

/// <summary>
/// The answer to <c>SwitchDatabaseAsync</c>. A switch to managed whose database is still starting has
/// <see cref="Retry"/>: the workspace is already managed, and <c>ProvisionAsync</c> continues the work.
/// </summary>
public class DatabaseSwitch
{
    /// <summary><c>managed</c> or <c>external</c>.</summary>
    [JsonPropertyName("mode")] public string Mode { get; set; } = "";

    /// <summary><c>active</c>, or <c>provisioning</c> while the managed database starts.</summary>
    [JsonPropertyName("status")] public string? Status { get; set; }

    /// <summary>Whether a switch to managed reused the workspace's earlier managed database.</summary>
    [JsonPropertyName("reused")] public bool Reused { get; set; }

    /// <summary>The managed database is still starting: call <c>ProvisionAsync</c> to continue.</summary>
    [JsonPropertyName("retry")] public bool Retry { get; set; }

    [JsonPropertyName("message")] public string? Message { get; set; }
}

/// <summary>The answer to <c>TestDatabaseConnectionAsync</c>.</summary>
public class DatabaseConnectionTest
{
    [JsonPropertyName("success")] public bool Success { get; set; }
    [JsonPropertyName("error")] public string? Error { get; set; }
}

/// <summary>
/// The entity-resolution thresholds. A null property is one that NAMS did not
/// send, or that a set leaves to NAMS's default.
/// </summary>
public class ResolutionConfig
{
    [JsonPropertyName("enabled")] public bool? Enabled { get; set; }
    [JsonPropertyName("auto_merge_threshold")] public double? AutoMergeThreshold { get; set; }
    [JsonPropertyName("review_threshold")] public double? ReviewThreshold { get; set; }
    [JsonPropertyName("embedding_weight")] public double? EmbeddingWeight { get; set; }
    [JsonPropertyName("fuzzy_weight")] public double? FuzzyWeight { get; set; }
    [JsonPropertyName("fuzzy_min_score")] public double? FuzzyMinScore { get; set; }
    [JsonPropertyName("semantic_min_score")] public double? SemanticMinScore { get; set; }
    [JsonPropertyName("top_k")] public int? TopK { get; set; }
    [JsonPropertyName("type_strict")] public bool? TypeStrict { get; set; }

    /// <summary>Merge an entity into the one that a coreference resolves it to.</summary>
    [JsonPropertyName("coref_merge")] public bool? CorefMerge { get; set; }

    /// <summary>How many more vector candidates than <see cref="TopK"/> NAMS reads before it scores them.</summary>
    [JsonPropertyName("vector_overfetch")] public int? VectorOverfetch { get; set; }
}

/// <summary>
/// The typed-relation allowlist. A null property is one that NAMS did not
/// send, or that a set leaves to NAMS's default.
/// </summary>
public class RelationsConfig
{
    [JsonPropertyName("enabled")] public bool? Enabled { get; set; }
    [JsonPropertyName("allowed_types")] public List<string>? AllowedTypes { get; set; }
    [JsonPropertyName("fallback_type")] public string? FallbackType { get; set; }
    [JsonPropertyName("min_confidence")] public double? MinConfidence { get; set; }

    /// <summary>Keyed by relation type, as written.</summary>
    [JsonPropertyName("custom_descriptions")] public Dictionary<string, string>? CustomDescriptions { get; set; }

    /// <summary>Read-only: what the active ontology declares.</summary>
    [JsonPropertyName("ontology_types")] public List<string>? OntologyTypes { get; set; }

    /// <summary>Read-only: <see cref="AllowedTypes"/> and <see cref="OntologyTypes"/> together.</summary>
    [JsonPropertyName("effective_allowed_types")] public List<string>? EffectiveAllowedTypes { get; set; }
}
