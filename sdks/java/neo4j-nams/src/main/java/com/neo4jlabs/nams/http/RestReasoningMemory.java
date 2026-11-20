package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.RestCalls.instant;
import static com.neo4jlabs.nams.http.RestCalls.nullToEmpty;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.entity.Entity;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/** Reasoning memory over the hosted REST API. */
final class RestReasoningMemory implements ReasoningMemory {
    private final MemoryClient client;
    private final RestCalls rest;

    RestReasoningMemory(MemoryClient client, RestCalls rest) {
        this.client = client;
        this.rest = rest;
    }

    /** The service's Conversation is the TCK trace's Session; metadata that is empty is not sent. */
    @Override
    public CompletableFuture<ReasoningTrace> startTrace(UUID sessionId, NewReasoningTrace trace) {
        return rest.post(
                "startTrace",
                "/reasoning/traces",
                Map.of(),
                new StartTraceRequest(
                        sessionId, trace.task(), emptyToNull(trace.metadata()), trace.triggeredByMessageId()),
                TraceResponse.class,
                RestReasoningMemory::trace);
    }

    /** The service answers with the trace and the message, which the call does not read. */
    @Override
    public CompletableFuture<Void> linkTraceToMessage(UUID traceId, UUID messageId) {
        return rest.put(
                "linkTraceToMessage",
                "/reasoning/traces/{traceId}/message",
                Map.of("traceId", traceId),
                new LinkTraceToMessageRequest(messageId),
                null,
                ignored -> null);
    }

    /**
     * The service takes the thought as {@code reasoning}, the action as {@code actionTaken} and the observation as
     * {@code result}, and requires the first two.
     */
    @Override
    public CompletableFuture<ReasoningStep> addStep(UUID traceId, NewReasoningStep step) {
        requireText(step.thought(), "thought");
        requireText(step.action(), "action");
        return rest.post(
                "addStep",
                "/reasoning/steps",
                Map.of(),
                new AddStepRequest(traceId, step.thought(), step.action(), step.observation()),
                TraceStepResponse.class,
                RestReasoningMemory::traceStep);
    }

    private static void requireText(String value, String part) {
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("addStep needs a " + part + " on the REST transport: NAMS requires it");
        }
    }

    @Override
    public CompletableFuture<ReasoningTrace> completeTrace(UUID traceId, TraceCompletion completion) {
        return rest.post(
                "completeTrace",
                "/reasoning/traces/{traceId}/complete",
                Map.of("traceId", traceId),
                new CompleteTraceRequest(
                        completion.outcome(),
                        completion.success(),
                        completion.errorKind(),
                        emptyToNull(completion.metrics()),
                        emptyToNull(completion.relatedEntityIds())),
                TraceResponse.class,
                RestReasoningMemory::trace);
    }

    /** A trace the service does not find is empty, as the bridge answers. */
    @Override
    public CompletableFuture<Optional<ReasoningTrace>> getTraceWithSteps(UUID traceId) {
        return rest.find(
                "getTraceWithSteps",
                "/reasoning/traces/{traceId}",
                Map.of("traceId", traceId),
                TraceResponse.class,
                RestReasoningMemory::trace);
    }

    /** The service's Conversation is the TCK trace's Session; a limit or offset that is not given is not sent. */
    @Override
    public CompletableFuture<TracePage> listTraces(ListTraces request) {
        var variables = new LinkedHashMap<String, Object>();
        request.getSessionId().ifPresent(sessionId -> variables.put("conversationId", sessionId));
        request.getLimit().ifPresent(limit -> variables.put("limit", limit));
        request.getOffset().ifPresent(offset -> variables.put("offset", offset));
        request.getUserId().ifPresent(userId -> variables.put("userId", userId));
        var query = variables.keySet().stream()
                .map(name -> name + "={" + name + "}")
                .collect(Collectors.joining("&"));
        return rest.get(
                "listTraces",
                query.isEmpty() ? "/reasoning/traces" : "/reasoning/traces?" + query,
                variables,
                TraceListResponse.class,
                response -> new TracePage(
                        nullToEmpty(response.traces()).stream()
                                .map(RestReasoningMemory::trace)
                                .toList(),
                        Boolean.TRUE.equals(response.hasMore())));
    }

    @Override
    public CompletableFuture<List<ToolStats>> getToolStats(String toolName) {
        return rest.get(
                "getToolStats",
                toolName == null ? "/reasoning/tools/stats" : "/reasoning/tools/stats?toolName={toolName}",
                toolName == null ? Map.of() : Map.of("toolName", toolName),
                ToolStatsResponse.class,
                response -> nullToEmpty(response.tools()).stream()
                        .map(stats -> new ToolStats(
                                stats.name(),
                                stats.totalCalls(),
                                stats.successfulCalls(),
                                stats.failedCalls(),
                                stats.successRate(),
                                stats.avgDurationMs(),
                                instant(stats.lastUsedAt())))
                        .toList());
    }

    /** The service takes the task as {@code query}, and the Session as {@code conversationId}. */
    @Override
    public CompletableFuture<List<ReasoningTrace>> getSimilarTraces(TraceSearch search) {
        return rest.post(
                "getSimilarTraces",
                "/reasoning/traces/similar",
                Map.of(),
                new SimilarTracesRequest(
                        search.task(),
                        search.limit(),
                        search.successOnly(),
                        search.minScore(),
                        search.sessionId(),
                        search.userId()),
                SimilarTracesResponse.class,
                response -> nullToEmpty(response.traces()).stream()
                        .map(RestReasoningMemory::trace)
                        .toList());
    }

    /** Each match is a Reasoning Step, read as a trace's step, with what the search adds beside it. */
    @Override
    public CompletableFuture<List<StepMatch>> searchSteps(StepSearch search) {
        return rest.post(
                "searchSteps",
                "/reasoning/steps/search",
                Map.of(),
                new SearchStepsRequest(
                        search.query(), search.limit(), search.successOnly(), search.minScore(), search.userId()),
                StepSearchResponse.class,
                response -> nullToEmpty(response.steps()).stream()
                        .map(match -> new StepMatch(
                                traceStep(match.step()), match.score(), match.task(), match.outcome(), match.success()))
                        .toList());
    }

    /** The service lists steps without their Conversation, so each step takes the requested one. */
    @Override
    public CompletableFuture<List<AgentStep>> listSteps(UUID conversationId) {
        return rest.get(
                "listSteps",
                "/reasoning/steps?conversation_id={conversationId}",
                Map.of("conversationId", conversationId),
                StepsResponse.class,
                response -> nullToEmpty(response.steps()).stream()
                        .map(step -> conversationStep(step, conversationId))
                        .toList());
    }

    private AgentStep conversationStep(AgentStepResponse step, UUID conversationId) {
        return new AgentStep(
                client,
                step.id(),
                conversationId,
                step.reasoning(),
                step.actionTaken(),
                step.result(),
                instant(step.createdAt()),
                step.traceId(),
                step.stepNumber());
    }

    /**
     * The spec names the rows {@code steps} with an {@code id}; the service sends them as
     * {@code provenance}, one per step and Tool Call, with a {@code stepId}.
     */
    @Override
    public CompletableFuture<EntityProvenance> getEntityProvenance(UUID entityId) {
        return rest.get(
                "getEntityProvenance",
                "/reasoning/provenance/{entityId}",
                Map.of("entityId", entityId),
                ProvenanceResponse.class,
                response -> new EntityProvenance(
                        response.entityId() == null ? entityId : response.entityId(),
                        nullToEmpty(response.steps() != null ? response.steps() : response.provenance()).stream()
                                .map(step -> new AgentStep(
                                        client,
                                        step.id() != null ? step.id() : step.stepId(),
                                        step.conversationId(),
                                        step.reasoning(),
                                        step.actionTaken(),
                                        step.result(),
                                        instant(step.createdAt())))
                                .toList()));
    }

    /** Metadata that is empty is not sent. */
    @Override
    public CompletableFuture<AgentStep> recordStep(UUID conversationId, NewAgentStep step) {
        var body = new RecordStepRequest(
                conversationId,
                step.traceId(),
                step.reasoning(),
                step.actionTaken(),
                step.result(),
                emptyToNull(step.metadata()));
        return rest.post(
                "recordStep",
                "/reasoning/steps",
                Map.of(),
                body,
                RecordAgentStepResponse.class,
                response -> new AgentStep(
                        client,
                        response.id(),
                        response.conversationId(),
                        response.reasoning(),
                        response.actionTaken(),
                        response.result(),
                        null,
                        response.traceId(),
                        response.stepNumber()));
    }

    @Override
    public CompletableFuture<ToolCall> recordToolCall(UUID stepId, NewToolCall call) {
        var body = new RecordToolCallRequest(
                stepId,
                call.toolName(),
                call.input(),
                call.status(),
                call.output(),
                call.duration() == null ? null : call.duration().toMillis(),
                call.error(),
                call.messageId(),
                emptyToNull(call.touchedEntityIds()));
        return rest.post(
                "recordToolCall",
                "/reasoning/tool-calls",
                Map.of(),
                body,
                RecordToolCallResponse.class,
                response -> new ToolCall(
                        response.id(),
                        response.stepId(),
                        response.toolName(),
                        call.input(),
                        call.output(),
                        response.status(),
                        call.duration(),
                        null,
                        call.error()));
    }

    @Override
    public CompletableFuture<ConversationTrace> getTraceByConversation(UUID conversationId) {
        return rest.get(
                "getTraceByConversation",
                "/reasoning/trace/{conversationId}",
                Map.of("conversationId", conversationId),
                ConversationTraceResponse.class,
                response -> conversationTrace(conversationId, response));
    }

    @Override
    public CompletableFuture<AgentStepExplanation> explainStep(UUID stepId) {
        return rest.get(
                "explainStep",
                "/reasoning/explain/{stepId}",
                Map.of("stepId", stepId),
                AgentStepExplanationResponse.class,
                this::explanation);
    }

    private ConversationTrace conversationTrace(UUID requestedConversationId, ConversationTraceResponse response) {
        var conversationId = response.conversationId() == null ? requestedConversationId : response.conversationId();
        var steps = nullToEmpty(response.steps()).stream()
                .map(step -> conversationStep(step, conversationId))
                .toList();
        var toolCalls = nullToEmpty(response.toolCalls()).stream()
                .map(RestReasoningMemory::toolCall)
                .toList();
        return new ConversationTrace(conversationId, steps, toolCalls);
    }

    private AgentStepExplanation explanation(AgentStepExplanationResponse response) {
        var step = new AgentStep(
                client,
                response.id(),
                response.conversationId(),
                response.reasoning(),
                response.actionTaken(),
                response.result(),
                instant(response.createdAt()));
        var calls = nullToEmpty(response.toolCalls()).stream()
                .map(RestReasoningMemory::toolCall)
                .toList();
        var entities = nullToEmpty(response.influencedEntities()).stream()
                .map(entity -> new Entity(entity.id(), entity.name(), entity.type(), (String) null))
                .toList();
        return new AgentStepExplanation(step, calls, entities);
    }

    /**
     * A trace's Conversation is its Session, and a step's reasoning, action taken and result are its thought,
     * action and observation.
     */
    private static ReasoningTrace trace(TraceResponse response) {
        return new ReasoningTrace(
                response.id(),
                response.conversationId(),
                response.task(),
                nullToEmpty(response.steps()).stream()
                        .map(RestReasoningMemory::traceStep)
                        .toList(),
                response.outcome(),
                response.success(),
                instant(response.startedAt()),
                instant(response.completedAt()),
                response.userId(),
                response.errorKind(),
                response.metrics(),
                response.metadata(),
                response.score(),
                instant(response.updatedAt()));
    }

    private static ReasoningStep traceStep(TraceStepResponse step) {
        return new ReasoningStep(
                step.id(),
                step.traceId(),
                step.stepNumber() == null ? 0 : step.stepNumber(),
                step.reasoning(),
                step.actionTaken(),
                step.result(),
                nullToEmpty(step.toolCalls()).stream()
                        .map(RestReasoningMemory::toolCall)
                        .toList(),
                step.conversationId(),
                step.metadata(),
                instant(step.createdAt()));
    }

    private static ToolCall toolCall(ToolCallResponse response) {
        return new ToolCall(
                response.id(),
                response.stepId(),
                response.toolName(),
                response.input(),
                response.output(),
                response.status(),
                response.durationMs() == null ? null : Duration.ofMillis(response.durationMs()),
                instant(response.createdAt()),
                response.error());
    }

    private static <K, V> Map<K, V> emptyToNull(Map<K, V> values) {
        return values.isEmpty() ? null : values;
    }

    private static <E> List<E> emptyToNull(List<E> values) {
        return values.isEmpty() ? null : values;
    }

    private record StartTraceRequest(
            UUID conversationId, String task, Map<String, String> metadata, UUID triggeredByMessageId) {}

    private record LinkTraceToMessageRequest(UUID messageId) {}

    private record CompleteTraceRequest(
            String outcome,
            Boolean success,
            String errorKind,
            Map<String, Double> metrics,
            List<UUID> relatedEntityIds) {}

    private record TraceResponse(
            UUID id,
            UUID conversationId,
            String userId,
            String task,
            List<TraceStepResponse> steps,
            String outcome,
            Boolean success,
            String errorKind,
            Map<String, Double> metrics,
            Map<String, String> metadata,
            Double score,
            String startedAt,
            String completedAt,
            String updatedAt) {}

    private record TraceStepResponse(
            UUID id,
            UUID traceId,
            UUID conversationId,
            Integer stepNumber,
            String reasoning,
            String actionTaken,
            String result,
            Map<String, String> metadata,
            String createdAt,
            List<ToolCallResponse> toolCalls) {}

    private record AddStepRequest(UUID traceId, String reasoning, String actionTaken, String result) {}

    private record SimilarTracesRequest(
            String query, int limit, boolean successOnly, Double minScore, UUID conversationId, String userId) {}

    private record SearchStepsRequest(
            String query, Integer limit, Boolean successOnly, Double minScore, String userId) {}

    private record StepSearchResponse(List<StepMatchResponse> steps) {}

    /** A match is a trace step with the search's fields beside it in the same object. */
    private record StepMatchResponse(
            UUID id,
            UUID traceId,
            UUID conversationId,
            Integer stepNumber,
            String reasoning,
            String actionTaken,
            String result,
            Map<String, String> metadata,
            String createdAt,
            List<ToolCallResponse> toolCalls,
            Double score,
            String task,
            String outcome,
            Boolean success) {
        TraceStepResponse step() {
            return new TraceStepResponse(
                    id,
                    traceId,
                    conversationId,
                    stepNumber,
                    reasoning,
                    actionTaken,
                    result,
                    metadata,
                    createdAt,
                    toolCalls);
        }
    }

    private record SimilarTracesResponse(List<TraceResponse> traces) {}

    private record TraceListResponse(List<TraceResponse> traces, Boolean hasMore) {}

    private record RecordStepRequest(
            UUID conversationId,
            UUID traceId,
            String reasoning,
            String actionTaken,
            String result,
            Map<String, String> metadata) {}

    private record RecordToolCallRequest(
            UUID stepId,
            String toolName,
            String input,
            ToolCallStatus status,
            String output,
            Long durationMs,
            String error,
            UUID messageId,
            List<UUID> touchedEntityIds) {}

    private record StepsResponse(List<AgentStepResponse> steps) {}

    private record ProvenanceStepResponse(
            UUID id,
            UUID stepId,
            UUID conversationId,
            String reasoning,
            String actionTaken,
            String result,
            String createdAt) {}

    private record ProvenanceResponse(
            UUID entityId, List<ProvenanceStepResponse> steps, List<ProvenanceStepResponse> provenance) {}

    private record RecordAgentStepResponse(
            UUID id,
            UUID conversationId,
            UUID traceId,
            Integer stepNumber,
            String reasoning,
            String actionTaken,
            String result) {}

    private record AgentStepResponse(
            UUID id,
            UUID traceId,
            Integer stepNumber,
            String reasoning,
            String actionTaken,
            String result,
            String createdAt) {}

    private record RecordToolCallResponse(UUID id, UUID stepId, String toolName, ToolCallStatus status) {}

    private record ToolCallResponse(
            UUID id,
            UUID stepId,
            String toolName,
            String input,
            String output,
            ToolCallStatus status,
            Long durationMs,
            String createdAt,
            String error) {}

    private record ConversationTraceResponse(
            UUID conversationId, List<AgentStepResponse> steps, List<ToolCallResponse> toolCalls) {}

    private record ToolStatsResponse(List<ToolStatResponse> tools) {}

    private record ToolStatResponse(
            String name,
            long totalCalls,
            long successfulCalls,
            long failedCalls,
            double successRate,
            Double avgDurationMs,
            String lastUsedAt) {}

    private record InfluencedEntityResponse(UUID id, String name, String type) {}

    private record AgentStepExplanationResponse(
            UUID id,
            UUID conversationId,
            String reasoning,
            String actionTaken,
            String result,
            String createdAt,
            List<ToolCallResponse> toolCalls,
            List<InfluencedEntityResponse> influencedEntities) {}
}
