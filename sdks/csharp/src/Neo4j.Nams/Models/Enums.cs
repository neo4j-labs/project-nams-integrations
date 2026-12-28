using System.Text.Json;
using System.Text.Json.Serialization;

namespace Neo4j.Nams.Models;

/// <summary>Message role in a conversation.</summary>
public enum MessageRole
{
    User,
    Assistant,
    System
}

/// <summary>Status of a tool call.</summary>
public enum ToolCallStatus
{
    Pending,
    Success,
    Failure,
    Error,
    Timeout,
    Cancelled
}

/// <summary>
/// The kind of an API key. A workspace key is bound to one workspace; an admin
/// key acts on the whole account; a lifecycle key creates, provisions and
/// deletes workspaces, and creates workspace keys for them, but reads and writes
/// no memory.
/// </summary>
public enum ApiKeyCategory
{
    Workspace,
    Admin,
    Lifecycle
}

/// <summary>
/// Where entity extraction stands for a message. <see cref="Done"/> and
/// <see cref="Skipped"/> are final; a message in <see cref="Error"/> may be retried.
/// </summary>
public enum ExtractionState
{
    /// <summary>A state that this SDK does not know.</summary>
    Unknown,
    Pending,
    Processing,
    Done,
    Error,
    Skipped
}

/// <summary>What <c>DeleteConversationAsync</c> also removes.</summary>
public enum ConversationPurge
{
    /// <summary>
    /// What was extracted only from the conversation: its entities and their
    /// aliases, and the relationships between them.
    /// </summary>
    Extracted
}

/// <summary>The field that <c>ListEntitiesAsync</c> orders by.</summary>
public enum EntitySort
{
    Name,
    Type,
    /// <summary>NAMS lists only the entities that have a confidence: those added without extraction have none.</summary>
    Confidence,
    UpdatedAt
}

/// <summary>The direction of the sort of <c>ListEntitiesAsync</c>.</summary>
public enum SortOrder
{
    Asc,
    Desc
}

/// <summary>JSON converter that serializes enums as lowercase strings.</summary>
public class LowercaseEnumConverter<T> : JsonConverter<T> where T : struct, Enum
{
    public override T Read(ref Utf8JsonReader reader, Type typeToConvert, JsonSerializerOptions options)
    {
        var value = reader.GetString();
        if (value == null) return default;
        return Enum.TryParse<T>(value, ignoreCase: true, out var result) ? result : default;
    }

    public override void Write(Utf8JsonWriter writer, T value, JsonSerializerOptions options)
    {
        writer.WriteStringValue(value.ToString().ToLowerInvariant());
    }
}
