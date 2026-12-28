using System.Text.Json;
using Neo4j.Nams.Models;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.ShortTerm;

/// <summary>Short-term (conversational) memory operations.</summary>
public class ShortTermMemory
{
    private readonly ITransport _transport;

    internal ShortTermMemory(ITransport transport) { _transport = transport; }

    // ---- Bronze tier (bridge) -------------------------------------------

    public async Task<Message> AddMessageAsync(
        string sessionId, MessageRole role, string content,
        Dictionary<string, string>? metadata = null,
        CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Message>("add_message", new()
        {
            ["session_id"] = sessionId,
            ["role"] = role.ToWireString(),
            ["content"] = content,
            ["metadata"] = metadata,
        }, ct);
        return result!;
    }

    /// <summary>
    /// The conversation's messages, oldest first. NAMS returns only the newest
    /// <paramref name="limit"/> messages (50 by default, 200 at most); over
    /// REST, <see cref="Conversation.Truncated"/> tells that older ones may exist.
    /// </summary>
    public async Task<Conversation> GetConversationAsync(
        string sessionId, int? limit = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Conversation>("get_conversation", new()
        {
            ["session_id"] = sessionId,
            ["limit"] = limit,
        }, ct);
        return result!;
    }

    /// <param name="userId">
    /// Only the conversations created with this user, by exact match. REST
    /// only: on the bridge a user throws <see cref="NotSupportedException"/>,
    /// and an empty one throws <see cref="Errors.ValidationException"/>, before
    /// any request.
    /// </param>
    public async Task<List<Message>> SearchMessagesAsync(
        string query, string? sessionId = null, int limit = 10, double? threshold = null, string? userId = null,
        CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<Message>>("search_messages", new()
        {
            ["query"] = query,
            ["session_id"] = sessionId,
            ["limit"] = limit,
            ["threshold"] = threshold,
            ["user_id"] = User.Param("SearchMessagesAsync", userId),
        }, ct);
        return result ?? new List<Message>();
    }

    public async Task<List<SessionInfo>> ListSessionsAsync(int limit = 100, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<SessionInfo>>("list_sessions", new()
        {
            ["limit"] = limit,
        }, ct);
        return result ?? new List<SessionInfo>();
    }

    public async Task<bool> DeleteMessageAsync(string messageId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<JsonElement>("delete_message", new()
        {
            ["message_id"] = messageId,
        }, ct);
        if (result.ValueKind == JsonValueKind.Object && result.TryGetProperty("deleted", out var deleted))
            return deleted.GetBoolean();
        return false;
    }

    public async Task ClearSessionAsync(string sessionId, CancellationToken ct = default)
    {
        await _transport.RequestAsync("clear_session", new() { ["session_id"] = sessionId }, ct);
    }

    // ---- Volume 5 / hosted-native ----------------------------------------

    /// <summary>Create a new conversation (hosted service).</summary>
    public async Task<Conversation> CreateConversationAsync(
        string userId, Dictionary<string, string>? metadata = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Conversation>("create_conversation", new()
        {
            ["user_id"] = userId,
            ["metadata"] = metadata,
        }, ct);
        return result!;
    }

    /// <summary>
    /// One page of conversations, newest first: 50 by default, 200 at most. Pass
    /// the page's <see cref="ConversationPage.NextCursor"/> as
    /// <paramref name="cursor"/> to read the next one.
    /// </summary>
    /// <param name="cursor">REST only: on the bridge it throws <see cref="Errors.NotSupportedException"/>, before any request.</param>
    /// <param name="userId">Only the conversations created with this user, by exact match. REST only.</param>
    public async Task<ConversationPage> ListConversationsAsync(
        int? limit = null, string? cursor = null, string? userId = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<JsonElement>("list_conversations", new()
        {
            ["limit"] = limit,
            ["cursor"] = cursor,
            ["user_id"] = User.Param("ListConversationsAsync", userId),
        }, ct);
        // REST answers with a page; the bridge with the conversations alone.
        return result.ValueKind switch
        {
            JsonValueKind.Array => new ConversationPage { Conversations = result.Deserialize<List<Conversation>>()! },
            JsonValueKind.Object => result.Deserialize<ConversationPage>()!,
            _ => new ConversationPage(),
        };
    }

    public async Task<Conversation> GetConversationMetadataAsync(string conversationId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<Conversation>("get_conversation_metadata", new()
        {
            ["conversation_id"] = conversationId,
        }, ct);
        return result!;
    }

    /// <summary>
    /// Deletes a conversation and all its messages. The entities extracted from
    /// it stay unless <paramref name="purge"/> asks for their removal; only the
    /// delete that removes the conversation can purge. The bridge transport
    /// refuses a purge with <see cref="NotSupportedException"/>.
    /// </summary>
    public async Task<DeleteConversationResult> DeleteConversationAsync(
        string conversationId, ConversationPurge? purge = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<DeleteConversationResult>("delete_conversation", new()
        {
            ["conversation_id"] = conversationId,
            ["purge"] = purge?.ToWireString(),
        }, ct);
        return result ?? new DeleteConversationResult();
    }

    /// <summary>
    /// Where entity extraction stands for each of the conversation's messages,
    /// oldest first. A conversation that does not exist has no messages. The
    /// bridge transport throws <see cref="NotSupportedException"/>.
    /// </summary>
    public async Task<ExtractionStatus> GetExtractionStatusAsync(string conversationId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ExtractionStatus>("get_extraction_status", new()
        {
            ["conversation_id"] = conversationId,
        }, ct);
        return result ?? new ExtractionStatus();
    }

    /// <summary>Three-tier context (reflections + observations + recent messages).</summary>
    public async Task<ConversationContext> GetContextAsync(string conversationId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ConversationContext>("get_context", new()
        {
            ["conversation_id"] = conversationId,
        }, ct);
        return result ?? new ConversationContext();
    }

    /// <summary>Bulk-add up to 100 messages to a conversation.</summary>
    public async Task<List<Message>> BulkAddMessagesAsync(
        string conversationId, IEnumerable<BulkMessageInput> messages, CancellationToken ct = default)
    {
        var list = messages.ToList();
        if (list.Count > 100)
            throw new ArgumentException("BulkAddMessages accepts max 100 messages.", nameof(messages));
        var result = await _transport.RequestAsync<List<Message>>("bulk_add_messages", new()
        {
            ["conversation_id"] = conversationId,
            ["messages"] = list,
        }, ct);
        return result ?? new List<Message>();
    }

    public async Task<List<Observation>> GetObservationsAsync(string conversationId, int? limit = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<Observation>>("get_observations", new()
        {
            ["conversation_id"] = conversationId,
            ["limit"] = limit,
        }, ct);
        return result ?? new List<Observation>();
    }

    public async Task<List<Reflection>> GetReflectionsAsync(string conversationId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<Reflection>>("get_reflections", new()
        {
            ["conversation_id"] = conversationId,
        }, ct);
        return result ?? new List<Reflection>();
    }
}

internal static class EnumExtensions
{
    public static string ToWireString(this MessageRole role) => role switch
    {
        MessageRole.User => "user",
        MessageRole.Assistant => "assistant",
        MessageRole.System => "system",
        _ => throw new ArgumentOutOfRangeException(nameof(role))
    };

    public static string ToWireString(this ToolCallStatus status) => status switch
    {
        ToolCallStatus.Pending => "pending",
        ToolCallStatus.Success => "success",
        ToolCallStatus.Failure => "failure",
        ToolCallStatus.Error => "error",
        ToolCallStatus.Timeout => "timeout",
        ToolCallStatus.Cancelled => "cancelled",
        _ => throw new ArgumentOutOfRangeException(nameof(status))
    };

    public static string ToWireString(this ConversationPurge purge) => purge switch
    {
        ConversationPurge.Extracted => "extracted",
        _ => throw new ArgumentOutOfRangeException(nameof(purge))
    };

    public static string ToWireString(this ApiKeyCategory category) => category switch
    {
        ApiKeyCategory.Workspace => "workspace",
        ApiKeyCategory.Admin => "admin",
        ApiKeyCategory.Lifecycle => "lifecycle",
        _ => throw new ArgumentOutOfRangeException(nameof(category))
    };

    public static string ToWireString(this SkillScopeType type) => type switch
    {
        SkillScopeType.Workspace => "workspace",
        SkillScopeType.Conversations => "conversations",
        SkillScopeType.Traces => "traces",
        SkillScopeType.Entity => "entity",
        SkillScopeType.OntologyClass => "ontology_class",
        SkillScopeType.Time => "time",
        _ => throw new ArgumentOutOfRangeException(nameof(type))
    };

    public static string ToWireString(this SkillProcedureFormat format) => format switch
    {
        SkillProcedureFormat.Graph => "graph",
        SkillProcedureFormat.Prose => "prose",
        _ => throw new ArgumentOutOfRangeException(nameof(format))
    };

    public static string ToWireString(this SkillReviewDecision decision) => decision switch
    {
        SkillReviewDecision.Approve => "approve",
        SkillReviewDecision.Reject => "reject",
        _ => throw new ArgumentOutOfRangeException(nameof(decision))
    };

    public static string ToWireString(this SkillEditOpKind op) => op switch
    {
        SkillEditOpKind.Reorder => "reorder",
        SkillEditOpKind.Retype => "retype",
        SkillEditOpKind.EditCriterion => "edit_criterion",
        SkillEditOpKind.Remove => "remove",
        _ => throw new ArgumentOutOfRangeException(nameof(op))
    };

    public static string ToWireString(this ReviewAction action) => action switch
    {
        ReviewAction.Confirm => "confirm",
        ReviewAction.Reject => "reject",
        ReviewAction.MergeInto => "merge_into",
        ReviewAction.Skip => "skip",
        _ => throw new ArgumentOutOfRangeException(nameof(action))
    };

    public static string ToWireString(this ReviewListStatus status) => status switch
    {
        ReviewListStatus.Pending => "pending",
        ReviewListStatus.Decided => "decided",
        ReviewListStatus.Skipped => "skipped",
        _ => throw new ArgumentOutOfRangeException(nameof(status))
    };

    public static string ToWireString(this ReviewBand band) => band switch
    {
        ReviewBand.TypeConflict => "type_conflict",
        ReviewBand.Similarity => "similarity",
        _ => throw new ArgumentOutOfRangeException(nameof(band))
    };

    public static string ToWireString(this EntitySort sort) => sort switch
    {
        EntitySort.Name => "name",
        EntitySort.Type => "type",
        EntitySort.Confidence => "confidence",
        EntitySort.UpdatedAt => "updatedAt",
        _ => throw new ArgumentOutOfRangeException(nameof(sort))
    };

    public static string ToWireString(this SortOrder order) => order switch
    {
        SortOrder.Asc => "asc",
        SortOrder.Desc => "desc",
        _ => throw new ArgumentOutOfRangeException(nameof(order))
    };
}
