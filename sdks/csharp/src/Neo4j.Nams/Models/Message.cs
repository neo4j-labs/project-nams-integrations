using System.Text.Json.Serialization;

namespace Neo4j.Nams.Models;

/// <summary>A single message in a conversation.</summary>
public class Message
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("role")]
    public string Role { get; set; } = "";

    [JsonPropertyName("content")]
    public string Content { get; set; } = "";

    [JsonPropertyName("timestamp")]
    public string Timestamp { get; set; } = "";

    [JsonPropertyName("embedding")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double[]? Embedding { get; set; }

    [JsonPropertyName("metadata")]
    [JsonConverter(typeof(StringMetadataConverter))]
    public Dictionary<string, string>? Metadata { get; set; }

    [JsonPropertyName("conversation_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? ConversationId { get; set; }
}

/// <summary>A conversation (session) containing messages.</summary>
public class Conversation
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("session_id")]
    public string SessionId { get; set; } = "";

    [JsonPropertyName("messages")]
    public List<Message> Messages { get; set; } = new();

    [JsonPropertyName("title")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Title { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = "";

    [JsonPropertyName("updated_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? UpdatedAt { get; set; }

    [JsonPropertyName("workspace_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? WorkspaceId { get; set; }

    [JsonPropertyName("user_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? UserId { get; set; }

    [JsonPropertyName("metadata")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    [JsonConverter(typeof(StringMetadataConverter))]
    public Dictionary<string, string>? Metadata { get; set; }

    /// <summary>
    /// <c>GetConversationAsync</c> over REST: NAMS returned as many messages as
    /// the limit (50 when none is given), so older messages may exist. NAMS
    /// returns only the newest 200 messages of a conversation. Null on the
    /// bridge transport.
    /// </summary>
    [JsonPropertyName("truncated")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? Truncated { get; set; }
}

/// <summary>One page of <c>ListConversationsAsync</c>.</summary>
public class ConversationPage
{
    [JsonPropertyName("conversations")]
    public List<Conversation> Conversations { get; set; } = new();

    /// <summary>Pass as <c>cursor</c> to read the next page; null when there are no more.</summary>
    [JsonPropertyName("next_cursor")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? NextCursor { get; set; }
}

/// <summary>The result of <c>GetExtractionStatusAsync</c>.</summary>
public class ExtractionStatus
{
    /// <summary>The conversation's messages, oldest first.</summary>
    [JsonPropertyName("messages")]
    public List<MessageExtractionStatus> Messages { get; set; } = new();

    /// <summary>The number of messages in each state that at least one message has, keyed as NAMS names the state.</summary>
    [JsonPropertyName("summary")]
    public Dictionary<string, int> Summary { get; set; } = new();
}

/// <summary>Entity extraction for one message of a conversation.</summary>
public class MessageExtractionStatus
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("role")]
    public string Role { get; set; } = "";

    [JsonPropertyName("status")]
    [JsonConverter(typeof(LowercaseEnumConverter<ExtractionState>))]
    public ExtractionState Status { get; set; }

    /// <summary>When extraction last ran on the message; null before the first run.</summary>
    [JsonPropertyName("last_run_at")]
    public string? LastRunAt { get; set; }

    [JsonPropertyName("attempts")]
    public int Attempts { get; set; }

    /// <summary>Why the last run failed; null unless <see cref="Status"/> is <see cref="ExtractionState.Error"/>.</summary>
    [JsonPropertyName("error")]
    public string? Error { get; set; }
}

/// <summary>The result of <c>DeleteConversationAsync</c>.</summary>
public class DeleteConversationResult
{
    /// <summary>Set when the delete asked for a purge.</summary>
    [JsonPropertyName("purged")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public PurgeCounts? Purged { get; set; }
}

/// <summary>What a purge removed beyond the conversation's own content.</summary>
public class PurgeCounts
{
    [JsonPropertyName("entities")]
    public int Entities { get; set; }

    [JsonPropertyName("relationships")]
    public int Relationships { get; set; }

    [JsonPropertyName("aliases")]
    public int Aliases { get; set; }
}

/// <summary>Summary information about a session.</summary>
public class SessionInfo
{
    [JsonPropertyName("session_id")]
    public string SessionId { get; set; } = "";

    [JsonPropertyName("message_count")]
    public int MessageCount { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = "";

    [JsonPropertyName("updated_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? UpdatedAt { get; set; }
}

/// <summary>
/// An auto-generated message-window summary. The hosted service sends no
/// window: <see cref="WindowStart"/> and <see cref="WindowEnd"/> come only from
/// the bridge, and <see cref="SourceMsgIds"/> only from the hosted service.
/// </summary>
public class Observation
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("conversation_id")]
    public string ConversationId { get; set; } = "";

    [JsonPropertyName("content")]
    public string Content { get; set; } = "";

    [JsonPropertyName("window_start")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? WindowStart { get; set; }

    [JsonPropertyName("window_end")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? WindowEnd { get; set; }

    /// <summary>The messages the observation was made from.</summary>
    [JsonPropertyName("source_msg_ids")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public List<string>? SourceMsgIds { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = "";
}

/// <summary>A higher-level reflection derived from observations.</summary>
public class Reflection
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("conversation_id")]
    public string ConversationId { get; set; } = "";

    [JsonPropertyName("content")]
    public string Content { get; set; } = "";

    /// <summary>The observations the reflection was made from.</summary>
    [JsonPropertyName("source_obs_ids")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public List<string>? SourceObsIds { get; set; }

    /// <summary>The reflection that replaced this one, or null while none has.</summary>
    [JsonPropertyName("superseded_by_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? SupersededById { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = "";
}

/// <summary>Three-tier conversational context (reflections + observations + recent messages).</summary>
public class ConversationContext
{
    [JsonPropertyName("reflections")]
    public List<Reflection> Reflections { get; set; } = new();

    [JsonPropertyName("observations")]
    public List<Observation> Observations { get; set; } = new();

    [JsonPropertyName("recent_messages")]
    public List<Message> RecentMessages { get; set; } = new();
}

/// <summary>One message inside a bulk add request.</summary>
public class BulkMessageInput
{
    [JsonPropertyName("role")]
    public string Role { get; set; } = "user";

    [JsonPropertyName("content")]
    public string Content { get; set; } = "";

    [JsonPropertyName("metadata")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    [JsonConverter(typeof(StringMetadataConverter))]
    public Dictionary<string, string>? Metadata { get; set; }
}
