using System.Text.Json;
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
/// <summary>An entity of <c>BulkAddEntitiesAsync</c>.</summary>
public class NewEntity
{
    public string Name { get; set; } = "";

    public string Type { get; set; } = "";

    public string? Description { get; set; }

    /// <summary>The entity's typed property values, with their keys as written.</summary>
    public IReadOnlyDictionary<string, string>? Properties { get; set; }

    /// <summary>
    /// The user whose memory the entity belongs to; null for a shared entity. A
    /// blank one throws <see cref="Errors.ValidationException"/>.
    /// </summary>
    public string? UserId { get; set; }
}

/// <summary>
/// What NAMS did with the entities of one <c>BulkAddEntitiesAsync</c> call,
/// with one outcome per entity sent, in the order sent.
/// </summary>
public class BulkEntitiesResult
{
    [JsonPropertyName("created")] public int Created { get; set; }
    [JsonPropertyName("merged")] public int Merged { get; set; }
    [JsonPropertyName("review_pending")] public int ReviewPending { get; set; }
    [JsonPropertyName("failed")] public int Failed { get; set; }
    [JsonPropertyName("results")] public List<BulkEntityOutcome> Results { get; set; } = new();
}

/// <summary>
/// What NAMS did with the entity at <see cref="Index"/> of the list sent.
/// <see cref="Error"/> is set, and <see cref="Id"/> and <see cref="Resolution"/>
/// are null, when NAMS did not write it.
/// </summary>
public class BulkEntityOutcome
{
    [JsonPropertyName("index")] public int Index { get; set; }
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("type")] public string Type { get; set; } = "";

    /// <summary>For a merged entity, the id of the entity it was merged into.</summary>
    [JsonPropertyName("id")] public string? Id { get; set; }

    /// <summary><c>created</c>, <c>merged</c> or <c>review_pending</c>.</summary>
    [JsonPropertyName("resolution")] public string? Resolution { get; set; }

    [JsonPropertyName("merged_into")] public string? MergedInto { get; set; }

    /// <summary>For <c>review_pending</c>, the entity that NAMS queued it for review against.</summary>
    [JsonPropertyName("duplicate_of")] public string? DuplicateOf { get; set; }

    [JsonPropertyName("user_id")] public string? UserId { get; set; }
    [JsonPropertyName("error")] public string? Error { get; set; }
}

/// <summary>A relationship of <c>BulkAddRelationshipsAsync</c>.</summary>
public class NewRelationship
{
    public string SourceId { get; set; } = "";

    public string TargetId { get; set; } = "";

    public string RelationshipType { get; set; } = "";

    /// <summary>
    /// Above 0 up to 1; null leaves NAMS's 1. One of 0 or below or above 1, NaN
    /// or an infinity throws <see cref="Errors.ValidationException"/> for the
    /// whole bulk add, before any request.
    /// </summary>
    public double? Confidence { get; set; }

    public Dictionary<string, object?>? Properties { get; set; }

    /// <summary>
    /// The user whose memory both entities must belong to. A blank one throws
    /// <see cref="Errors.ValidationException"/>.
    /// </summary>
    public string? UserId { get; set; }
}

/// <summary>
/// What NAMS did with the relationships of one <c>BulkAddRelationshipsAsync</c>
/// call, with one outcome per relationship sent, in the order sent.
/// </summary>
public class BulkRelationshipsResult
{
    [JsonPropertyName("created")] public int Created { get; set; }

    /// <summary>Relationships that already existed, and that NAMS asserted again.</summary>
    [JsonPropertyName("reasserted")] public int Reasserted { get; set; }

    [JsonPropertyName("failed")] public int Failed { get; set; }
    [JsonPropertyName("results")] public List<BulkRelationshipOutcome> Results { get; set; } = new();
}

/// <summary>
/// What NAMS did with the relationship at <see cref="Index"/> of the list
/// sent. <see cref="Error"/> is set, and <see cref="Id"/> is null, when NAMS
/// did not write it.
/// </summary>
public class BulkRelationshipOutcome
{
    [JsonPropertyName("index")] public int Index { get; set; }
    [JsonPropertyName("id")] public string? Id { get; set; }
    [JsonPropertyName("source_id")] public string SourceId { get; set; } = "";
    [JsonPropertyName("target_id")] public string TargetId { get; set; } = "";
    [JsonPropertyName("relationship_type")] public string? RelationshipType { get; set; }

    /// <summary>The type as the caller wrote it, when NAMS stored the relationship under its fallback type.</summary>
    [JsonPropertyName("predicate")] public string? Predicate { get; set; }

    [JsonPropertyName("confidence")] public double? Confidence { get; set; }

    /// <summary>False when NAMS asserted a relationship that already existed, or did not write it.</summary>
    [JsonPropertyName("created")] public bool Created { get; set; }

    [JsonPropertyName("error")] public string? Error { get; set; }
}

/// <summary>The neighbourhood of a node, from <c>ExpandGraphAsync</c>.</summary>
public class ExpandedGraph
{
    /// <summary>
    /// The new neighbours, nearest first and then most recently updated:
    /// neither the node nor the loaded ids.
    /// </summary>
    [JsonPropertyName("nodes")] public List<ExpandedNode> Nodes { get; set; } = new();

    /// <summary>The relationships among the node, the loaded ids and the new neighbours.</summary>
    [JsonPropertyName("edges")] public List<ExpandedEdge> Edges { get; set; } = new();

    /// <summary>NAMS found more new neighbours than it returned: <see cref="Total"/> is above <see cref="Shown"/>.</summary>
    [JsonPropertyName("truncated")] public bool Truncated { get; set; }

    [JsonPropertyName("total")] public int Total { get; set; }

    /// <summary>The new neighbours that NAMS returned, 200 at most.</summary>
    [JsonPropertyName("shown")] public int Shown { get; set; }
}

/// <summary>A node of any memory label: an Entity, a Message, a ReasoningTrace and so on.</summary>
public class ExpandedNode
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("labels")] public List<string> Labels { get; set; } = new();

    /// <summary>The node's properties as NAMS stores them, with their keys as written.</summary>
    [JsonPropertyName("properties")]
    public IReadOnlyDictionary<string, JsonElement> Properties { get; set; } = new Dictionary<string, JsonElement>();
}

/// <summary>A relationship of an <see cref="ExpandedGraph"/>. Its id is the same in every expansion.</summary>
public class ExpandedEdge
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("source_id")] public string SourceId { get; set; } = "";
    [JsonPropertyName("target_id")] public string TargetId { get; set; } = "";
    [JsonPropertyName("type")] public string Type { get; set; } = "";
    [JsonPropertyName("legacy_type")] public string? LegacyType { get; set; }
    [JsonPropertyName("confidence")] public double Confidence { get; set; }
    [JsonPropertyName("method")] public string? Method { get; set; }

    /// <summary>The type as the caller wrote it, when NAMS stored the relationship under its fallback type.</summary>
    [JsonPropertyName("predicate")] public string? Predicate { get; set; }

    /// <summary>The messages that the relationship was extracted from.</summary>
    [JsonPropertyName("source_message_count")] public int SourceMessageCount { get; set; }
}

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
    /// the graph may have more: narrow it by type or time to see the rest. Null
    /// on the bridge transport.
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

/// <summary>One page of <c>ListEntitiesAsync</c>.</summary>
public class EntityPage
{
    [JsonPropertyName("entities")] public List<Entity> Entities { get; set; } = new();

    /// <summary>
    /// Pass as <c>cursor</c> to read the next page; null when there are no more,
    /// and on the bridge transport. NAMS sets it whenever the page is full, so the
    /// page after a full last one is empty.
    /// </summary>
    [JsonPropertyName("next_cursor")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? NextCursor { get => _nextCursor; set => _nextCursor = string.IsNullOrEmpty(value) ? null : value; }

    private string? _nextCursor;
}
