using System.Text.Encodings.Web;
using System.Text.Json;

namespace Neo4j.Nams.Transport;

/// <summary>
/// Pairs of an SDK name and a NAMS name. A request sends each SDK param under
/// its NAMS name, and a result reads each NAMS field into its SDK name, the
/// JSON name of the SDK model. A <see cref="Nest"/> value maps an object, or
/// each object of a list, by its own fields. A <see cref="JsonText"/> value
/// sends a param as its JSON text.
/// </summary>
internal sealed class FieldMap : Dictionary<string, object>
{
    public FieldMap() { }

    public FieldMap(params FieldMap[] maps)
    {
        foreach (var map in maps)
            foreach (var kv in map)
                this[kv.Key] = kv.Value;
    }
}

internal sealed record Nest(string Name, FieldMap Fields);

/// <summary>
/// A NAMS field that holds JSON as a string. A string param is sent as it is,
/// and any other value as its JSON text.
/// </summary>
internal sealed record JsonText(string Name);

/// <summary>
/// The REST route of each bridge method: how its params become the NAMS
/// request, and how the NAMS reply becomes the value the SDK model reads.
/// Field names are written as the pinned spec spells them, and NAMS mixes
/// camelCase and snake_case (<c>next_cursor</c>, <c>refresh_token</c>). Values
/// are copied as they are, so user data (metadata, Cypher params and rows,
/// tool-call arguments) keeps its keys.
/// </summary>
internal static class RestRoutes
{
    /// <param name="Path">Path below <c>/v1</c>, with the placeholders the spec names.</param>
    /// <param name="PathParams">The SDK param that fills each placeholder.</param>
    /// <param name="Body">Null for a route that sends no body.</param>
    /// <param name="Result">Builds the value the SDK model reads; null keeps the NAMS body as it is.</param>
    /// <param name="MinTimeout">The shortest timeout of the request; a longer client timeout wins.</param>
    /// <param name="Unscoped">The route of a call that sends none of the path params.</param>
    /// <param name="FollowedBy">
    /// The method and params of the request that follows this one, from the
    /// call's params and this request's result, or null for none. The call
    /// returns the result of the last request, and fails with the error of the
    /// first that fails.
    /// </param>
    /// <param name="Required">
    /// The params that NAMS requires and the SDK method takes as optional: a
    /// call without one, or with it empty, is refused before any request.
    /// </param>
    /// <param name="NotFoundIsNull">A 404 answers the call with null: NAMS's not found is the method's no result.</param>
    /// <param name="Binary">The reply is a file: the call returns its bytes.</param>
    /// <param name="AccountLevel">The route acts on the account, so it never sends the client's workspace.</param>
    /// <param name="Invalid">
    /// Names what NAMS requires of the params beyond <paramref name="Required"/>,
    /// or returns null when they have it; a call that it names is refused before
    /// any request.
    /// </param>
    internal sealed record Route(string HttpMethod, string Path,
        FieldMap? PathParams = null, FieldMap? Query = null, FieldMap? Body = null,
        Func<object?, IReadOnlyDictionary<string, object?>, object?>? Result = null,
        TimeSpan? MinTimeout = null, Route? Unscoped = null,
        Func<IReadOnlyDictionary<string, object?>, object?, (string Method, Dictionary<string, object?> Params)?>? FollowedBy = null,
        string[]? Required = null,
        bool NotFoundIsNull = false,
        bool Binary = false,
        bool AccountLevel = false,
        Func<IReadOnlyDictionary<string, object?>, string?>? Invalid = null)
    {
        /// <summary>The first required param that <paramref name="args"/> leave absent or empty, or null.</summary>
        internal string? MissingParam(IReadOnlyDictionary<string, object?> args) =>
            (Required ?? Array.Empty<string>()).FirstOrDefault(param =>
                !args.TryGetValue(param, out var v) || v == null || (v is string s && s.Length == 0));

        /// <summary>The route that serves <paramref name="args"/>: the unscoped one when they fill no path param.</summary>
        internal Route Scoped(IReadOnlyDictionary<string, object?> args)
        {
            if (Unscoped == null) return this;
            var fills = (PathParams ?? new FieldMap()).Keys.Any(param =>
                args.TryGetValue(param, out var v) && v != null && !(v is string s && s.Length == 0));
            return fills ? this : Unscoped;
        }
    }

    internal static readonly Route Noop = new("NOOP", "");
    internal static readonly Route Unsupported = new("UNSUPPORTED", "");

    private static readonly JsonSerializerOptions JsonTextOptions = new()
    {
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
    };

    private static (string Name, FieldMap? Nested) Entry(object to) => to switch
    {
        Nest nest => (nest.Name, nest.Fields),
        JsonText text => (text.Name, null),
        _ => ((string)to, null),
    };

    private static object? EachObject(object? value, Func<IReadOnlyDictionary<string, object?>, object?> mapOne) =>
        value switch
        {
            IReadOnlyDictionary<string, object?> one => mapOne(one),
            List<object?> list => list.Select(item => item is IReadOnlyDictionary<string, object?> m ? mapOne(m) : item).ToList(),
            _ => value,
        };

    /// <summary>The NAMS fields for <paramref name="parameters"/>; an absent or null param is left out.</summary>
    internal static Dictionary<string, object?> Send(IReadOnlyDictionary<string, object?> parameters, FieldMap fields)
    {
        var body = new Dictionary<string, object?>();
        foreach (var (sdk, to) in fields)
        {
            if (!parameters.TryGetValue(sdk, out var value) || value == null) continue;
            var (name, nested) = Entry(to);
            if (to is JsonText)
                value = value as string ?? JsonSerializer.Serialize(value, JsonTextOptions);
            body[name] = nested == null ? value : EachObject(value, item => Send(item, nested));
        }
        return body;
    }

    /// <summary>The SDK fields read from a NAMS object; a field NAMS left out is left out.</summary>
    internal static Dictionary<string, object?> Read(IReadOnlyDictionary<string, object?> raw, FieldMap fields)
    {
        var result = new Dictionary<string, object?>();
        foreach (var (sdk, to) in fields)
        {
            var (name, nested) = Entry(to);
            if (!raw.TryGetValue(name, out var value)) continue;
            result[sdk] = nested == null ? value : EachObject(value, item => Read(item, nested));
        }
        return result;
    }

    /// <summary>Reads a NAMS object by <paramref name="fields"/>.</summary>
    private static Func<object?, IReadOnlyDictionary<string, object?>, object?> ReadObject(FieldMap fields) =>
        (raw, _) => raw is IReadOnlyDictionary<string, object?> m ? Read(m, fields) : raw;

    /// <summary>Reads the object under <paramref name="key"/> of a NAMS envelope by <paramref name="fields"/>.</summary>
    private static Func<object?, IReadOnlyDictionary<string, object?>, object?> ObjectOf(string key, FieldMap fields) =>
        (raw, _) => raw is IReadOnlyDictionary<string, object?> m && m.TryGetValue(key, out var item)
            && item is IReadOnlyDictionary<string, object?> one
            ? Read(one, fields)
            : new Dictionary<string, object?>();

    // NAMS has no name in a merge. The entity it returns is the one that
    // remains, which may not be the target: the PUT names that one.
    private static (string, Dictionary<string, object?>)? NameTheEntityThatRemains(
        IReadOnlyDictionary<string, object?> parameters, object? entity)
    {
        if (!parameters.TryGetValue("canonical_name", out var name) || name == null) return null;
        var id = entity is IReadOnlyDictionary<string, object?> e && e.TryGetValue("id", out var v) ? v : null;
        return ("update_entity", new() { ["entity_id"] = id, ["name"] = name });
    }

    /// <summary>Reads the list under <paramref name="key"/> of a NAMS envelope, each item by <paramref name="fields"/>.</summary>
    private static Func<object?, IReadOnlyDictionary<string, object?>, object?> ListOf(string key, FieldMap fields) =>
        (raw, _) => raw is IReadOnlyDictionary<string, object?> m && m.TryGetValue(key, out var items) && items is List<object?> list
            ? EachObject(list, item => Read(item, fields))
            : new List<object?>();

    /// <summary>A parsed JSON value as dictionaries, lists and primitives.</summary>
    internal static object? FromJson(JsonElement el)
    {
        switch (el.ValueKind)
        {
            case JsonValueKind.Object:
            {
                var dict = new Dictionary<string, object?>();
                foreach (var p in el.EnumerateObject())
                    dict[p.Name] = FromJson(p.Value);
                return dict;
            }
            case JsonValueKind.Array:
                return el.EnumerateArray().Select(FromJson).ToList();
            case JsonValueKind.String: return el.GetString();
            case JsonValueKind.Number:
                if (el.TryGetInt64(out var l)) return l;
                if (el.TryGetDouble(out var d)) return d;
                return el.GetRawText();
            case JsonValueKind.True: return true;
            case JsonValueKind.False: return false;
            default: return null;
        }
    }

    // ---- Results ------------------------------------------------------------

    private static readonly FieldMap SkillScope = new()
    {
        ["type"] = "type",
        ["user_id"] = "userId",
        ["conversation_ids"] = "conversationIds",
        ["trace_ids"] = "traceIds",
        ["entity_id"] = "entityId",
        ["ontology_class"] = "ontologyClass",
        ["from"] = "from",
        ["to"] = "to",
        ["focus_entity_ids"] = "focusEntityIds",
    };

    private static readonly FieldMap Message = new()
    {
        ["id"] = "id",
        ["conversation_id"] = "conversationId",
        ["role"] = "role",
        ["content"] = "content",
        ["metadata"] = "metadata",
        ["timestamp"] = "createdAt",
    };

    private static readonly FieldMap Conversation = new()
    {
        ["id"] = "id",
        ["user_id"] = "userId",
        ["workspace_id"] = "workspaceId",
        ["title"] = "title",
        ["metadata"] = "metadata",
        ["created_at"] = "createdAt",
        ["updated_at"] = "updatedAt",
    };

    private static readonly FieldMap Session = new()
    {
        ["session_id"] = "id",
        ["message_count"] = "messageCount",
        ["created_at"] = "createdAt",
        ["updated_at"] = "updatedAt",
    };

    // NAMS sends no window; it names the source messages instead.
    private static readonly FieldMap Observation = new()
    {
        ["id"] = "id",
        ["conversation_id"] = "conversationId",
        ["content"] = "content",
        ["source_msg_ids"] = "sourceMsgIds",
        ["created_at"] = "createdAt",
    };

    private static readonly FieldMap MessageExtraction = new()
    {
        ["id"] = "id",
        ["role"] = "role",
        ["status"] = "status",
        ["last_run_at"] = "lastRunAt",
        ["attempts"] = "attempts",
        ["error"] = "error",
    };

    private static readonly FieldMap PurgeCounts = new()
    {
        ["entities"] = "entities",
        ["relationships"] = "relationships",
        ["aliases"] = "aliases",
    };

    private static readonly FieldMap Reflection = new()
    {
        ["id"] = "id",
        ["conversation_id"] = "conversationId",
        ["content"] = "content",
        ["source_obs_ids"] = "sourceObsIds",
        ["superseded_by_id"] = "supersededById",
        ["created_at"] = "createdAt",
    };

    private static readonly FieldMap RelationshipRef = new()
    {
        ["id"] = "id",
        ["type"] = "relationshipType",
        ["direction"] = "direction",
        ["target_id"] = "targetId",
        ["target_name"] = "targetName",
    };

    private static readonly FieldMap Entity = new()
    {
        ["id"] = "id",
        ["name"] = "name",
        ["type"] = "type",
        ["description"] = "description",
        ["confidence"] = "confidence",
        ["source_stage"] = "sourceStage",
        ["created_at"] = "createdAt",
        ["updated_at"] = "updatedAt",
        ["relationships"] = new Nest("relationships", RelationshipRef),
    };

    private static readonly FieldMap Mention = new()
    {
        ["conversation_id"] = "conversationId",
        ["message_id"] = "messageId",
        ["content"] = "content",
        ["timestamp"] = "createdAt",
    };

    private static readonly FieldMap Relationship = new()
    {
        ["id"] = "id",
        ["source_id"] = "sourceId",
        ["target_id"] = "targetId",
        ["relationship_type"] = "relationshipType",
        ["predicate"] = "predicate",
        ["confidence"] = "confidence",
        ["created"] = "created",
    };

    private static readonly FieldMap NamedEntity = new() { ["id"] = "id", ["name"] = "name", ["type"] = "type" };

    private static readonly FieldMap GraphEdge = new()
    {
        ["id"] = "id",
        ["source"] = "sourceId",
        ["target"] = "targetId",
        ["type"] = "type",
    };

    private static readonly FieldMap Step = new()
    {
        ["id"] = "id",
        ["conversation_id"] = "conversationId",
        ["reasoning"] = "reasoning",
        ["action_taken"] = "actionTaken",
        ["result"] = "result",
        ["created_at"] = "createdAt",
    };

    private static readonly FieldMap ToolCall = new()
    {
        ["id"] = "id",
        ["tool_name"] = "toolName",
        ["input"] = "input",
        ["output"] = "output",
        ["status"] = "status",
        ["duration_ms"] = "durationMs",
        ["error"] = "error",
        ["created_at"] = "createdAt",
    };

    private static readonly FieldMap ToolStats = new()
    {
        ["name"] = "name",
        ["total_calls"] = "totalCalls",
        ["successful_calls"] = "successfulCalls",
        ["failed_calls"] = "failedCalls",
        ["success_rate"] = "successRate",
        ["avg_duration_ms"] = "avgDurationMs",
        ["last_used_at"] = "lastUsedAt",
    };

    /// <summary>A trace as the bridge names its fields: NAMS's conversation is the bridge's session.</summary>
    private static readonly FieldMap Trace = new()
    {
        ["id"] = "id",
        ["session_id"] = "conversationId",
        ["user_id"] = "userId",
        ["task"] = "task",
        ["outcome"] = "outcome",
        ["success"] = "success",
        ["error_kind"] = "errorKind",
        ["metrics"] = "metrics",
        ["metadata"] = "metadata",
        ["score"] = "score",
        ["started_at"] = "startedAt",
        ["completed_at"] = "completedAt",
        ["updated_at"] = "updatedAt",
    };

    /// <summary>A trace's step as the bridge names its fields.</summary>
    private static readonly FieldMap TraceStep = new()
    {
        ["id"] = "id",
        ["trace_id"] = "traceId",
        ["session_id"] = "conversationId",
        ["step_number"] = "stepNumber",
        ["thought"] = "reasoning",
        ["action"] = "actionTaken",
        ["observation"] = "result",
        ["metadata"] = "metadata",
        ["created_at"] = "createdAt",
        ["tool_calls"] = new Nest("toolCalls", ToolCall),
    };

    private static readonly FieldMap TraceWithSteps = new(Trace, new FieldMap { ["steps"] = new Nest("steps", TraceStep) });

    private static readonly FieldMap ApiKey = new()
    {
        ["id"] = "id",
        ["label"] = "label",
        ["category"] = "category",
        ["scopes"] = "scopes",
        ["workspace_id"] = "workspaceId",
        ["created_at"] = "createdAt",
        ["expires_at"] = "expiresAt",
        ["revoked_at"] = "revokedAt",
        ["key"] = "key",
    };

    /// <summary>Reads a NAMS API key, whose scopes NAMS sends as one comma-separated string.</summary>
    private static object? ApiKeyResult(object? raw, IReadOnlyDictionary<string, object?> _)
    {
        if (raw is not IReadOnlyDictionary<string, object?> m) return raw;
        var key = Read(m, ApiKey);
        if (key.TryGetValue("scopes", out var scopes) && scopes is string list)
            key["scopes"] = list.Split(',', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries)
                .Cast<object?>().ToList();
        return key;
    }

    private static object? ApiKeyList(object? raw, IReadOnlyDictionary<string, object?> parameters) =>
        raw is IReadOnlyDictionary<string, object?> m && m.TryGetValue("keys", out var items) && items is List<object?> list
            ? list.Select(item => ApiKeyResult(item, parameters)).ToList()
            : new List<object?>();

    /// <summary>
    /// Whether NAMS may have cut a list off: it returns at most <c>limit</c>
    /// items, or <paramref name="namsDefault"/> when no limit is sent, so a
    /// full list may have more.
    /// </summary>
    private static bool Filled(List<object?> items, IReadOnlyDictionary<string, object?> p, int namsDefault) =>
        items.Count >= (p.GetValueOrDefault("limit") is int limit ? limit : namsDefault);

    /// <summary>
    /// A page of messages as a conversation. The service lists newest first;
    /// the bridge contract is insertion order.
    /// </summary>
    private static object? ConversationMessages(object? raw, IReadOnlyDictionary<string, object?> p)
    {
        var messages = (List<object?>)ListOf("messages", Message)(raw, p)!;
        var truncated = Filled(messages, p, 50);
        messages.Reverse();
        return new Dictionary<string, object?>
        {
            ["id"] = p.GetValueOrDefault("session_id"),
            ["session_id"] = p.GetValueOrDefault("session_id"),
            ["messages"] = messages,
            ["truncated"] = truncated,
        };
    }

    private static object? ConversationPage(object? raw, IReadOnlyDictionary<string, object?> p) =>
        new Dictionary<string, object?>
        {
            ["conversations"] = ListOf("conversations", Conversation)(raw, p),
            ["next_cursor"] = raw is IReadOnlyDictionary<string, object?> m ? m.GetValueOrDefault("next_cursor") : null,
        };

    private static object? EntityList(object? raw, IReadOnlyDictionary<string, object?> p)
    {
        var entities = (List<object?>)ListOf("entities", Entity)(raw, p)!;
        return new Dictionary<string, object?> { ["entities"] = entities, ["truncated"] = Filled(entities, p, 50) };
    }

    /// <summary>The first of NAMS's matches, which come best first, or null when there is none.</summary>
    private static object? BestMatch(object? raw, IReadOnlyDictionary<string, object?> p) =>
        ((List<object?>)ListOf("entities", Entity)(raw, p)!).FirstOrDefault();

    private static object? EntityGraph(object? raw, IReadOnlyDictionary<string, object?> p)
    {
        var nodes = (List<object?>)ListOf("nodes", NamedEntity)(raw, p)!;
        return new Dictionary<string, object?>
        {
            ["nodes"] = nodes,
            ["edges"] = ListOf("edges", GraphEdge)(raw, p),
            ["truncated"] = Filled(nodes, p, 250),
        };
    }

    /// <summary>
    /// Reads the search results and keeps those scored at or above the threshold param. NAMS takes no
    /// threshold, and a result without a score, such as a text match, is kept.
    /// </summary>
    private static object? MessagesAtOrAboveThreshold(object? raw, IReadOnlyDictionary<string, object?> p)
    {
        if (p.GetValueOrDefault("threshold") is double threshold
            && raw is IReadOnlyDictionary<string, object?> m
            && m.TryGetValue("messages", out var items) && items is List<object?> list)
            raw = new Dictionary<string, object?> { ["messages"] = list.Where(item => !ScoredBelow(item, threshold)).ToList() };
        return ListOf("messages", Message)(raw, p);
    }

    private static bool ScoredBelow(object? message, double threshold) =>
        message is IReadOnlyDictionary<string, object?> m
        && m.GetValueOrDefault("score") is long or double
        && Convert.ToDouble(m["score"]) < threshold;

    private static readonly FieldMap Workspace = new()
    {
        ["id"] = "id",
        ["name"] = "name",
        ["status"] = "status",
        ["status_message"] = "statusMessage",
        ["role"] = "role",
        ["db_mode"] = "dbMode",
        ["plan"] = "plan",
        ["created_at"] = "createdAt",
        ["managed_db_inactivity_days"] = "managedDbInactivityDays",
    };

    private static readonly FieldMap Provision = new()
    {
        ["status"] = "status", ["adopted"] = "adopted", ["retry"] = "retry", ["message"] = "message",
    };

    private static readonly FieldMap Archive = new()
    {
        ["id"] = "id",
        ["created_at"] = "createdAt",
        ["expires_at"] = "expiresAt",
        ["nodes"] = "nodes",
        ["relationships"] = "relationships",
    };

    private static readonly FieldMap Member = new()
    {
        ["id"] = "id", ["email"] = "email", ["name"] = "name", ["role"] = "role", ["joined_at"] = "joinedAt",
    };

    private static readonly FieldMap Invitation = new()
    {
        ["id"] = "id",
        ["workspace_id"] = "workspaceId",
        ["workspace_name"] = "workspaceName",
        ["email"] = "email",
        ["invitee_user_id"] = "inviteeUserId",
        ["role"] = "role",
        ["status"] = "status",
        ["invited_by"] = "invitedBy",
        ["invited_by_name"] = "invitedByName",
        ["created_at"] = "createdAt",
        ["expires_at"] = "expiresAt",
    };

    private static readonly FieldMap Connection = new()
    {
        ["uri"] = "uri",
        ["database"] = "database",
        ["username"] = "username",
        ["password"] = "password",
        ["expires_at"] = "expiresAt",
    };

    private static readonly FieldMap DatabaseConfig = new()
    {
        ["mode"] = "mode",
        ["connection"] = new Nest("connection", Connection),
        ["connections"] = new Nest("connections", new() { ["rw"] = new Nest("rw", Connection), ["ro"] = new Nest("ro", Connection) }),
    };

    private static readonly FieldMap ConnectionInput = new()
    {
        ["uri"] = "uri", ["username"] = "username", ["password"] = "password", ["database"] = "database",
    };

    private static readonly FieldMap ResolutionConfig = new()
    {
        ["enabled"] = "enabled",
        ["auto_merge_threshold"] = "auto_merge_threshold",
        ["review_threshold"] = "review_threshold",
        ["embedding_weight"] = "embedding_weight",
        ["fuzzy_weight"] = "fuzzy_weight",
        ["fuzzy_min_score"] = "fuzzy_min_score",
        ["semantic_min_score"] = "semantic_min_score",
        ["top_k"] = "top_k",
        ["type_strict"] = "type_strict",
    };

    private static readonly FieldMap RelationsConfigInput = new()
    {
        ["enabled"] = "enabled",
        ["allowed_types"] = "allowed_types",
        ["fallback_type"] = "fallback_type",
        ["min_confidence"] = "min_confidence",
        ["custom_descriptions"] = "custom_descriptions",
    };

    private static readonly FieldMap RelationsConfig = new(RelationsConfigInput, new()
    {
        ["ontology_types"] = "ontology_types",
        ["effective_allowed_types"] = "effective_allowed_types",
    });

    private static bool Given(IReadOnlyDictionary<string, object?> args, string param) =>
        args.TryGetValue(param, out var v) && v != null && !(v is string s && s.Length == 0);

    /// <summary>NAMS invites by exactly one of an email and a user id.</summary>
    private static string? OneInvitee(IReadOnlyDictionary<string, object?> args) =>
        Given(args, "email") ^ Given(args, "user_id") ? null : "exactly one of 'email' and 'user_id'";

    /// <summary>NAMS switches to an external database only with its connection.</summary>
    private static string? ExternalConnection(IReadOnlyDictionary<string, object?> args) =>
        args.TryGetValue("mode", out var mode) && Equals(mode, "external") && !Given(args, "connection")
            ? "'connection' for an external database"
            : null;

    internal static readonly Dictionary<string, Route> Routes = new()
    {
        ["setup"] = Noop,
        ["teardown"] = Noop,
        // NAMS starts delete batches for 30 s and answers within its 55 s deadline.
        ["clear_all_data"] = new("DELETE", "/memory/all",
            Result: ReadObject(new() { ["status"] = "status" }), MinTimeout: TimeSpan.FromSeconds(60)),

        // Short-term: the bridge's session id is the conversation id.
        ["add_message"] = new("POST", "/conversations/{id}/messages",
            PathParams: new() { ["session_id"] = "id" },
            Body: new() { ["role"] = "role", ["content"] = "content", ["metadata"] = "metadata" },
            Result: ReadObject(Message)),
        ["get_conversation"] = new("GET", "/conversations/{id}/messages",
            PathParams: new() { ["session_id"] = "id" },
            Query: new() { ["limit"] = "limit" },
            Result: ConversationMessages),
        ["list_sessions"] = new("GET", "/conversations",
            Query: new() { ["limit"] = "limit" },
            Result: ListOf("conversations", Session)),
        ["search_messages"] = new("POST", "/conversations/{id}/search",
            PathParams: new() { ["session_id"] = "id" },
            Body: new() { ["query"] = "query", ["limit"] = "limit" },
            Result: MessagesAtOrAboveThreshold,
            Unscoped: new("POST", "/messages/search",
                Body: new() { ["query"] = "query", ["limit"] = "limit" },
                Result: MessagesAtOrAboveThreshold)),
        ["clear_session"] = new("DELETE", "/conversations/{id}",
            PathParams: new() { ["session_id"] = "id" }),
        ["delete_message"] = Unsupported,

        // Long-term
        ["add_entity"] = new("POST", "/entities",
            Body: new() { ["name"] = "name", ["type"] = "type", ["description"] = "description" },
            // A merged answer is id, resolution, merged_into and confidence.
            Result: ReadObject(new(Entity, new() { ["outcome"] = "resolution", ["merged_into"] = "merged_into" }))),
        ["search_entities"] = new("POST", "/entities/search",
            Body: new() { ["query"] = "query", ["limit"] = "limit", ["type"] = "type" },
            Result: ListOf("entities", Entity)),
        ["get_entity_by_name"] = new("GET", "/entities/by-name",
            Query: new() { ["name"] = "name" },
            Result: BestMatch),
        ["add_relationship"] = new("POST", "/relationships",
            Body: new()
            {
                ["source_id"] = "sourceId",
                ["target_id"] = "targetId",
                ["relationship_type"] = "relationshipType",
                ["properties"] = "properties",
            },
            Result: ReadObject(Relationship)),
        ["add_preference"] = Unsupported,
        ["add_fact"] = Unsupported,
        ["search_preferences"] = Unsupported,
        ["get_related_entities"] = Unsupported,

        // Reasoning
        ["start_trace"] = new("POST", "/reasoning/traces",
            Body: new() { ["session_id"] = "conversationId", ["task"] = "task" },
            Result: ReadObject(Trace)),
        ["add_step"] = new("POST", "/reasoning/steps",
            Body: new()
            {
                ["trace_id"] = "traceId",
                ["thought"] = "reasoning",
                ["action"] = "actionTaken",
                ["observation"] = "result",
            },
            Required: ["thought", "action"],
            Result: ReadObject(TraceStep)),
        ["record_tool_call"] = new("POST", "/reasoning/tool-calls",
            Body: new()
            {
                ["step_id"] = "stepId",
                ["tool_name"] = "toolName",
                ["arguments"] = new JsonText("input"),
                ["result"] = new JsonText("output"),
                ["status"] = "status",
                ["duration_ms"] = "durationMs",
                ["error"] = "error",
            },
            Result: ReadObject(ToolCall)),
        ["complete_trace"] = new("POST", "/reasoning/traces/{traceId}/complete",
            PathParams: new() { ["trace_id"] = "traceId" },
            Body: new() { ["outcome"] = "outcome", ["success"] = "success" },
            Result: ReadObject(Trace)),
        ["get_trace_with_steps"] = new("GET", "/reasoning/traces/{traceId}",
            PathParams: new() { ["trace_id"] = "traceId" },
            Result: ReadObject(TraceWithSteps),
            NotFoundIsNull: true),
        ["list_traces"] = new("GET", "/reasoning/traces",
            Query: new() { ["session_id"] = "conversationId", ["limit"] = "limit", ["offset"] = "offset" },
            Result: ReadObject(new FieldMap { ["traces"] = new Nest("traces", TraceWithSteps), ["has_more"] = "hasMore" })),
        ["get_tool_stats"] = new("GET", "/reasoning/tools/stats",
            Query: new() { ["tool_name"] = "toolName" },
            Result: ListOf("tools", ToolStats)),
        ["get_similar_traces"] = new("POST", "/reasoning/traces/similar",
            Body: new() { ["task"] = "query", ["limit"] = "limit", ["success_only"] = "successOnly" },
            Result: ListOf("traces", TraceWithSteps)),

        // ---- Hosted-native ------------------------------------------------
        ["create_conversation"] = new("POST", "/conversations",
            Body: new() { ["user_id"] = "userId", ["metadata"] = "metadata" },
            Result: ReadObject(Conversation)),
        ["list_conversations"] = new("GET", "/conversations",
            Query: new() { ["limit"] = "limit", ["cursor"] = "cursor" },
            Result: ConversationPage),
        ["get_conversation_metadata"] = new("GET", "/conversations/{id}",
            PathParams: new() { ["conversation_id"] = "id" },
            Result: ReadObject(Conversation)),
        ["delete_conversation"] = new("DELETE", "/conversations/{id}",
            PathParams: new() { ["conversation_id"] = "id" },
            Query: new() { ["purge"] = "purge" },
            Result: ReadObject(new() { ["purged"] = new Nest("purged", PurgeCounts) })),
        ["get_extraction_status"] = new("GET", "/conversations/{id}/extraction-status",
            PathParams: new() { ["conversation_id"] = "id" },
            Result: ReadObject(new()
            {
                ["messages"] = new Nest("messages", MessageExtraction),
                ["summary"] = "summary",
            })),
        ["get_context"] = new("GET", "/conversations/{id}/context",
            PathParams: new() { ["conversation_id"] = "id" },
            Result: ReadObject(new()
            {
                ["reflections"] = new Nest("reflections", Reflection),
                ["observations"] = new Nest("observations", Observation),
                ["recent_messages"] = new Nest("recentMessages", Message),
            })),
        ["bulk_add_messages"] = new("POST", "/conversations/{id}/messages/bulk",
            PathParams: new() { ["conversation_id"] = "id" },
            // Each BulkMessageInput names its NAMS fields in its JSON names.
            Body: new() { ["messages"] = "messages" },
            Result: ListOf("messages", Message)),
        ["get_observations"] = new("GET", "/conversations/{id}/observations",
            PathParams: new() { ["conversation_id"] = "id" },
            Query: new() { ["limit"] = "limit" },
            Result: ListOf("observations", Observation)),
        ["get_reflections"] = new("GET", "/conversations/{id}/reflections",
            PathParams: new() { ["conversation_id"] = "id" },
            Result: ListOf("reflections", Reflection)),
        ["list_entities"] = new("GET", "/entities",
            Query: new() { ["type"] = "type", ["limit"] = "limit" },
            Result: EntityList),
        ["get_entity"] = new("GET", "/entities/{id}",
            PathParams: new() { ["entity_id"] = "id" },
            Result: ReadObject(Entity)),
        ["update_entity"] = new("PUT", "/entities/{id}",
            PathParams: new() { ["entity_id"] = "id" },
            Body: new() { ["name"] = "name", ["description"] = "description" },
            Result: ObjectOf("entity", Entity)),
        ["delete_entity"] = new("DELETE", "/entities/{id}",
            PathParams: new() { ["entity_id"] = "id" }),
        ["set_entity_feedback"] = new("PUT", "/entities/{id}/feedback",
            PathParams: new() { ["entity_id"] = "id" },
            Body: new() { ["user_score"] = "userScore", ["confirmed"] = "confirmed" },
            Result: ReadObject(new() { ["id"] = "id", ["updated"] = "updated" })),
        ["get_entity_history"] = new("GET", "/entities/{id}/history",
            PathParams: new() { ["entity_id"] = "id" },
            Result: ReadObject(new() { ["entity_id"] = "entityId", ["mentions"] = new Nest("mentions", Mention) })),
        ["merge_duplicate_entities"] = new("POST", "/entities/{id}/merge",
            PathParams: new() { ["source_id"] = "id" },
            Body: new() { ["target_id"] = "targetId" },
            Result: ObjectOf("entity", Entity),
            FollowedBy: NameTheEntityThatRemains),
        ["merge_entities"] = new("POST", "/entities/{id}/merge",
            PathParams: new() { ["source_id"] = "id" },
            Body: new() { ["target_id"] = "targetId" },
            Result: ReadObject(new() { ["source_id"] = "sourceId", ["target_id"] = "targetId", ["status"] = "status" })),
        ["get_entity_graph"] = new("GET", "/entities/graph",
            Query: new() { ["limit"] = "limit" },
            Result: EntityGraph),
        ["explain_step"] = new("GET", "/reasoning/explain/{stepId}",
            PathParams: new() { ["step_id"] = "stepId" },
            Result: ReadObject(new FieldMap(Step, new()
            {
                ["tool_calls"] = new Nest("toolCalls", ToolCall),
                ["influenced_entities"] = new Nest("influencedEntities", NamedEntity),
            }))),
        ["get_trace_by_conversation"] = new("GET", "/reasoning/trace/{conversationId}",
            PathParams: new() { ["conversation_id"] = "conversationId" },
            Result: ReadObject(new()
            {
                ["conversation_id"] = "conversationId",
                ["steps"] = new Nest("steps", Step),
                ["tool_calls"] = new Nest("toolCalls", ToolCall),
            })),
        ["get_entity_provenance"] = new("GET", "/reasoning/provenance/{entityId}",
            PathParams: new() { ["entity_id"] = "entityId" },
            Result: ReadObject(new() { ["entity_id"] = "entityId", ["steps"] = new Nest("steps", Step) })),
        ["record_step"] = new("POST", "/reasoning/steps",
            Body: new()
            {
                ["conversation_id"] = "conversationId",
                ["reasoning"] = "reasoning",
                ["action_taken"] = "actionTaken",
                ["result"] = "result",
            },
            Result: ReadObject(Step)),
        ["list_steps"] = new("GET", "/reasoning/steps",
            Query: new() { ["conversation_id"] = "conversation_id" },
            Result: ListOf("steps", Step)),
        ["cypher_query"] = new("POST", "/query",
            Body: new() { ["cypher"] = "cypher", ["params"] = "params", ["offset"] = "offset" },
            Result: ReadObject(new()
            {
                ["columns"] = "columns",
                ["rows"] = "rows",
                ["stats"] = "stats",
                ["offset"] = "offset",
                ["has_more"] = "hasMore",
                ["next_offset"] = "nextOffset",
            })),

        // Auth
        ["list_api_keys"] = new("GET", "/auth/api-keys", Result: ApiKeyList, AccountLevel: true),
        ["create_api_key"] = new("POST", "/auth/api-keys", AccountLevel: true,
            Body: new()
            {
                ["label"] = "label",
                ["category"] = "category",
                ["workspace_id"] = "workspaceId",
                ["allow_provision"] = "allowProvision",
            },
            Result: ApiKeyResult),
        ["revoke_api_key"] = new("DELETE", "/auth/api-keys/{id}",
            PathParams: new() { ["key_id"] = "id" }, AccountLevel: true),
        ["rotate_api_key"] = new("POST", "/auth/api-keys/{id}/rotate", AccountLevel: true,
            PathParams: new() { ["key_id"] = "id" },
            Result: ApiKeyResult),
        ["reveal_api_key"] = new("GET", "/auth/api-keys/{id}/reveal", AccountLevel: true,
            PathParams: new() { ["key_id"] = "id" },
            Result: ApiKeyResult),
        ["refresh_access_token"] = new("POST", "/auth/refresh", AccountLevel: true,
            Body: new() { ["refresh_token"] = "refresh_token" },
            Result: ReadObject(new()
            {
                ["access_token"] = "token",
                ["refresh_token"] = "refresh_token",
            })),

        // Skills: the pinned spec declares no response fields, so a route keeps
        // the NAMS body as it is.
        ["get_skill_capabilities"] = new("GET", "/skills/capabilities"),
        ["generate_skill"] = new("POST", "/skills/generate",
            Body: new()
            {
                ["scope"] = new Nest("scope", SkillScope),
                ["name_hint"] = "nameHint",
                ["skill_id"] = "skillId",
                ["procedure_format"] = "procedureFormat",
            }),
        ["get_skill_run"] = new("GET", "/skills/runs/{id}",
            PathParams: new() { ["run_id"] = "id" }),
        ["list_skills"] = new("GET", "/skills"),
        ["get_skill"] = new("GET", "/skills/{id}",
            PathParams: new() { ["skill_id"] = "id" }),
        ["review_skill"] = new("POST", "/skills/{id}/review",
            PathParams: new() { ["skill_id"] = "id" },
            Body: new() { ["decision"] = "decision", ["feedback"] = "feedback" }),
        ["publish_skill"] = new("POST", "/skills/{id}/publish",
            PathParams: new() { ["skill_id"] = "id" }),
        ["delete_skill"] = new("DELETE", "/skills/{id}",
            PathParams: new() { ["skill_id"] = "id" }),
        ["list_published_skills"] = new("GET", "/skills/published"),
        ["download_skill"] = new("GET", "/skills/{id}/download",
            PathParams: new() { ["skill_id"] = "id" },
            Query: new() { ["version"] = "version" },
            Binary: true),
        ["verify_skill"] = new("GET", "/skills/{id}/verify",
            PathParams: new() { ["skill_id"] = "id" },
            Query: new() { ["version"] = "version" }),
        ["explain_skill_provenance"] = new("GET", "/skills/{id}/explain-provenance",
            PathParams: new() { ["skill_id"] = "id" },
            Query: new() { ["version"] = "version" }),
        ["get_skill_drift"] = new("GET", "/skills/{id}/drift",
            PathParams: new() { ["skill_id"] = "id" },
            Query: new() { ["version"] = "version" }),
        ["get_skill_governance"] = new("GET", "/skills/governance"),

        // Workspace. The routes under /users/me, and creating a workspace, act
        // on the caller rather than a workspace.
        ["create_workspace"] = new("POST", "/workspaces", AccountLevel: true,
            Body: new() { ["name"] = "name" }, Result: ReadObject(Workspace)),
        ["list_workspaces"] = new("GET", "/users/me/workspaces", AccountLevel: true,
            Result: ListOf("workspaces", Workspace)),
        ["get_workspace"] = new("GET", "/workspace", Result: ReadObject(Workspace)),
        ["rename_workspace"] = new("PUT", "/workspace", Body: new() { ["name"] = "name" }),
        ["delete_workspace"] = new("DELETE", "/workspace"),
        ["provision_workspace"] = new("POST", "/workspace/provision",
            Body: new() { ["restore_from_archive"] = "restoreFromArchive" }, Result: ReadObject(Provision),
            MinTimeout: TimeSpan.FromSeconds(60)),
        ["reprovision_workspace"] = new("POST", "/workspace/reprovision", Result: ReadObject(Provision),
            MinTimeout: TimeSpan.FromSeconds(60)),
        ["list_workspace_archives"] = new("GET", "/workspace/archives", Result: ListOf("archives", Archive)),
        ["list_workspace_members"] = new("GET", "/workspace/members", Result: ListOf("members", Member)),
        ["invite_workspace_member"] = new("POST", "/workspace/members",
            Body: new() { ["email"] = "email", ["user_id"] = "user_id", ["role"] = "role" },
            Invalid: OneInvitee,
            Result: ReadObject(new()
            {
                ["status"] = "status",
                ["invitation"] = new Nest("invitation", Invitation),
                ["invite_token"] = "invite_token",
                ["invite_url"] = "invite_url",
            })),
        ["remove_workspace_member"] = new("DELETE", "/workspace/members/{userId}",
            PathParams: new() { ["user_id"] = "userId" }),
        ["list_workspace_invitations"] = new("GET", "/workspace/invitations", Result: ListOf("invitations", Invitation)),
        ["revoke_workspace_invitation"] = new("DELETE", "/workspace/invitations/{invitationId}",
            PathParams: new() { ["invitation_id"] = "invitationId" }),
        ["list_my_invitations"] = new("GET", "/users/me/invitations", AccountLevel: true,
            Result: ListOf("invitations", Invitation)),
        ["accept_invitation"] = new("POST", "/users/me/invitations/{invitationId}/accept", AccountLevel: true,
            PathParams: new() { ["invitation_id"] = "invitationId" }, Result: ObjectOf("invitation", Invitation)),
        ["decline_invitation"] = new("POST", "/users/me/invitations/{invitationId}/decline", AccountLevel: true,
            PathParams: new() { ["invitation_id"] = "invitationId" }),
        ["leave_workspace"] = new("DELETE", "/users/me/workspaces/{workspaceId}", AccountLevel: true,
            PathParams: new() { ["workspace_id"] = "workspaceId" }),
        ["get_workspace_database"] = new("GET", "/workspace/database", Result: ReadObject(DatabaseConfig)),
        ["switch_workspace_database"] = new("PUT", "/workspace/database",
            Body: new() { ["mode"] = "mode", ["connection"] = new Nest("connection", ConnectionInput) },
            Invalid: ExternalConnection,
            Result: ReadObject(new() { ["mode"] = "mode", ["status"] = "status", ["reused"] = "reused" }),
            MinTimeout: TimeSpan.FromSeconds(60)),
        ["test_workspace_database_connection"] = new("POST", "/workspace/database/test",
            Body: ConnectionInput, Result: ReadObject(new() { ["success"] = "success", ["error"] = "error" })),
        ["reveal_workspace_database_credentials"] = new("GET", "/workspace/database/credentials",
            Result: ReadObject(DatabaseConfig)),
        ["get_resolution_config"] = new("GET", "/workspace/resolution", Result: ReadObject(ResolutionConfig)),
        ["set_resolution_config"] = new("PUT", "/workspace/resolution",
            Body: ResolutionConfig, Result: ReadObject(ResolutionConfig)),
        ["get_relations_config"] = new("GET", "/workspace/relations", Result: ReadObject(RelationsConfig)),
        ["set_relations_config"] = new("PUT", "/workspace/relations",
            Body: RelationsConfigInput, Result: ReadObject(RelationsConfig)),
    };
}
