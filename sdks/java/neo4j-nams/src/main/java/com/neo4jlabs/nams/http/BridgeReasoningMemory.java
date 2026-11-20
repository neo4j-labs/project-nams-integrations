package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.BridgeCalls.instant;
import static com.neo4jlabs.nams.http.RestCalls.nullToEmpty;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.http.EntityWire.BridgeEntity;
import com.neo4jlabs.nams.reasoning.AgentStep;
import com.neo4jlabs.nams.reasoning.AgentStepExplanation;
import com.neo4jlabs.nams.reasoning.ConversationTrace;
import com.neo4jlabs.nams.reasoning.EntityProvenance;
import com.neo4jlabs.nams.reasoning.ListTraces;
import com.neo4jlabs.nams.reasoning.NewAgentStep;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import com.neo4jlabs.nams.reasoning.NewReasoningTrace;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.reasoning.ReasoningMemory;
import com.neo4jlabs.nams.reasoning.ReasoningStep;
import com.neo4jlabs.nams.reasoning.ReasoningTrace;
import com.neo4jlabs.nams.reasoning.StepMatch;
import com.neo4jlabs.nams.reasoning.StepSearch;
import com.neo4jlabs.nams.reasoning.ToolCall;
import com.neo4jlabs.nams.reasoning.ToolCallStatus;
import com.neo4jlabs.nams.reasoning.ToolStats;
import com.neo4jlabs.nams.reasoning.TraceCompletion;
import com.neo4jlabs.nams.reasoning.TracePage;
import com.neo4jlabs.nams.reasoning.TraceSearch;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Reasoning memory over the TCK bridge protocol, which has no step search, no link from a trace to its message, and
 * none of the parts that only the hosted service takes: each fails with {@code NotSupportedException} before any
 * request.
 */
final class BridgeReasoningMemory implements ReasoningMemory {
    private final MemoryClient client;
    private final BridgeCalls bridge;

    BridgeReasoningMemory(MemoryClient client, BridgeCalls bridge) {
        this.client = client;
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<ReasoningTrace> startTrace(UUID sessionId, NewReasoningTrace trace) {
        if (!trace.metadata().isEmpty()) {
            return restOnlyPart("startTrace", "metadata");
        }
        if (trace.triggeredByMessageId() != null) {
            return restOnlyPart("startTrace", "triggeredByMessageId");
        }
        return bridge.call(
                "startTrace",
                "start_trace",
                () -> new StartTrace(sessionId, trace.task()),
                TraceResponse.class,
                this::trace);
    }

    @Override
    public CompletableFuture<Void> linkTraceToMessage(UUID traceId, UUID messageId) {
        return bridge.notSupported("linkTraceToMessage");
    }

    @Override
    public CompletableFuture<List<StepMatch>> searchSteps(StepSearch search) {
        return bridge.notSupported("searchSteps");
    }

    private <T> CompletableFuture<T> restOnlyPart(String operation, String part) {
        return bridge.notSupported(
                operation, operation + " takes no " + part + " on the bridge transport: it is REST-only");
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
        if (completion.errorKind() != null) {
            return restOnlyPart("completeTrace", "errorKind");
        }
        if (!completion.metrics().isEmpty()) {
            return restOnlyPart("completeTrace", "metrics");
        }
        if (!completion.relatedEntityIds().isEmpty()) {
            return restOnlyPart("completeTrace", "relatedEntityIds");
        }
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

    /** The bridge protocol's list_traces takes no offset and reports no more pages. */
    @Override
    public CompletableFuture<TracePage> listTraces(ListTraces request) {
        if (request.userId() != null) {
            return bridge.notSupported("listTraces", UserScope.notSupportedOnTheBridge("listTraces"));
        }
        return bridge.call(
                "listTraces",
                "list_traces",
                () -> new ListTracesRequest(request.sessionId(), request.limit()),
                TraceResponse[].class,
                response -> new TracePage(traces(response), false));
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
                                orZero(stats.totalCalls()),
                                orZero(stats.successfulCalls()),
                                orZero(stats.failedCalls()),
                                stats.successRate() == null ? 0 : stats.successRate(),
                                stats.avgDurationMs(),
                                null))
                        .toList());
    }

    @Override
    public CompletableFuture<List<ReasoningTrace>> getSimilarTraces(TraceSearch search) {
        if (search.userId() != null) {
            return bridge.notSupported("getSimilarTraces", UserScope.notSupportedOnTheBridge("getSimilarTraces"));
        }
        if (search.minScore() != null) {
            return restOnlyPart("getSimilarTraces", "minScore");
        }
        if (search.sessionId() != null) {
            return restOnlyPart("getSimilarTraces", "sessionId");
        }
        return bridge.call(
                "getSimilarTraces",
                "get_similar_traces",
                () -> new SimilarTraces(search.task(), search.limit(), search.successOnly()),
                TraceResponse[].class,
                this::traces);
    }

    @Override
    public CompletableFuture<AgentStep> recordStep(UUID conversationId, NewAgentStep step) {
        if (step.traceId() != null) {
            return restOnlyPart("recordStep", "traceId");
        }
        if (!step.metadata().isEmpty()) {
            return restOnlyPart("recordStep", "metadata");
        }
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
        if (call.messageId() != null) {
            return restOnlyPart("recordToolCall", "messageId");
        }
        if (!call.touchedEntityIds().isEmpty()) {
            return restOnlyPart("recordToolCall", "touchedEntityIds");
        }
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
                        response.conversationId() == null ? conversationId : response.conversationId(),
                        nullToEmpty(response.steps()).stream()
                                .map(this::agentStep)
                                .toList(),
                        nullToEmpty(response.toolCalls()).stream()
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
                                response.conversationId(),
                                response.reasoning(),
                                response.actionTaken(),
                                response.result(),
                                instant(response.createdAt())),
                        nullToEmpty(response.toolCalls()).stream()
                                .map(call -> toolCall(call, response.id()))
                                .toList(),
                        nullToEmpty(response.influencedEntities()).stream()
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
                        response.entityId() == null ? entityId : response.entityId(),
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
                trace.sessionId(),
                trace.task(),
                nullToEmpty(trace.steps()).stream().map(this::step).toList(),
                trace.outcome(),
                trace.success(),
                instant(trace.startedAt()),
                instant(trace.completedAt()));
    }

    private ReasoningStep step(StepResponse step) {
        return new ReasoningStep(
                step.id(),
                step.traceId(),
                step.stepNumber() == null ? 0 : step.stepNumber(),
                step.thought(),
                step.action(),
                step.observation(),
                nullToEmpty(step.toolCalls()).stream()
                        .map(call -> toolCall(call, step.id()))
                        .toList());
    }

    private AgentStep agentStep(AgentStepResponse step) {
        Objects.requireNonNull(step, "step");
        return new AgentStep(
                client,
                step.id(),
                step.conversationId(),
                step.reasoning(),
                step.actionTaken(),
                step.result(),
                instant(step.createdAt()));
    }

    /** The TCK sends no step ID on a Tool Call inside a step, so the step's own ID is used. */
    private ToolCall toolCall(ToolCallResponse call, UUID stepId) {
        Objects.requireNonNull(call, "tool call");
        return new ToolCall(
                call.id(),
                call.stepId() != null ? call.stepId() : stepId,
                call.toolName(),
                call.arguments() == null ? null : bridge.text(call.arguments()),
                call.result() == null ? null : bridge.text(call.result()),
                call.status(),
                call.durationMs() == null ? null : Duration.ofMillis(call.durationMs()),
                null,
                call.error());
    }

    private static long orZero(Long value) {
        return value == null ? 0 : value;
    }

    private record StartTrace(@JsonProperty("session_id") UUID sessionId, String task) {}

    private record AddStep(@JsonProperty("trace_id") UUID traceId, String thought, String action, String observation) {}

    private record CompleteTrace(@JsonProperty("trace_id") UUID traceId, String outcome, Boolean success) {}

    private record TraceRequest(@JsonProperty("trace_id") UUID traceId) {}

    private record ListTracesRequest(
            @JsonProperty("session_id") UUID sessionId, Integer limit) {}

    private record ToolStatsRequest(
            @JsonProperty("tool_name") String toolName) {}

    private record SimilarTraces(
            String task,
            int limit,
            @JsonProperty("success_only") boolean successOnly) {}

    private record RecordStep(
            @JsonProperty("conversation_id") UUID conversationId,
            String reasoning,
            @JsonProperty("action_taken") String actionTaken,
            String result) {}

    private record ConversationRequest(
            @JsonProperty("conversation_id") UUID conversationId) {}

    private record StepRequest(@JsonProperty("step_id") UUID stepId) {}

    private record EntityRequest(@JsonProperty("entity_id") UUID entityId) {}

    private record RecordToolCall(
            @JsonProperty("step_id") UUID stepId,
            @JsonProperty("tool_name") String toolName,
            Object arguments,
            Object result,
            ToolCallStatus status,
            @JsonProperty("duration_ms") Long durationMs,
            String error) {}

    private record ToolCallResponse(
            UUID id,
            @JsonProperty("step_id") UUID stepId,
            @JsonProperty("tool_name") String toolName,
            Object arguments,
            Object result,
            ToolCallStatus status,
            @JsonProperty("duration_ms") Long durationMs,
            String error) {}

    private record StepResponse(
            UUID id,
            @JsonProperty("trace_id") UUID traceId,
            @JsonProperty("step_number") Integer stepNumber,
            String thought,
            String action,
            String observation,
            @JsonProperty("tool_calls") List<ToolCallResponse> toolCalls) {}

    private record TraceResponse(
            UUID id,
            @JsonProperty("session_id") UUID sessionId,
            String task,
            List<StepResponse> steps,
            String outcome,
            Boolean success,
            @JsonProperty("started_at") String startedAt,
            @JsonProperty("completed_at") String completedAt) {}

    private record ToolStatsResponse(
            String name,
            @JsonProperty("total_calls") Long totalCalls,
            @JsonProperty("successful_calls") Long successfulCalls,
            @JsonProperty("failed_calls") Long failedCalls,
            @JsonProperty("success_rate") Double successRate,
            @JsonProperty("avg_duration_ms") Double avgDurationMs) {}

    private record AgentStepResponse(
            UUID id,
            @JsonProperty("conversation_id") UUID conversationId,
            String reasoning,
            @JsonProperty("action_taken") String actionTaken,
            String result,
            @JsonProperty("created_at") String createdAt) {}

    private record ConversationTraceResponse(
            @JsonProperty("conversation_id") UUID conversationId,
            List<AgentStepResponse> steps,
            @JsonProperty("tool_calls") List<ToolCallResponse> toolCalls) {}

    private record ExplanationResponse(
            UUID id,
            @JsonProperty("conversation_id") UUID conversationId,
            String reasoning,
            @JsonProperty("action_taken") String actionTaken,
            String result,
            @JsonProperty("created_at") String createdAt,

            @JsonProperty("tool_calls") List<ToolCallResponse> toolCalls,
            @JsonProperty("influenced_entities") List<BridgeEntity> influencedEntities) {}

    private record ProvenanceResponse(
            @JsonProperty("entity_id") UUID entityId,
            List<AgentStepResponse> steps,
            List<AgentStepResponse> provenance) {}
}
