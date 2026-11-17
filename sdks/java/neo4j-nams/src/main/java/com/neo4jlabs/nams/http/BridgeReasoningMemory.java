package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.BridgeCalls.instant;
import static com.neo4jlabs.nams.http.RestCalls.nullToEmpty;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.http.EntityWire.BridgeEntity;
import com.neo4jlabs.nams.reasoning.*;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Reasoning memory over the TCK bridge protocol. */
final class BridgeReasoningMemory implements ReasoningMemory {
    private final MemoryClient client;
    private final BridgeCalls bridge;

    BridgeReasoningMemory(MemoryClient client, BridgeCalls bridge) {
        this.client = client;
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<ReasoningTrace> startTrace(UUID sessionId, String task) {
        return bridge.call(
                "startTrace", "start_trace", () -> new StartTrace(sessionId, task), TraceResponse.class, this::trace);
    }

    @Override
    public CompletableFuture<ReasoningStep> addStep(UUID traceId, NewReasoningStep step) {
        return bridge.call(
                "addStep",
                "add_step",
                () -> new AddStep(traceId, step.thought(), step.action(), step.observation()),
                StepResponse.class,
                this::step);
    }

    @Override
    public CompletableFuture<ReasoningTrace> completeTrace(UUID traceId, TraceCompletion completion) {
        return bridge.call(
                "completeTrace",
                "complete_trace",
                () -> new CompleteTrace(traceId, completion.outcome(), completion.success()),
                TraceResponse.class,
                this::trace);
    }

    @Override
    public CompletableFuture<Optional<ReasoningTrace>> getTraceWithSteps(UUID traceId) {
        return bridge.call(
                "getTraceWithSteps",
                "get_trace_with_steps",
                () -> new TraceRequest(traceId),
                TraceResponse.class,
                trace -> Optional.ofNullable(trace).map(this::trace));
    }

    @Override
    public CompletableFuture<List<ReasoningTrace>> listTraces(ListTraces request) {
        return bridge.call(
                "listTraces",
                "list_traces",
                () -> new ListTracesRequest(request.sessionId(), request.limit()),
                TraceResponse[].class,
                this::traces);
    }

    @Override
    public CompletableFuture<List<ToolStats>> getToolStats(String toolName) {
        return bridge.call(
                "getToolStats",
                "get_tool_stats",
                () -> new ToolStatsRequest(toolName),
                ToolStatsResponse[].class,
                response -> Arrays.stream(response)
                        .map(stats -> new ToolStats(
                                stats.name(),
                                orZero(stats.total_calls()),
                                orZero(stats.successful_calls()),
                                orZero(stats.failed_calls()),
                                stats.success_rate() == null ? 0 : stats.success_rate(),
                                stats.avg_duration_ms()))
                        .toList());
    }

    @Override
    public CompletableFuture<List<ReasoningTrace>> getSimilarTraces(String task, int limit, boolean successOnly) {
        return bridge.call(
                "getSimilarTraces",
                "get_similar_traces",
                () -> new SimilarTraces(task, limit, successOnly),
                TraceResponse[].class,
                this::traces);
    }

    @Override
    public CompletableFuture<AgentStep> recordStep(UUID conversationId, NewAgentStep step) {
        return bridge.call(
                "recordStep",
                "record_step",
                () -> new RecordStep(conversationId, step.reasoning(), step.actionTaken(), step.result()),
                AgentStepResponse.class,
                this::agentStep);
    }

    @Override
    public CompletableFuture<List<AgentStep>> listSteps(UUID conversationId) {
        return bridge.call(
                "listSteps",
                "list_steps",
                () -> new ConversationRequest(conversationId),
                AgentStepResponse[].class,
                response -> Arrays.stream(response).map(this::agentStep).toList());
    }

    /**
     * Sends the input as the bridge's {@code arguments}, which must be a JSON
     * object, and the output as its {@code result}, which must be JSON.
     */
    @Override
    public CompletableFuture<ToolCall> recordToolCall(UUID stepId, NewToolCall call) {
        return bridge.call(
                "recordToolCall",
                "record_tool_call",
                () -> new RecordToolCall(
                        stepId,
                        call.toolName(),
                        arguments(call.input()),
                        call.output() == null ? null : bridge.json(call.output()),
                        call.status(),
                        call.duration() == null ? null : call.duration().toMillis(),
                        call.error()),
                ToolCallResponse.class,
                response -> toolCall(response, stepId));
    }

    @Override
    public CompletableFuture<ConversationTrace> getTraceByConversation(UUID conversationId) {
        return bridge.call(
                "getTraceByConversation",
                "get_trace_by_conversation",
                () -> new ConversationRequest(conversationId),
                ConversationTraceResponse.class,
                response -> new ConversationTrace(
                        response.conversation_id() == null ? conversationId : response.conversation_id(),
                        nullToEmpty(response.steps()).stream()
                                .map(this::agentStep)
                                .toList(),
                        nullToEmpty(response.tool_calls()).stream()
                                .map(call -> toolCall(call, null))
                                .toList()));
    }

    @Override
    public CompletableFuture<AgentStepExplanation> explainStep(UUID stepId) {
        return bridge.call(
                "explainStep",
                "explain_step",
                () -> new StepRequest(stepId),
                ExplanationResponse.class,
                response -> new AgentStepExplanation(
                        new AgentStep(
                                client,
                                response.id(),
                                response.conversation_id(),
                                response.reasoning(),
                                response.action_taken(),
                                response.result(),
                                instant(response.created_at())),
                        nullToEmpty(response.tool_calls()).stream()
                                .map(call -> toolCall(call, response.id()))
                                .toList(),
                        nullToEmpty(response.influenced_entities()).stream()
                                .map(BridgeEntity::entity)
                                .toList()));
    }

    /** The TCK names the steps {@code steps}; the hosted service names them {@code provenance}. */
    @Override
    public CompletableFuture<EntityProvenance> getEntityProvenance(UUID entityId) {
        return bridge.call(
                "getEntityProvenance",
                "get_entity_provenance",
                () -> new EntityRequest(entityId),
                ProvenanceResponse.class,
                response -> new EntityProvenance(
                        response.entity_id() == null ? entityId : response.entity_id(),
                        nullToEmpty(response.steps() != null ? response.steps() : response.provenance()).stream()
                                .map(this::agentStep)
                                .toList()));
    }

    private Object arguments(String input) {
        var arguments = bridge.json(input);
        if (!(arguments instanceof Map)) {
            throw new IllegalArgumentException("the bridge needs tool call input that is a JSON object");
        }
        return arguments;
    }

    private List<ReasoningTrace> traces(TraceResponse[] traces) {
        return Arrays.stream(traces).map(this::trace).toList();
    }

    private ReasoningTrace trace(TraceResponse trace) {
        return new ReasoningTrace(
                trace.id(),
                trace.session_id(),
                trace.task(),
                nullToEmpty(trace.steps()).stream().map(this::step).toList(),
                trace.outcome(),
                trace.success(),
                instant(trace.started_at()),
                instant(trace.completed_at()));
    }

    private ReasoningStep step(StepResponse step) {
        return new ReasoningStep(
                step.id(),
                step.trace_id(),
                step.step_number() == null ? 0 : step.step_number(),
                step.thought(),
                step.action(),
                step.observation(),
                nullToEmpty(step.tool_calls()).stream()
                        .map(call -> toolCall(call, step.id()))
                        .toList());
    }

    private AgentStep agentStep(AgentStepResponse step) {
        Objects.requireNonNull(step, "step");
        return new AgentStep(
                client,
                step.id(),
                step.conversation_id(),
                step.reasoning(),
                step.action_taken(),
                step.result(),
                instant(step.created_at()));
    }

    /** The TCK sends no step ID on a Tool Call inside a step, so the step's own ID is used. */
    private ToolCall toolCall(ToolCallResponse call, UUID stepId) {
        Objects.requireNonNull(call, "tool call");
        return new ToolCall(
                call.id(),
                call.step_id() != null ? call.step_id() : stepId,
                call.tool_name(),
                call.arguments() == null ? null : bridge.text(call.arguments()),
                call.result() == null ? null : bridge.text(call.result()),
                call.status(),
                call.duration_ms() == null ? null : Duration.ofMillis(call.duration_ms()),
                null,
                call.error());
    }

    private static long orZero(Long value) {
        return value == null ? 0 : value;
    }

    private record StartTrace(UUID session_id, String task) {}

    private record AddStep(UUID trace_id, String thought, String action, String observation) {}

    private record CompleteTrace(UUID trace_id, String outcome, Boolean success) {}

    private record TraceRequest(UUID trace_id) {}

    private record ListTracesRequest(UUID session_id, int limit) {}

    private record ToolStatsRequest(String tool_name) {}

    private record SimilarTraces(String task, int limit, boolean success_only) {}

    private record RecordStep(UUID conversation_id, String reasoning, String action_taken, String result) {}

    private record ConversationRequest(UUID conversation_id) {}

    private record StepRequest(UUID step_id) {}

    private record EntityRequest(UUID entity_id) {}

    private record RecordToolCall(
            UUID step_id,
            String tool_name,
            Object arguments,
            Object result,
            ToolCallStatus status,
            Long duration_ms,
            String error) {}

    private record ToolCallResponse(
            UUID id,
            UUID step_id,
            String tool_name,
            Object arguments,
            Object result,
            ToolCallStatus status,
            Long duration_ms,
            String error) {}

    private record StepResponse(
            UUID id,
            UUID trace_id,
            Integer step_number,
            String thought,
            String action,
            String observation,
            List<ToolCallResponse> tool_calls) {}

    private record TraceResponse(
            UUID id,
            UUID session_id,
            String task,
            List<StepResponse> steps,
            String outcome,
            Boolean success,
            String started_at,
            String completed_at) {}

    private record ToolStatsResponse(
            String name,
            Long total_calls,
            Long successful_calls,
            Long failed_calls,
            Double success_rate,
            Double avg_duration_ms) {}

    private record AgentStepResponse(
            UUID id, UUID conversation_id, String reasoning, String action_taken, String result, String created_at) {}

    private record ConversationTraceResponse(
            UUID conversation_id, List<AgentStepResponse> steps, List<ToolCallResponse> tool_calls) {}

    private record ExplanationResponse(
            UUID id,
            UUID conversation_id,
            String reasoning,
            String action_taken,
            String result,
            String created_at,
            List<ToolCallResponse> tool_calls,
            List<BridgeEntity> influenced_entities) {}

    private record ProvenanceResponse(
            UUID entity_id, List<AgentStepResponse> steps, List<AgentStepResponse> provenance) {}
}
