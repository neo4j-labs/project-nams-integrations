using System.Text.Json.Serialization;

namespace Neo4j.Nams.Models;

/// <summary>A reference to a related entity returned alongside an Entity.</summary>
public class EntityRelationshipRef
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("type")]
    public string Type { get; set; } = "";

    /// <summary>
    /// "out" for (entity)-[Type]->(target) and "in" for (target)-[Type]->(entity);
    /// the Target properties always name the other entity.
    /// </summary>
    [JsonPropertyName("direction")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Direction { get; set; }

    [JsonPropertyName("target_id")]
    public string TargetId { get; set; } = "";

    [JsonPropertyName("target_name")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? TargetName { get; set; }

    [JsonPropertyName("properties")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public Dictionary<string, object?>? Properties { get; set; }
}

/// <summary>A named entity in the knowledge graph.</summary>
public class Entity
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("name")]
    public string Name { get; set; } = "";

    [JsonPropertyName("type")]
    public string Type { get; set; } = "";

    [JsonPropertyName("subtype")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Subtype { get; set; }

    [JsonPropertyName("description")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Description { get; set; }

    [JsonPropertyName("embedding")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double[]? Embedding { get; set; }

    [JsonPropertyName("canonical_name")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? CanonicalName { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = "";

    [JsonPropertyName("updated_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? UpdatedAt { get; set; }

    [JsonPropertyName("confidence")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double? Confidence { get; set; }

    [JsonPropertyName("source_stage")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? SourceStage { get; set; }

    [JsonPropertyName("relationships")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public List<EntityRelationshipRef>? Relationships { get; set; }

    /// <summary>Set by <c>AddEntityAsync</c> when NAMS merged the entity it sent onto an existing one.</summary>
    [JsonPropertyName("resolution")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public EntityResolution? Resolution { get; set; }

    /// <summary>The user whose memory holds the entity; null for a shared entity.</summary>
    [JsonPropertyName("user_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? UserId { get => _userId; set => _userId = string.IsNullOrEmpty(value) ? null : value; }

    private string? _userId;
}

/// <summary>What <c>DeleteUserMemoryAsync</c> deleted, over every call it sent.</summary>
public class UserMemoryDeletion
{
    [JsonPropertyName("user_id")]
    public string UserId { get; set; } = "";

    [JsonPropertyName("deleted")]
    public UserMemoryCounts Deleted { get; set; } = new();
}

/// <summary>The memory that <c>DeleteUserMemoryAsync</c> deleted, by kind.</summary>
public class UserMemoryCounts
{
    [JsonPropertyName("conversations")]
    public int Conversations { get; set; }

    [JsonPropertyName("messages")]
    public int Messages { get; set; }

    [JsonPropertyName("entities")]
    public int Entities { get; set; }

    /// <summary>Relationships between entities, not the links from an entity to the messages it was extracted from.</summary>
    [JsonPropertyName("relationships")]
    public int Relationships { get; set; }

    [JsonPropertyName("aliases")]
    public int Aliases { get; set; }

    [JsonPropertyName("observations")]
    public int Observations { get; set; }

    [JsonPropertyName("reflections")]
    public int Reflections { get; set; }

    [JsonPropertyName("reasoning_traces")]
    public int ReasoningTraces { get; set; }

    [JsonPropertyName("agent_steps")]
    public int AgentSteps { get; set; }

    [JsonPropertyName("tool_calls")]
    public int ToolCalls { get; set; }

    internal void Add(UserMemoryCounts? other)
    {
        if (other == null) return;
        Conversations += other.Conversations;
        Messages += other.Messages;
        Entities += other.Entities;
        Relationships += other.Relationships;
        Aliases += other.Aliases;
        Observations += other.Observations;
        Reflections += other.Reflections;
        ReasoningTraces += other.ReasoningTraces;
        AgentSteps += other.AgentSteps;
        ToolCalls += other.ToolCalls;
    }
}

/// <summary>How NAMS resolved the name that <c>AddEntityAsync</c> sent.</summary>
public class EntityResolution
{
    /// <summary>NAMS's resolution, <c>merged</c>.</summary>
    [JsonPropertyName("outcome")]
    public string Outcome { get; set; } = "";

    /// <summary>The id of the existing entity.</summary>
    [JsonPropertyName("merged_into")]
    public string MergedInto { get; set; } = "";

    /// <summary>The confidence of the match, when NAMS sends one.</summary>
    [JsonPropertyName("confidence")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double? Confidence { get; set; }
}

/// <summary>A user preference.</summary>
public class Preference
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("category")]
    public string Category { get; set; } = "";

    [JsonPropertyName("preference")]
    public string PreferenceText { get; set; } = "";

    [JsonPropertyName("context")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Context { get; set; }

    [JsonPropertyName("embedding")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double[]? Embedding { get; set; }
}

/// <summary>A subject-predicate-object fact triple.</summary>
public class Fact
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("subject")]
    public string Subject { get; set; } = "";

    [JsonPropertyName("predicate")]
    public string Predicate { get; set; } = "";

    [JsonPropertyName("object")]
    public string Object { get; set; } = "";

    [JsonPropertyName("embedding")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double[]? Embedding { get; set; }
}

/// <summary>A typed relationship between two entities.</summary>
public class Relationship
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("source_id")]
    public string SourceId { get; set; } = "";

    [JsonPropertyName("target_id")]
    public string TargetId { get; set; } = "";

    [JsonPropertyName("relationship_type")]
    public string RelationshipType { get; set; } = "";

    [JsonPropertyName("properties")]
    public Dictionary<string, object?>? Properties { get; set; }

    private string? _predicate;

    /// <summary>
    /// The type as the caller wrote it, when NAMS stored the relationship under
    /// its fallback type; otherwise null.
    /// </summary>
    [JsonPropertyName("predicate")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Predicate
    {
        get => _predicate;
        set => _predicate = string.IsNullOrEmpty(value) ? null : value;
    }

    [JsonPropertyName("confidence")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double? Confidence { get; set; }

    /// <summary>
    /// False when NAMS re-asserted a relationship that already existed; null on
    /// the bridge transport.
    /// </summary>
    [JsonPropertyName("created")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? Created { get; set; }
}

/// <summary>Cross-conversation mention list for an entity.</summary>
public class EntityHistory
{
    [JsonPropertyName("entity_id")]
    public string EntityId { get; set; } = "";

    [JsonPropertyName("mentions")]
    public List<EntityMention> Mentions { get; set; } = new();
}

public class EntityMention
{
    [JsonPropertyName("conversation_id")]
    public string ConversationId { get; set; } = "";

    [JsonPropertyName("message_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? MessageId { get; set; }

    [JsonPropertyName("content")]
    public string Content { get; set; } = "";

    [JsonPropertyName("timestamp")]
    public string Timestamp { get; set; } = "";
}

/// <summary>Result of SetEntityFeedbackAsync.</summary>
public class EntityFeedbackResult
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("updated")]
    public bool Updated { get; set; }
}

/// <summary>Result of MergeEntitiesAsync.</summary>
public class EntityMergeResult
{
    [JsonPropertyName("source_id")]
    public string SourceId { get; set; } = "";

    [JsonPropertyName("target_id")]
    public string TargetId { get; set; } = "";

    [JsonPropertyName("status")]
    public string Status { get; set; } = "";
}

public class EntityGraphNode
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("type")] public string Type { get; set; } = "";
}

public class EntityGraphEdge
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("source")] public string Source { get; set; } = "";
    [JsonPropertyName("target")] public string Target { get; set; } = "";
    [JsonPropertyName("type")] public string Type { get; set; } = "";
}

public class EntityGraph
{
    [JsonPropertyName("nodes")] public List<EntityGraphNode> Nodes { get; set; } = new();
    [JsonPropertyName("edges")] public List<EntityGraphEdge> Edges { get; set; } = new();

    /// <summary>
    /// NAMS returned as many nodes as the limit (250 when none is given), so
    /// the graph may have more. Null on the bridge transport.
    /// </summary>
    [JsonPropertyName("truncated")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? Truncated { get; set; }
}

/// <summary>An entity that <c>GetRelatedEntitiesAsync</c> reached.</summary>
public class RelatedEntity : Entity
{
    /// <summary>
    /// The length of its shortest path from the start entity. Null on the
    /// bridge transport.
    /// </summary>
    [JsonPropertyName("hops")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public int? Hops { get; set; }
}

/// <summary>The result of <c>GetRelatedEntitiesAsync</c>, nearest first on the hosted service.</summary>
public class RelatedEntityList
{
    [JsonPropertyName("entities")] public List<RelatedEntity> Entities { get; set; } = new();

    /// <summary>NAMS reached more entities than the limit. Null on the bridge transport.</summary>
    [JsonPropertyName("truncated")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? Truncated { get; set; }
}

/// <summary>The result of <c>ListEntitiesAsync</c>.</summary>
public class EntityList
{
    [JsonPropertyName("entities")] public List<Entity> Entities { get; set; } = new();

    /// <summary>
    /// NAMS returned as many entities as the limit (50 when none is given), so
    /// there may be more. NAMS has no cursor for this list. Null on the bridge
    /// transport.
    /// </summary>
    [JsonPropertyName("truncated")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? Truncated { get; set; }
}
