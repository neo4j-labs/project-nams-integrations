using System.Globalization;
using System.Text.Json;
using System.Text.Json.Serialization;
using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Neo4j.Nams.ShortTerm;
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
    /// <param name="properties">
    /// The entity's typed property values, sent with their keys as written; the
    /// active ontology's required properties must be there. REST only.
    /// </param>
    /// <param name="userId">
    /// The user whose memory the entity belongs to; the name resolves only
    /// against that user's entities. Null shares the entity, and it resolves
    /// only against shared ones. REST only.
    /// </param>
    public async Task<Entity> AddEntityAsync(string name, string entityType, string? description = null,
        IReadOnlyDictionary<string, string>? properties = null, string? userId = null, CancellationToken ct = default)
    {
        var result = (await _transport.RequestAsync<AddedEntity>("add_entity", new()
        {
            ["name"] = name,
            ["entity_type"] = entityType,
            ["type"] = entityType,
            ["description"] = description,
            ["properties"] = properties,
            ["user_id"] = User.Param("AddEntityAsync", userId),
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
            entity = await GetEntityAsync(resolution.MergedInto, userId, ct);
        }
        catch (NotFoundException)
        {
            entity = new Entity { Id = resolution.MergedInto, Name = name, Type = entityType, UserId = userId };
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

    /// <param name="type">
    /// Keeps the matches of this type. REST only: on the bridge it throws
    /// <see cref="NotSupportedException"/>, before any request.
    /// </param>
    /// <param name="userId">
    /// Only this user's memory, by exact match: shared entities are left out.
    /// Null for every user's memory and the shared one. REST only: on the
    /// bridge a user throws <see cref="NotSupportedException"/>, and a blank
    /// one throws <see cref="ValidationException"/>, before any request.
    /// </param>
    public async Task<List<Entity>> SearchEntitiesAsync(string query, int limit = 10, string? type = null, string? userId = null,
        CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<Entity>>("search_entities", new()
        {
            ["query"] = query,
            ["limit"] = limit,
            ["type"] = type,
            ["user_id"] = User.Param("SearchEntitiesAsync", userId),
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
    /// <param name="type">
    /// Keeps the matches of this type. REST only: on the bridge it throws
    /// <see cref="NotSupportedException"/>, before any request.
    /// </param>
    /// <param name="userId">
    /// Only this user's memory, by exact match: shared entities are left out.
    /// Null for every user's memory and the shared one. REST only: on the
    /// bridge a user throws <see cref="NotSupportedException"/>, and a blank
    /// one throws <see cref="ValidationException"/>, before any request.
    /// </param>
    public async Task<Entity?> GetEntityByNameAsync(string name, string? type = null, string? userId = null, CancellationToken ct = default)
    {
        return await _transport.RequestAsync<Entity>("get_entity_by_name", new()
        {
            ["name"] = name,
            ["type"] = type,
            ["user_id"] = User.Param("GetEntityByNameAsync", userId),
        }, ct);
    }

    /// <summary>
    /// The entities that relationships between entities reach from
    /// <paramref name="entityId"/>, in both directions, up to
    /// <paramref name="depth"/> hops. The hosted service returns them nearest
    /// first, each with its <c>Hops</c>, at most <paramref name="limit"/> of
    /// them (50 by default, 200 at most), and sets <c>Truncated</c> when it
    /// reached more. An unknown entity, or one outside the user's memory,
    /// throws NAMS's 404 as a <see cref="NotFoundException"/>.
    /// </summary>
    /// <param name="relationshipType">
    /// Only relationships of this type; NAMS normalizes it as
    /// <c>AddRelationshipAsync</c> does (<c>works at</c> is <c>WORKS_AT</c>).
    /// </param>
    /// <param name="depth">
    /// The hops to walk. The REST transport refuses one outside 1 to 3 with
    /// <see cref="ValidationException"/>, before any request.
    /// </param>
    /// <param name="limit">The most entities to return. REST only.</param>
    /// <param name="userId">Only within this user's memory: shared entities are left out. REST only.</param>
    public async Task<RelatedEntityList> GetRelatedEntitiesAsync(string entityId, string? relationshipType = null, int depth = 1,
        int? limit = null, string? userId = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<JsonElement>("get_related_entities", new()
        {
            ["entity_id"] = entityId,
            ["relationship_type"] = relationshipType,
            ["depth"] = depth,
            ["limit"] = limit,
            ["user_id"] = User.Param("GetRelatedEntitiesAsync", userId),
        }, ct);
        // REST answers with the entities and whether NAMS reached more; the bridge with the entities alone.
        return result.ValueKind switch
        {
            JsonValueKind.Array => new RelatedEntityList { Entities = result.Deserialize<List<RelatedEntity>>()! },
            JsonValueKind.Object => result.Deserialize<RelatedEntityList>()!,
            _ => new RelatedEntityList(),
        };
    }

    /// <param name="confidence">
    /// From above 0 to 1; NAMS takes 1 when it is null. One of 0 or below or
    /// above 1, NaN or an infinity throws <see cref="ValidationException"/>,
    /// before any request. REST only: on the bridge it throws
    /// <see cref="NotSupportedException"/>, before any request.
    /// </param>
    /// <param name="userId">
    /// The user whose memory both entities must belong to. Null: both must
    /// still belong to one user, or both be shared. REST only.
    /// </param>
    public async Task<Relationship> AddRelationshipAsync(string sourceId, string targetId, string relationshipType,
        Dictionary<string, object?>? properties = null, double? confidence = null, string? userId = null,
        CancellationToken ct = default)
    {
        RequireAcceptedConfidence("AddRelationshipAsync", confidence);
        var result = await _transport.RequestAsync<Relationship>("add_relationship", new()
        {
            ["source_id"] = sourceId,
            ["target_id"] = targetId,
            ["relationship_type"] = relationshipType,
            ["confidence"] = confidence,
            ["properties"] = properties,
            ["user_id"] = User.Param("AddRelationshipAsync", userId),
        }, ct);
        return result!;
    }

    /// <summary>
    /// Creates entities in one request, in order: each one is resolved against
    /// those before it, so a duplicate in the list merges. An entity that NAMS
    /// does not write has its <see cref="BulkEntityOutcome.Error"/>, and the
    /// others are written. NAMS takes at most 100 entities per call, and refuses
    /// a longer or empty list with <see cref="BadRequestException"/>. REST only:
    /// the bridge transport throws <see cref="NotSupportedException"/> before any
    /// request.
    /// </summary>
    public async Task<BulkEntitiesResult> BulkAddEntitiesAsync(IEnumerable<NewEntity> entities, CancellationToken ct = default)
    {
        var items = entities.Select(e => (object?)new Dictionary<string, object?>
        {
            ["name"] = e.Name,
            ["type"] = e.Type,
            ["description"] = e.Description,
            ["properties"] = e.Properties,
            ["user_id"] = User.Param("BulkAddEntitiesAsync", e.UserId),
        }).ToList();
        var result = await _transport.RequestAsync<BulkEntitiesResult>("bulk_add_entities", new() { ["entities"] = items }, ct);
        return result ?? new BulkEntitiesResult();
    }

    /// <summary>
    /// Creates relationships in one request. A relationship that NAMS does not
    /// write has its <see cref="BulkRelationshipOutcome.Error"/>, and the others
    /// are written. NAMS takes at most 100 relationships per call, and refuses a
    /// longer or empty list with <see cref="BadRequestException"/>. A confidence
    /// that <see cref="AddRelationshipAsync"/> refuses throws
    /// <see cref="ValidationException"/> for the whole call, before any request.
    /// REST only: the bridge transport throws <see cref="NotSupportedException"/>
    /// before any request.
    /// </summary>
    public async Task<BulkRelationshipsResult> BulkAddRelationshipsAsync(IEnumerable<NewRelationship> relationships,
        CancellationToken ct = default)
    {
        var items = relationships.Select(r => (object?)new Dictionary<string, object?>
        {
            ["source_id"] = r.SourceId,
            ["target_id"] = r.TargetId,
            ["relationship_type"] = r.RelationshipType,
            ["confidence"] = RequireAcceptedConfidence("BulkAddRelationshipsAsync", r.Confidence),
            ["properties"] = r.Properties,
            ["user_id"] = User.Param("BulkAddRelationshipsAsync", r.UserId),
        }).ToList();
        var result = await _transport.RequestAsync<BulkRelationshipsResult>("bulk_add_relationships",
            new() { ["relationships"] = items }, ct);
        return result ?? new BulkRelationshipsResult();
    }

    // NAMS refuses a confidence of 0 or below or above 1. NaN and an infinity,
    // which JSON cannot carry, fall outside the range too.
    private static double? RequireAcceptedConfidence(string method, double? confidence)
    {
        if (confidence is { } c && !(c > 0 && c <= 1))
            throw new ValidationException($"{method}: confidence must be above 0 and at most 1");
        return confidence;
    }

    /// <summary>
    /// The neighbourhood of a node of any memory label: its new neighbours, and
    /// the relationships among them, the node and <paramref name="loadedIds"/>.
    /// NAMS returns 200 new neighbours at most, and takes 1000
    /// <paramref name="loadedIds"/> at most. REST only: the bridge transport
    /// throws <see cref="NotSupportedException"/> before any request.
    /// </summary>
    /// <param name="loadedIds">The ids already shown, so that only what is new is read.</param>
    /// <param name="depth">
    /// The hops to walk, 1 to 3; null leaves NAMS's 1. Another throws
    /// <see cref="ValidationException"/>, before any request.
    /// </param>
    /// <param name="userId">Only this user's memory.</param>
    public async Task<ExpandedGraph> ExpandGraphAsync(string nodeId, IEnumerable<string>? loadedIds = null, int? depth = null,
        string? userId = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ExpandedGraph>("expand_graph", new()
        {
            ["node_id"] = nodeId,
            ["loaded_ids"] = (loadedIds ?? []).ToList(),
            ["depth"] = depth,
            ["user_id"] = User.Param("ExpandGraphAsync", userId),
        }, ct);
        return result ?? new ExpandedGraph();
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
    /// One page of entities, most recently updated first unless <paramref name="sort"/>
    /// and <paramref name="order"/> say otherwise, leaving out those merged into
    /// another. NAMS returns at most <paramref name="limit"/> of them (50 by
    /// default, 200 at most); pass the page's <see cref="EntityPage.NextCursor"/>
    /// as <paramref name="cursor"/> to read the next one, with the same sort,
    /// order and filters.
    /// </summary>
    /// <param name="userId">
    /// Only this user's memory, by exact match: shared entities are left out.
    /// Null for every user's memory and the shared one. REST only: on the
    /// bridge a user throws <see cref="NotSupportedException"/>, and a blank
    /// one throws <see cref="ValidationException"/>, before any request.
    /// </param>
    /// <param name="sort">NAMS's default is <see cref="EntitySort.UpdatedAt"/>. REST only.</param>
    /// <param name="order">NAMS's default is <see cref="SortOrder.Desc"/>. REST only.</param>
    /// <param name="cursor">REST only.</param>
    /// <param name="from">Only the entities created at or after this time, sent in UTC. REST only.</param>
    /// <param name="to">Only the entities created at or before this time, sent in UTC. REST only.</param>
    public async Task<EntityPage> ListEntitiesAsync(string? type = null, int? limit = null, string? userId = null,
        EntitySort? sort = null, SortOrder? order = null, string? cursor = null, DateTimeOffset? from = null,
        DateTimeOffset? to = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<JsonElement>("list_entities", new()
        {
            ["type"] = type,
            ["limit"] = limit,
            ["user_id"] = User.Param("ListEntitiesAsync", userId),
            ["sort"] = sort?.ToWireString(),
            ["order"] = order?.ToWireString(),
            ["cursor"] = cursor,
            ["from"] = TimeParam(from),
            ["to"] = TimeParam(to),
        }, ct);
        // REST answers with the page and its cursor; the bridge with the entities alone.
        return result.ValueKind switch
        {
            JsonValueKind.Array => new EntityPage { Entities = result.Deserialize<List<Entity>>()! },
            JsonValueKind.Object => result.Deserialize<EntityPage>()!,
            _ => new EntityPage(),
        };
    }

    /// <summary>A time bound as RFC 3339 in UTC, which NAMS reads with Cypher <c>datetime()</c>.</summary>
    private static string? TimeParam(DateTimeOffset? value) =>
        value?.UtcDateTime.ToString("yyyy-MM-dd'T'HH:mm:ss.FFFFFFF'Z'", CultureInfo.InvariantCulture);

    /// <param name="userId">Only within this user's memory: an entity outside it is not found. REST only.</param>
    public async Task<Entity> GetEntityAsync(string entityId, string? userId = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Entity>("get_entity", new()
        {
            ["entity_id"] = entityId,
            ["user_id"] = User.Param("GetEntityAsync", userId),
        }, ct);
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

    /// <param name="userId">
    /// Only within this user's memory: an entity outside it has no history, and
    /// only that user's conversations are read. REST only.
    /// </param>
    public async Task<EntityHistory> GetEntityHistoryAsync(string entityId, string? userId = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<EntityHistory>("get_entity_history", new()
        {
            ["entity_id"] = entityId,
            ["user_id"] = User.Param("GetEntityHistoryAsync", userId),
        }, ct);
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
    /// nodes (250 by default, 1000 at most), the most recently updated;
    /// <see cref="EntityGraph.Truncated"/> tells that there may be more.
    /// </summary>
    /// <param name="limit">REST only: on the bridge it throws <see cref="NotSupportedException"/>, before any request.</param>
    /// <param name="userId">Only this user's entities and the relationships among them. REST only.</param>
    /// <param name="type">
    /// Only the entities of this type, which NAMS compares without regard to case; <c>__other__</c>
    /// keeps those whose type the active ontology does not declare. REST only.
    /// </param>
    /// <param name="from">Only the entities created at or after this time, sent in UTC. REST only.</param>
    /// <param name="to">Only the entities created at or before this time, sent in UTC. REST only.</param>
    public async Task<EntityGraph> GetEntityGraphAsync(int? limit = null, string? userId = null, string? type = null,
        DateTimeOffset? from = null, DateTimeOffset? to = null, CancellationToken ct = default)
    {
        var parameters = new Dictionary<string, object?>
        {
            ["limit"] = limit,
            ["user_id"] = User.Param("GetEntityGraphAsync", userId),
            ["type"] = type,
            ["from"] = TimeParam(from),
            ["to"] = TimeParam(to),
        };
        var result = await _transport.RequestAsync<EntityGraph>("get_entity_graph", parameters, ct);
        return result ?? new EntityGraph();
    }

    /// <summary>
    /// The number of entities, leaving out those merged into another. REST only:
    /// on the bridge it throws <see cref="NotSupportedException"/>, before any request.
    /// </summary>
    /// <param name="userId">Only this user's entities.</param>
    public async Task<long> CountEntitiesAsync(string? userId = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<JsonElement>("count_entities", new()
        {
            ["user_id"] = User.Param("CountEntitiesAsync", userId),
        }, ct);
        return result.GetProperty("count").GetInt64();
    }
}
