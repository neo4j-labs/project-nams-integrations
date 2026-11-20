using System.Text.Json;
using Neo4j.Nams.Errors;
using Neo4j.Nams.Models;
using Neo4j.Nams.ShortTerm;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.Reasoning;

/// <summary>Reasoning (trace / step / tool call / provenance) memory operations.</summary>
public class ReasoningMemory
{
    private readonly ITransport _transport;

    internal ReasoningMemory(ITransport transport) { _transport = transport; }

    // ---- Silver tier (bridge) -------------------------------------------

    /// <summary>
    /// Starts a trace for a task in a session. <paramref name="metadata"/> and
    /// <paramref name="triggeredByMessageId"/>, the message that started the
    /// trace, are REST only: the bridge throws
    /// <see cref="System.NotSupportedException"/> for either before any request.
    /// </summary>
    public async Task<ReasoningTrace> StartTraceAsync(string sessionId, string task,
        Dictionary<string, string>? metadata = null, string? triggeredByMessageId = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ReasoningTrace>("start_trace", new()
        {
            ["session_id"] = sessionId,
            ["task"] = task,
            ["metadata"] = metadata,
            ["triggered_by_message_id"] = triggeredByMessageId,
        }, ct);
        return result!;
    }

    /// <summary>
    /// Adds the next step of a trace. On REST, NAMS requires a thought and an
    /// action: a step without either, or with either empty, throws
    /// <see cref="Errors.ValidationException"/> before any request.
    /// </summary>
    public async Task<ReasoningStep> AddStepAsync(string traceId, string? thought = null, string? action = null, string? observation = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ReasoningStep>("add_step", new()
        {
            ["trace_id"] = traceId,
            ["thought"] = thought,
            ["action"] = action,
            ["observation"] = observation
        }, ct);
        return result!;
    }

    /// <summary>
    /// Records a tool call of a step. <paramref name="messageId"/>, the message
    /// that triggered the call, and <paramref name="touchedEntityIds"/>, the
    /// entities it touched, are REST only: the bridge throws
    /// <see cref="System.NotSupportedException"/> for either before any request.
    /// </summary>
    public async Task<ToolCall> RecordToolCallAsync(string stepId, string toolName, Dictionary<string, object?> arguments,
        object? result = null, ToolCallStatus status = ToolCallStatus.Success, int? durationMs = null,
        string? error = null, string? messageId = null, IEnumerable<string>? touchedEntityIds = null,
        CancellationToken ct = default)
    {
        var response = await _transport.RequestAsync<ToolCall>("record_tool_call", new()
        {
            ["step_id"] = stepId,
            ["tool_name"] = toolName,
            ["arguments"] = arguments,
            ["result"] = result,
            ["status"] = status.ToWireString(),
            ["duration_ms"] = durationMs,
            ["error"] = error,
            ["message_id"] = messageId,
            ["touched_entity_ids"] = touchedEntityIds?.ToList(),
        }, ct);
        return response!;
    }

    /// <summary>
    /// Completes a trace. <paramref name="errorKind"/>, an indexable error
    /// category, <paramref name="metrics"/> and <paramref name="relatedEntityIds"/>,
    /// recorded from the trace's last step, are REST only: the bridge throws
    /// <see cref="System.NotSupportedException"/> for any of them before any
    /// request. A metric that is NaN or infinite throws
    /// <see cref="ValidationException"/> before any request.
    /// </summary>
    public async Task<ReasoningTrace> CompleteTraceAsync(string traceId, string? outcome = null, bool? success = null,
        string? errorKind = null, Dictionary<string, double>? metrics = null, IEnumerable<string>? relatedEntityIds = null,
        CancellationToken ct = default)
    {
        foreach (var (key, value) in metrics ?? new Dictionary<string, double>())
        {
            if (!double.IsFinite(value))
                throw new ValidationException($"CompleteTraceAsync: metric \"{key}\" must be a finite number");
        }
        var result = await _transport.RequestAsync<ReasoningTrace>("complete_trace", new()
        {
            ["trace_id"] = traceId,
            ["outcome"] = outcome,
            ["success"] = success,
            ["error_kind"] = errorKind,
            ["metrics"] = metrics,
            ["related_entity_ids"] = relatedEntityIds?.ToList(),
        }, ct);
        return result!;
    }

    public async Task<ReasoningTrace?> GetTraceWithStepsAsync(string traceId, CancellationToken ct = default)
    {
        return await _transport.RequestAsync<ReasoningTrace>("get_trace_with_steps", new() { ["trace_id"] = traceId }, ct);
    }

    /// <summary>
    /// One page of traces, newest first, each with its steps and their tool
    /// calls. On REST NAMS sends no tool output, which
    /// <see cref="GetTraceWithStepsAsync"/> reads; it returns
    /// <paramref name="limit"/> traces (20 by default, 100 at most) from
    /// <paramref name="offset"/> (REST only) and has no cursor: read the next page
    /// from the offset plus the traces read while <see cref="TracePage.HasMore"/>
    /// is true. On the bridge an offset throws <see cref="NotSupportedException"/>,
    /// before any request.
    /// With <paramref name="userId"/> (REST only), only the traces of that
    /// user's conversations; on the bridge a user throws
    /// <see cref="NotSupportedException"/>, and a blank one throws
    /// <see cref="Errors.ValidationException"/>, before any request.
    /// </summary>
    public async Task<TracePage> ListTracesAsync(
        string? sessionId = null, int? limit = null, int? offset = null, string? userId = null,
        CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<JsonElement>("list_traces", new()
        {
            ["session_id"] = sessionId,
            ["limit"] = limit,
            ["offset"] = offset,
            ["user_id"] = User.Param("ListTracesAsync", userId),
        }, ct);
        // REST answers with a page; the bridge with the traces alone.
        return result.ValueKind switch
        {
            JsonValueKind.Array => new TracePage { Traces = result.Deserialize<List<ReasoningTrace>>()! },
            JsonValueKind.Object => result.Deserialize<TracePage>()!,
            _ => new TracePage(),
        };
    }

    public async Task<List<ToolStats>> GetToolStatsAsync(string? toolName = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<ToolStats>>("get_tool_stats", new()
        {
            ["tool_name"] = toolName
        }, ct);
        return result ?? new List<ToolStats>();
    }

    /// <summary>
    /// Traces for tasks like this one. <paramref name="minScore"/> drops vector
    /// hits below it, 0 to 1, and <paramref name="sessionId"/> keeps one
    /// session's traces; both are REST only: the bridge throws
    /// <see cref="System.NotSupportedException"/> for either before any request.
    /// </summary>
    /// <param name="userId">Only the traces of this user's conversations, by exact match. REST only.</param>
    public async Task<List<ReasoningTrace>> GetSimilarTracesAsync(string task, int limit = 5, bool successOnly = true,
        double? minScore = null, string? sessionId = null, string? userId = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<ReasoningTrace>>("get_similar_traces", new()
        {
            ["task"] = task,
            ["limit"] = limit,
            ["success_only"] = successOnly,
            ["min_score"] = minScore,
            ["session_id"] = sessionId,
            ["user_id"] = User.Param("GetSimilarTracesAsync", userId),
        }, ct);
        return result ?? new List<ReasoningTrace>();
    }

    /// <summary>
    /// Steps like the query, each with its score and its trace's task, outcome
    /// and success. NAMS ranks the steps by similarity when its embedding
    /// service answers, and otherwise matches the text of their thought, action
    /// and observation. <paramref name="limit"/> is 1 to 50 (NAMS's default is
    /// 10), <paramref name="successOnly"/> leaves out a step recorded without a
    /// trace, and <paramref name="minScore"/> drops vector hits below it. REST
    /// only: the bridge throws <see cref="System.NotSupportedException"/> before
    /// any request.
    /// </summary>
    /// <param name="userId">Only the steps of this user's conversations, by exact match.</param>
    public async Task<List<StepMatch>> SearchStepsAsync(string query, int? limit = null, bool? successOnly = null,
        double? minScore = null, string? userId = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<StepMatch>>("search_steps", new()
        {
            ["query"] = query,
            ["limit"] = limit,
            ["success_only"] = successOnly,
            ["min_score"] = minScore,
            ["user_id"] = User.Param("SearchStepsAsync", userId),
        }, ct);
        return result ?? new List<StepMatch>();
    }

    /// <summary>
    /// Records the message that started a trace, for a trace started before the
    /// message was known. REST only: the bridge throws
    /// <see cref="System.NotSupportedException"/> before any request.
    /// </summary>
    public async Task LinkTraceToMessageAsync(string traceId, string messageId, CancellationToken ct = default)
    {
        await _transport.RequestAsync<object>("link_trace_to_message", new()
        {
            ["trace_id"] = traceId,
            ["message_id"] = messageId,
        }, ct);
    }

    // ---- Volume 5 / hosted-native ---------------------------------------

    /// <summary>
    /// Record one reasoning step under a conversation (hosted REACT model).
    /// <paramref name="traceId"/> records it as that trace's next step; it and
    /// <paramref name="metadata"/> are REST only: the bridge throws
    /// <see cref="System.NotSupportedException"/> for either before any request.
    /// </summary>
    public async Task<AgentStep> RecordStepAsync(string conversationId, string reasoning, string actionTaken, string? result = null,
        string? traceId = null, Dictionary<string, string>? metadata = null, CancellationToken ct = default)
    {
        var step = await _transport.RequestAsync<AgentStep>("record_step", new()
        {
            ["conversation_id"] = conversationId,
            ["trace_id"] = traceId,
            ["reasoning"] = reasoning,
            ["action_taken"] = actionTaken,
            ["result"] = result,
            ["metadata"] = metadata,
        }, ct);
        return step!;
    }

    public async Task<List<AgentStep>> ListStepsAsync(string conversationId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<AgentStep>>("list_steps", new()
        {
            ["conversation_id"] = conversationId
        }, ct);
        return result ?? new List<AgentStep>();
    }

    public async Task<AgentStepExplanation> ExplainStepAsync(string stepId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<AgentStepExplanation>("explain_step", new() { ["step_id"] = stepId }, ct);
        return result!;
    }

    public async Task<ConversationTrace> GetTraceByConversationAsync(string conversationId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ConversationTrace>("get_trace_by_conversation", new()
        {
            ["conversation_id"] = conversationId
        }, ct);
        return result ?? new ConversationTrace { ConversationId = conversationId };
    }

    public async Task<EntityProvenance> GetEntityProvenanceAsync(string entityId, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<EntityProvenance>("get_entity_provenance", new() { ["entity_id"] = entityId }, ct);
        return result ?? new EntityProvenance { EntityId = entityId };
    }
}
