using System.Text.Json;
using System.Text.Json.Serialization;
using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.LongTerm;

/// <summary>Long-term (entity / preference / fact / graph) memory operations.</summary>
public class LongTermMemory
{
    private readonly ITransport _transport;

    internal LongTermMemory(ITransport transport) { _transport = transport; }

    // ---- Silver tier (bridge) -------------------------------------------

    /// <summary>Create an entity. When NAMS merges the name onto an existing entity, return that
    /// entity, read with <see cref="GetEntityAsync"/>, with <see cref="Entity.Resolution"/> set; when
    /// that entity is gone, the name and type sent, under its id.</summary>
    public async Task<Entity> AddEntityAsync(string name, string entityType, string? description = null, CancellationToken ct = default)
    {
        var result = (await _transport.RequestAsync<AddedEntity>("add_entity", new()
        {
            ["name"] = name,
            ["entity_type"] = entityType,
            ["type"] = entityType,
            ["description"] = description
        }, ct))!;
        if (result.Outcome != "merged") return result;

        var resolution = new EntityResolution
        {
            Outcome = result.Outcome,
            MergedInto = string.IsNullOrEmpty(result.MergedInto) ? result.Id : result.MergedInto,
            Confidence = result.Confidence,
        };
        Entity entity;
        try
        {
            entity = await GetEntityAsync(resolution.MergedInto, ct);
        }
        catch (NotFoundException)
        {
            entity = new Entity { Id = resolution.MergedInto, Name = name, Type = entityType };
        }
        entity.Resolution = resolution;
        return entity;
    }

    private sealed class AddedEntity : Entity
    {
        [JsonPropertyName("outcome")]
        [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
        public string? Outcome { get; set; }

        [JsonPropertyName("merged_into")]
        [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
        public string? MergedInto { get; set; }
    }

    public async Task<Preference> AddPreferenceAsync(string category, string preference, string? context = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Preference>("add_preference", new()
        {
            ["category"] = category,
            ["preference"] = preference,
            ["context"] = context
        }, ct);
        return result!;
    }

    public async Task<Fact> AddFactAsync(string subject, string predicate, string obj, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Fact>("add_fact", new()
        {
            ["subject"] = subject,
            ["predicate"] = predicate,
            ["obj"] = obj
        }, ct);
        return result!;
    }

    public async Task<List<Entity>> SearchEntitiesAsync(string query, int limit = 10, string? type = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<Entity>>("search_entities", new()
        {
            ["query"] = query,
            ["limit"] = limit,
            ["type"] = type
        }, ct);
        return result ?? new List<Entity>();
    }

    public async Task<List<Preference>> SearchPreferencesAsync(string query, string? category = null, int limit = 10, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<Preference>>("search_preferences", new()
        {
            ["query"] = query,
            ["category"] = category,
            ["limit"] = limit
        }, ct);
        return result ?? new List<Preference>();
    }

    /// <summary>
    /// The entity that best matches <paramref name="name"/>, or null when none does. On REST the match
    /// follows NAMS's resolver: case, punctuation and corporate suffixes are ignored, aliases count, and
    /// one name can match entities of several types.
    /// </summary>
    public async Task<Entity?> GetEntityByNameAsync(string name, CancellationToken ct = default)
    {
        return await _transport.RequestAsync<Entity>("get_entity_by_name", new() { ["name"] = name }, ct);
    }

    public async Task<List<Entity>> GetRelatedEntitiesAsync(string entityId, string? relationshipType = null, int depth = 1, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<Entity>>("get_related_entities", new()
        {
            ["entity_id"] = entityId,
            ["relationship_type"] = relationshipType,
            ["depth"] = depth
        }, ct);
        return result ?? new List<Entity>();
    }

    public async Task<Relationship> AddRelationshipAsync(string sourceId, string targetId, string relationshipType, Dictionary<string, object?>? properties = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Relationship>("add_relationship", new()
        {
            ["source_id"] = sourceId,
            ["target_id"] = targetId,
            ["relationship_type"] = relationshipType,
            ["properties"] = properties
        }, ct);
        return result!;
    }

    /// <summary>
    /// Merges <paramref name="sourceId"/> into <paramref name="targetId"/>, and
    /// returns the entity that remains.
    /// </summary>
    /// <remarks>
    /// On the REST transport this is two requests when
    /// <paramref name="canonicalName"/> is given: the merge, then a PUT that
    /// names the entity that remains. NAMS may resolve the target to its
    /// canonical entity, which is then the entity that remains and gets the
    /// name. When the PUT fails, the merge has happened, and the call throws
    /// the error of the PUT.
    /// </remarks>
    public async Task<Entity> MergeDuplicateEntitiesAsync(string sourceId, string targetId, string? canonicalName = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Entity>("merge_duplicate_entities", new()
        {
            ["source_id"] = sourceId,
            ["target_id"] = targetId,
            ["canonical_name"] = canonicalName
        }, ct);
        return result!;
    }

    // ---- Volume 5 / hosted-native ---------------------------------------

    /// <summary>
    /// Entities, most recently updated first. NAMS returns at most
    /// <paramref name="limit"/> of them (50 by default, 200 at most) and has no
    /// cursor; <see cref="EntityList.Truncated"/> tells that there may be more.
    /// </summary>
    public async Task<EntityList> ListEntitiesAsync(string? type = null, int? limit = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<JsonElement>("list_entities", new()
        {
            ["type"] = type,
            ["limit"] = limit
        }, ct);
        // REST answers with the list and whether it is full; the bridge with the entities alone.
        return result.ValueKind switch
        {
            JsonValueKind.Array => new EntityList { Entities = result.Deserialize<List<Entity>>()! },
            JsonValueKind.Object => result.Deserialize<EntityList>()!,
            _ => new EntityList(),
        };
    }

    public async Task<Entity> GetEntityAsync(string entityId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Entity>("get_entity", new() { ["entity_id"] = entityId }, ct);
        return result!;
    }

    /// <summary>Updates an entity's name and/or description, and returns it as it is after the update.</summary>
    public async Task<Entity> UpdateEntityAsync(string entityId, string? name = null, string? description = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Entity>("update_entity", new()
        {
            ["entity_id"] = entityId,
            ["name"] = name,
            ["description"] = description
        }, ct);
        return result!;
    }

    public async Task DeleteEntityAsync(string entityId, CancellationToken ct = default)
    {
        await _transport.RequestAsync("delete_entity", new() { ["entity_id"] = entityId }, ct);
    }

    public async Task<EntityFeedbackResult> SetEntityFeedbackAsync(string entityId, double userScore, bool confirmed, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<EntityFeedbackResult>("set_entity_feedback", new()
        {
            ["entity_id"] = entityId,
            ["user_score"] = userScore,
            ["confirmed"] = confirmed
        }, ct);
        return result!;
    }

    public async Task<EntityHistory> GetEntityHistoryAsync(string entityId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<EntityHistory>("get_entity_history", new() { ["entity_id"] = entityId }, ct);
        return result ?? new EntityHistory { EntityId = entityId };
    }

    public async Task<EntityMergeResult> MergeEntitiesAsync(string sourceId, string targetId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<EntityMergeResult>("merge_entities", new()
        {
            ["source_id"] = sourceId,
            ["target_id"] = targetId
        }, ct);
        return result!;
    }

    /// <summary>
    /// The entities and their edges. NAMS returns at most <paramref name="limit"/>
    /// nodes (250 by default, 1000 at most); <see cref="EntityGraph.Truncated"/>
    /// tells that there may be more.
    /// </summary>
    public async Task<EntityGraph> GetEntityGraphAsync(int? limit = null, CancellationToken ct = default)
    {
        var parameters = limit == null ? null : new Dictionary<string, object?> { ["limit"] = limit };
        var result = await _transport.RequestAsync<EntityGraph>("get_entity_graph", parameters, ct);
        return result ?? new EntityGraph();
    }
}
