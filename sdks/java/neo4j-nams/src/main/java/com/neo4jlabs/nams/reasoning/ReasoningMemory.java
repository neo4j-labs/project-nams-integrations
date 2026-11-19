package com.neo4jlabs.nams.reasoning;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.exception.InvalidLimitException;
import com.neo4jlabs.nams.exception.MemoryClientException;
import com.neo4jlabs.nams.exception.NotSupportedException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Reasoning memory: TCK reasoning traces, the hosted service's Agent Steps, Tool
 * Calls, and provenance. Obtained from {@link MemoryClient#reasoning()}; the
 * operations follow the shared contract that {@link MemoryClient} documents.
 */
public interface ReasoningMemory {
    /**
     * Starts a Reasoning Trace for a task in a Session, with no metadata.
     * Delegates to {@link #startTrace(UUID, NewReasoningTrace)}.
     *
     * @param sessionId the Session the trace belongs to
     * @param task the task
     * @return a future containing the started trace
     */
    default CompletableFuture<ReasoningTrace> startTrace(UUID sessionId, String task) {
        return startTrace(sessionId, new NewReasoningTrace(task));
    }

    /**
     * Starts a Reasoning Trace for a task in a Session. Over REST the service also keeps the trace's metadata and
     * links it to the message that started it, and leaves it unlinked when that message does not exist; the bridge
     * fails the future with {@link NotSupportedException} before any request when either is given.
     *
     * @param sessionId the Session the trace belongs to
     * @param trace the task, and the optional metadata and triggering message
     * @return a future containing the started trace
     */
    CompletableFuture<ReasoningTrace> startTrace(UUID sessionId, NewReasoningTrace trace);

    /**
     * Records the message that started a Reasoning Trace, for a trace started before the message was known. The
     * call is idempotent. REST only: the bridge fails the future with {@link NotSupportedException} before any
     * request.
     *
     * @param traceId the trace
     * @param messageId the message that started it
     * @return a future that completes when the service has recorded the link
     */
    CompletableFuture<Void> linkTraceToMessage(UUID traceId, UUID messageId);

    /**
     * Adds the next step to a TCK reasoning trace. On REST the service requires the thought and the action, so a
     * step without either, or with either empty, is refused before any request; the bridge sends the step as it is.
     *
     * @param traceId the trace
     * @param step the thought and the action, which REST requires, and the optional observation
     * @return a future containing the added step
     * @throws IllegalArgumentException on REST, when the thought or the action is null or empty
     */
    CompletableFuture<ReasoningStep> addStep(UUID traceId, NewReasoningStep step);

    /**
     * Completes a TCK reasoning trace without an outcome.
     * Delegates to {@link #completeTrace(UUID, TraceCompletion)}.
     *
     * @param traceId the trace
     * @return a future containing the completed trace
     */
    default CompletableFuture<ReasoningTrace> completeTrace(UUID traceId) {
        return completeTrace(traceId, new TraceCompletion(null, null));
    }

    /**
     * Completes a Reasoning Trace, recording the outcome and success that the completion holds; one without either
     * still marks the trace complete. Over REST the returned trace has no Reasoning Steps, and the service also
     * records the error kind, the metrics and the related Entities, the last from the trace's last step; the bridge
     * fails the future with {@link NotSupportedException} before any request when one is given.
     *
     * @param traceId the trace
     * @param completion the optional outcome and success
     * @return a future containing the completed trace
     */
    CompletableFuture<ReasoningTrace> completeTrace(UUID traceId, TraceCompletion completion);

    /**
     * Reads a TCK reasoning trace with its steps and their Tool Calls. On REST the
     * future fails with {@link NotSupportedException}.
     *
     * @param traceId the trace
     * @return a future containing the trace, or empty when there is none
     */
    CompletableFuture<Optional<ReasoningTrace>> getTraceWithSteps(UUID traceId);

    /**
     * Reads the first page of Reasoning Traces of every Session, at the default page size.
     * Delegates to {@link #listTraces(ListTraces)}.
     *
     * @return a future containing the page
     */
    default CompletableFuture<TracePage> listTraces() {
        return listTraces(new ListTraces());
    }

    /**
     * Reads one page of Reasoning Traces, newest first, optionally of one Session, each with its Reasoning Steps
     * and their Tool Calls. Over REST the service sends no Tool Call output, which
     * {@link #getTraceWithSteps(UUID)} reads; it returns the limit's Reasoning Traces (20 when none is sent) from
     * the offset, refuses a limit outside 1 to 100, and has no cursor: read the next page from the offset plus the
     * Reasoning Traces read while {@link TracePage#hasMore()} is true. The call performs one request and never
     * follows the next page.
     *
     * @param request the optional Session, limit and offset
     * @return a future containing the page
     */
    CompletableFuture<TracePage> listTraces(ListTraces request);

    /**
     * Reads the usage statistics of every tool. Delegates to {@link #getToolStats(String)}.
     *
     * @return a future containing an immutable list of statistics
     */
    default CompletableFuture<List<ToolStats>> getToolStats() {
        return getToolStats(null);
    }

    /**
     * Reads tool usage statistics. On REST the future fails with {@link NotSupportedException}.
     *
     * @param toolName the tool, or null for every tool
     * @return a future containing an immutable list of statistics
     */
    CompletableFuture<List<ToolStats>> getToolStats(String toolName);

    /**
     * Finds up to 5 successful TCK reasoning traces for tasks like this one.
     * Delegates to {@link #getSimilarTraces(String, int, boolean)}.
     *
     * @param task the task
     * @return a future containing an immutable list of traces, most similar first
     */
    default CompletableFuture<List<ReasoningTrace>> getSimilarTraces(String task) {
        return getSimilarTraces(new TraceSearch(task));
    }

    /**
     * Finds Reasoning Traces for tasks like this one, of every Session and with any similarity.
     * Delegates to {@link #getSimilarTraces(TraceSearch)}.
     *
     * @param task the task
     * @param limit the maximum number of traces
     * @param successOnly whether to keep only successful traces
     * @return a future containing an immutable list of traces, most similar first when ranked by similarity
     */
    default CompletableFuture<List<ReasoningTrace>> getSimilarTraces(String task, int limit, boolean successOnly) {
        return getSimilarTraces(new TraceSearch(task, limit, successOnly));
    }

    /**
     * Finds Reasoning Traces for tasks like this one, each with its Reasoning Steps and their Tool Calls. On
     * REST the service ranks the traces by similarity when its embedding service answers, and otherwise matches
     * the task as text; it takes a limit of 1 to 20 and fails the future with {@link InvalidLimitException} for
     * another, and a Tool Call that it returns from a search has no output. The minimum score and the Session are
     * REST only: the bridge fails the future with {@link NotSupportedException} before any request when either is
     * given.
     *
     * @param search the task, the limit, the success filter, and the optional minimum score and Session
     * @return a future containing an immutable list of traces, most similar first when ranked by similarity
     */
    CompletableFuture<List<ReasoningTrace>> getSimilarTraces(TraceSearch search);

    /**
     * Finds the Reasoning Steps like a query, each with its similarity and its Reasoning Trace's task, outcome and
     * success. The service ranks the steps by similarity when its embedding service answers, and otherwise matches
     * the text of their thought, action and observation; it takes a limit of 1 to 50 and fails the future with
     * {@link InvalidLimitException} for another, and a Tool Call that it returns from a search has no output. REST
     * only: the bridge fails the future with {@link NotSupportedException} before any request.
     *
     * @param search the query, and the optional limit, success filter and minimum score
     * @return a future containing an immutable list of matches, most similar first when ranked by similarity
     */
    CompletableFuture<List<StepMatch>> searchSteps(StepSearch search);

    /**
     * Persists an Agent Step in the identified Conversation.
     * Reasoning, action, and optional result are supplied by the application;
     * the client does not obtain reasoning from a model or execute the action.
     * Over REST the step can also carry metadata and be recorded under a Reasoning Trace of the Conversation, as its
     * next step; the bridge fails the future with {@link NotSupportedException} before any request when either is
     * given.
     *
     * @param conversationId the Conversation that owns the Agent Step
     * @param step the reasoning, action, and optional result to record
     * @return a future containing a live Agent Step bound to the client
     */
    CompletableFuture<AgentStep> recordStep(UUID conversationId, NewAgentStep step);

    /**
     * Lists the Agent Steps of a Conversation, each a live handle bound to the client.
     *
     * @param conversationId the Conversation
     * @return a future containing an immutable list of Agent Steps in service order
     */
    CompletableFuture<List<AgentStep>> listSteps(UUID conversationId);

    /**
     * Records a Tool Call belonging to the identified step.
     * Input and optional output are opaque strings that REST does not parse
     * as JSON. The bridge sends them as JSON, so there the input must be a JSON
     * object and the output JSON, or the future fails with
     * {@link MemoryClientException} before a request is sent; the returned
     * payloads are the bridge's JSON, re-encoded. Recording the Tool Call does
     * not execute the tool. Over REST the service also links the Tool Call to the message that triggered it and
     * records the Entities it touched; the bridge fails the future with {@link NotSupportedException} before any
     * request when either is given.
     *
     * @param stepId the step that owns the Tool Call
     * @param call the tool name, payloads, status, and optional duration and error
     * @return a future containing the recorded Tool Call snapshot
     */
    CompletableFuture<ToolCall> recordToolCall(UUID stepId, NewToolCall call);

    /**
     * Fetches the Conversation Trace: the Agent Steps and Tool Calls of a Conversation.
     * Step and Tool Call collections are immutable snapshots in service
     * order. Every included Agent Step remains a live handle bound to the client.
     *
     * @param conversationId the Conversation whose trace is required
     * @return a future containing the Conversation Trace
     */
    CompletableFuture<ConversationTrace> getTraceByConversation(UUID conversationId);

    /**
     * Fetches an Agent Step Explanation containing the step, its recorded
     * Tool Calls, and influenced Entities. Returned collections are immutable
     * snapshots, and the included Agent Step is bound to the client.
     *
     * @param stepId the Agent Step to explain
     * @return a future containing the Agent Step Explanation
     */
    CompletableFuture<AgentStepExplanation> explainStep(UUID stepId);

    /**
     * Reads the Agent Steps that influenced an Entity. The hosted service lists one row
     * per step and Tool Call, so a step can appear more than once.
     *
     * @param entityId the Entity
     * @return a future containing the Entity's provenance
     */
    CompletableFuture<EntityProvenance> getEntityProvenance(UUID entityId);
}
