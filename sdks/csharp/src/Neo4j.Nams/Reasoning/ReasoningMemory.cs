using System.Text.Json;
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

    public async Task<ReasoningTrace> StartTraceAsync(string sessionId, string task, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ReasoningTrace>("start_trace", new()
        {
            ["session_id"] = sessionId,
            ["task"] = task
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

    public async Task<ToolCall> RecordToolCallAsync(string stepId, string toolName, Dictionary<string, object?> arguments,
        object? result = null, ToolCallStatus status = ToolCallStatus.Success, int? durationMs = null,
        string? error = null, CancellationToken ct = default)
    {
        var response = await _transport.RequestAsync<ToolCall>("record_tool_call", new()
        {
            ["step_id"] = stepId,
            ["tool_name"] = toolName,
            ["arguments"] = arguments,
            ["result"] = result,
            ["status"] = status.ToWireString(),
            ["duration_ms"] = durationMs,
            ["error"] = error
        }, ct);
        return response!;
    }

    public async Task<ReasoningTrace> CompleteTraceAsync(string traceId, string? outcome = null, bool? success = null, CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<ReasoningTrace>("complete_trace", new()
        {
            ["trace_id"] = traceId,
            ["outcome"] = outcome,
            ["success"] = success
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
    /// <paramref name="offset"/> and has no cursor: read the next page from the
    /// offset plus the traces read while <see cref="TracePage.HasMore"/> is true.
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

    /// <param name="userId">Only the traces of this user's conversations, by exact match. REST only.</param>
    public async Task<List<ReasoningTrace>> GetSimilarTracesAsync(string task, int limit = 5, bool successOnly = true, string? userId = null,
        CancellationToken ct = default)
    {
        var result = await _transport.RequestAsync<List<ReasoningTrace>>("get_similar_traces", new()
        {
            ["task"] = task,
            ["limit"] = limit,
            ["success_only"] = successOnly,
            ["user_id"] = User.Param("GetSimilarTracesAsync", userId),
        }, ct);
        return result ?? new List<ReasoningTrace>();
    }

    // ---- Volume 5 / hosted-native ---------------------------------------

    /// <summary>Record one reasoning step under a conversation (hosted REACT model).</summary>
    public async Task<AgentStep> RecordStepAsync(string conversationId, string reasoning, string actionTaken, string? result = null, CancellationToken ct = default)
    {
        var step = await _transport.RequestAsync<AgentStep>("record_step", new()
        {
            ["conversation_id"] = conversationId,
            ["reasoning"] = reasoning,
            ["action_taken"] = actionTaken,
            ["result"] = result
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
