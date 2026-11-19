namespace Neo4j.Nams.Models;

/// <summary>What a skill distillation reads from the workspace's memory.</summary>
public enum SkillScopeType
{
    Workspace,
    Conversations,
    Traces,
    Entity,
    OntologyClass,
    Time
}

/// <summary>
/// The slice of memory that <see cref="Skills.SkillsClient.GenerateAsync"/> distills.
/// Each type but <see cref="SkillScopeType.Workspace"/> needs its property:
/// <see cref="ConversationIds"/>, <see cref="TraceIds"/> (reasoning traces, their
/// steps and the messages they brought), <see cref="EntityId"/>,
/// <see cref="OntologyClass"/>, or <see cref="From"/> and <see cref="To"/>.
/// </summary>
public sealed record SkillScope(SkillScopeType Type)
{
    /// <summary>Reads only this user's memory; composes with any type.</summary>
    public string? UserId { get; init; }
    public IReadOnlyList<string>? ConversationIds { get; init; }
    public IReadOnlyList<string>? TraceIds { get; init; }
    public string? EntityId { get; init; }
    public string? OntologyClass { get; init; }
    /// <summary>An ISO 8601 time.</summary>
    public string? From { get; init; }
    /// <summary>An ISO 8601 time.</summary>
    public string? To { get; init; }
    /// <summary>Narrows a re-distill to one community of steps.</summary>
    public IReadOnlyList<string>? FocusEntityIds { get; init; }
}

/// <summary>The form of a skill's procedure.</summary>
public enum SkillProcedureFormat
{
    Graph,
    Prose
}

/// <summary>Approves or rejects a skill's latest version.</summary>
public enum SkillReviewDecision
{
    Approve,
    Reject
}
