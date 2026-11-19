using System.Text.Json.Serialization;

namespace Neo4j.Nams.Models;

/// <summary>A complete reasoning trace for a task.</summary>
public class ReasoningTrace
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("session_id")]
    public string SessionId { get; set; } = "";

    /// <summary>The conversation's user; null for a shared conversation and on the bridge transport.</summary>
    [JsonPropertyName("user_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? UserId { get; set; }

    [JsonPropertyName("task")]
    public string Task { get; set; } = "";

    [JsonPropertyName("steps")]
    public List<ReasoningStep> Steps { get; set; } = new();

    [JsonPropertyName("outcome")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Outcome { get; set; }

    [JsonPropertyName("success")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? Success { get; set; }

    /// <summary>The error category the trace was completed with; null on the bridge transport, whose protocol has no such field.</summary>
    [JsonPropertyName("error_kind")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? ErrorKind { get; set; }

    /// <summary>The metrics the trace was completed with, by the caller's names; null on the bridge transport.</summary>
    [JsonPropertyName("metrics")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public Dictionary<string, double>? Metrics { get; set; }

    /// <summary>Null on the bridge transport, whose protocol has no such field.</summary>
    [JsonPropertyName("metadata")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    [JsonConverter(typeof(StringMetadataConverter))]
    public Dictionary<string, string>? Metadata { get; set; }

    /// <summary>The similarity a search ranked the trace by; null elsewhere.</summary>
    [JsonPropertyName("score")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double? Score { get; set; }

    [JsonPropertyName("started_at")]
    public string StartedAt { get; set; } = "";

    [JsonPropertyName("completed_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? CompletedAt { get; set; }

    /// <summary>Null on the bridge transport, whose protocol has no such field.</summary>
    [JsonPropertyName("updated_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? UpdatedAt { get; set; }
}

/// <summary>One page of <c>ListTracesAsync</c>.</summary>
public class TracePage
{
    [JsonPropertyName("traces")]
    public List<ReasoningTrace> Traces { get; set; } = new();

    /// <summary>More traces follow this page, on REST; null on the bridge.</summary>
    [JsonPropertyName("has_more")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? HasMore { get; set; }
}

/// <summary>A step in the agent's reasoning process.</summary>
public class ReasoningStep
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("trace_id")]
    public string TraceId { get; set; } = "";

    /// <summary>The step's conversation; null on the bridge transport, whose protocol has no such field.</summary>
    [JsonPropertyName("session_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? SessionId { get; set; }

    [JsonPropertyName("step_number")]
    public int StepNumber { get; set; }

    [JsonPropertyName("thought")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Thought { get; set; }

    [JsonPropertyName("action")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Action { get; set; }

    [JsonPropertyName("observation")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Observation { get; set; }

    /// <summary>Null on the bridge transport, whose protocol has no such field.</summary>
    [JsonPropertyName("metadata")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    [JsonConverter(typeof(StringMetadataConverter))]
    public Dictionary<string, string>? Metadata { get; set; }

    /// <summary>Null on the bridge transport, whose protocol has no such field.</summary>
    [JsonPropertyName("created_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? CreatedAt { get; set; }

    [JsonPropertyName("tool_calls")]
    public List<ToolCall> ToolCalls { get; set; } = new();
}

/// <summary>A single tool invocation within a reasoning step.</summary>
public class ToolCall
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("tool_name")]
    public string ToolName { get; set; } = "";

    /// <summary>The bridge's arguments; null on REST, which returns <see cref="Input"/>.</summary>
    [JsonPropertyName("arguments")]
    public Dictionary<string, object?>? Arguments { get; set; }

    /// <summary>The bridge's result; null on REST, which returns <see cref="Output"/>.</summary>
    [JsonPropertyName("result")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public object? Result { get; set; }

    /// <summary>The arguments as the text NAMS stores, as it is; null on the bridge transport.</summary>
    [JsonPropertyName("input")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Input { get; set; }

    /// <summary>The result as the text NAMS stores, as it is; null on the bridge transport.</summary>
    [JsonPropertyName("output")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Output { get; set; }

    [JsonPropertyName("status")]
    [JsonConverter(typeof(LowercaseEnumConverter<ToolCallStatus>))]
    public ToolCallStatus Status { get; set; } = ToolCallStatus.Pending;

    [JsonPropertyName("duration_ms")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public int? DurationMs { get; set; }

    [JsonPropertyName("error")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Error { get; set; }

    /// <summary>Null on the bridge transport, whose protocol has no such field.</summary>
    [JsonPropertyName("created_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? CreatedAt { get; set; }
}

/// <summary>Aggregated statistics for a tool.</summary>
public class ToolStats
{
    [JsonPropertyName("name")]
    public string Name { get; set; } = "";

    [JsonPropertyName("total_calls")]
    public int TotalCalls { get; set; }

    [JsonPropertyName("successful_calls")]
    public int SuccessfulCalls { get; set; }

    [JsonPropertyName("failed_calls")]
    public int FailedCalls { get; set; }

    [JsonPropertyName("success_rate")]
    public double SuccessRate { get; set; }

    [JsonPropertyName("avg_duration_ms")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double? AvgDurationMs { get; set; }

    /// <summary>When the tool was last called; null on the bridge transport, whose protocol has no such field.</summary>
    [JsonPropertyName("last_used_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? LastUsedAt { get; set; }
}

/// <summary>Hosted-service flat reasoning step (per conversation).</summary>
public class AgentStep
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = "";

    [JsonPropertyName("conversation_id")]
    public string ConversationId { get; set; } = "";

    /// <summary>The trace the step was recorded under; null without one and on the bridge transport.</summary>
    [JsonPropertyName("trace_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? TraceId { get; set; }

    /// <summary>The step's place in its trace, from 1; null when <see cref="TraceId"/> is.</summary>
    [JsonPropertyName("step_number")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public int? StepNumber { get; set; }

    [JsonPropertyName("reasoning")]
    public string Reasoning { get; set; } = "";

    [JsonPropertyName("action_taken")]
    public string ActionTaken { get; set; } = "";

    [JsonPropertyName("result")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Result { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = "";
}

/// <summary>A step that <c>SearchStepsAsync</c> found, with what the search adds beside it.</summary>
public class StepMatch
{
    [JsonPropertyName("step")]
    public ReasoningStep Step { get; set; } = new();

    /// <summary>The similarity the search ranked the step by; null for a text match.</summary>
    [JsonPropertyName("score")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public double? Score { get; set; }

    /// <summary>The task of the step's trace; null for a step recorded without a trace.</summary>
    [JsonPropertyName("task")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Task { get; set; }

    /// <summary>The outcome of the step's trace; null until it is completed.</summary>
    [JsonPropertyName("outcome")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Outcome { get; set; }

    /// <summary>Whether the step's trace succeeded; null until it is completed.</summary>
    [JsonPropertyName("success")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? Success { get; set; }
}

/// <summary>Detailed step explanation: tool calls + influenced entities.</summary>
public class AgentStepExplanation : AgentStep
{
    [JsonPropertyName("tool_calls")]
    public List<ToolCall> ToolCalls { get; set; } = new();

    [JsonPropertyName("influenced_entities")]
    public List<Entity> InfluencedEntities { get; set; } = new();
}

/// <summary>Hosted: flat reasoning trace for one conversation.</summary>
public class ConversationTrace
{
    [JsonPropertyName("conversation_id")]
    public string ConversationId { get; set; } = "";

    [JsonPropertyName("steps")]
    public List<AgentStep> Steps { get; set; } = new();

    [JsonPropertyName("tool_calls")]
    public List<ToolCall> ToolCalls { get; set; } = new();
}

/// <summary>Reasoning chain that influenced an entity.
///
/// Hosted REST returns the chain under <c>provenance</c>; bridge / older
/// responses use <c>steps</c>. We bind both and prefer whichever is
/// non-empty.
/// </summary>
public class EntityProvenance
{
    [JsonPropertyName("entity_id")]
    public string EntityId { get; set; } = "";

    [JsonPropertyName("steps")]
    public List<AgentStep> StepsField { get; set; } = new();

    [JsonPropertyName("provenance")]
    public List<AgentStep> ProvenanceField { get; set; } = new();

    [JsonIgnore]
    public List<AgentStep> Steps =>
        StepsField.Count > 0 ? StepsField : ProvenanceField;
}

/// <summary>Read-only Cypher result.</summary>
public class CypherResult
{
    [JsonPropertyName("columns")]
    public List<string> Columns { get; set; } = new();

    [JsonPropertyName("rows")]
    public List<Dictionary<string, object?>> Rows { get; set; } = new();

    [JsonPropertyName("stats")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public Dictionary<string, object?>? Stats { get; set; }

    /// <summary>The offset of this page's first row (hosted service).</summary>
    [JsonPropertyName("offset")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public int? Offset { get; set; }

    /// <summary>Rows exist past this page (hosted service).</summary>
    [JsonPropertyName("has_more")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? HasMore { get; set; }

    /// <summary>
    /// The offset of the next page; null when there is none, or when it is past
    /// the deepest row that NAMS serves (10,000).
    /// </summary>
    [JsonPropertyName("next_offset")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public int? NextOffset { get; set; }
}

/// <summary>An API key descriptor.</summary>
public class ApiKey
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("label")] public string Label { get; set; } = "";

    /// <summary>Set on a key that <c>CreateApiKeyAsync</c> returns.</summary>
    [JsonPropertyName("category")]
    [JsonConverter(typeof(LowercaseEnumConverter<ApiKeyCategory>))]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public ApiKeyCategory? Category { get; set; }

    /// <summary>Empty for a legacy key, which NAMS treats as holding every scope.</summary>
    [JsonPropertyName("scopes")] public List<string> Scopes { get; set; } = new();

    /// <summary>The workspace a workspace key is bound to; null or empty for an admin key.</summary>
    [JsonPropertyName("workspace_id")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? WorkspaceId { get; set; }

    [JsonPropertyName("created_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? CreatedAt { get; set; }

    [JsonPropertyName("expires_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? ExpiresAt { get; set; }

    [JsonPropertyName("revoked_at")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? RevokedAt { get; set; }

    /// <summary>The plaintext key: present only when the key is created, rotated or revealed.</summary>
    [JsonPropertyName("key")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Key { get; set; }
}

/// <summary>Returned by RefreshAccessTokenAsync.</summary>
public class AccessTokenPair
{
    [JsonPropertyName("access_token")] public string AccessToken { get; set; } = "";
    [JsonPropertyName("refresh_token")] public string RefreshToken { get; set; } = "";
    /// <summary>The access token's lifetime in seconds. NAMS does not send it.</summary>
    [JsonPropertyName("expires_in")] public int? ExpiresIn { get; set; }
}
