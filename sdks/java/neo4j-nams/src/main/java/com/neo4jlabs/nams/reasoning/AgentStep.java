package com.neo4jlabs.nams.reasoning;

import com.neo4jlabs.nams.MemoryClient;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * A persisted account of reasoning, action, and an optional result within a Conversation, bound to
 * the client that produced it.
 *
 * <p>It groups the Tool Calls made while carrying out the action. Two steps are equal when their ids are equal.
 */
public final class AgentStep {
    private final MemoryClient client;
    private final UUID id;
    private final UUID conversationId;
    private final String reasoning;
    private final String actionTaken;
    private final String result;
    private final Instant createdAt;
    private final UUID traceId;
    private final Integer stepNumber;

    /**
     * Binds an existing remote identity and its supplied response details
     * to a client. Construction performs no remote operation and does not
     * verify that the remote identity exists.
     */
    public AgentStep(
            MemoryClient client,
            UUID id,
            UUID conversationId,
            String reasoning,
            String actionTaken,
            String result,
            Instant createdAt) {
        this(client, id, conversationId, reasoning, actionTaken, result, createdAt, null, null);
    }

    /**
     * Binds an existing remote identity, recorded under a Reasoning Trace or not, and its supplied response details
     * to a client. Construction performs no remote operation and does not verify that the remote identity exists.
     */
    public AgentStep(
            MemoryClient client,
            UUID id,
            UUID conversationId,
            String reasoning,
            String actionTaken,
            String result,
            Instant createdAt,
            UUID traceId,
            Integer stepNumber) {
        this.client = client;
        this.id = id;
        this.conversationId = conversationId;
        this.reasoning = reasoning;
        this.actionTaken = actionTaken;
        this.result = result;
        this.createdAt = createdAt;
        this.traceId = traceId;
        this.stepNumber = stepNumber;
    }

    /** The stable identity of this Agent Step. */
    public UUID id() {
        return id;
    }

    /** The identity of the Conversation this Agent Step belongs to. */
    public UUID conversationId() {
        return conversationId;
    }

    /** The application-supplied Reasoning behind the action. */
    public String reasoning() {
        return reasoning;
    }

    /** The action this Agent Step records. */
    public String actionTaken() {
        return actionTaken;
    }

    /** The result of the action; empty when none was recorded. */
    public Optional<String> result() {
        return Optional.ofNullable(result);
    }

    /** The creation time from this response snapshot; empty when the response did not supply one. */
    public Optional<Instant> createdAt() {
        return Optional.ofNullable(createdAt);
    }

    /** The Reasoning Trace this Agent Step was recorded under; empty without one and on the bridge. */
    public Optional<UUID> traceId() {
        return Optional.ofNullable(traceId);
    }

    /** This Agent Step's place in its Reasoning Trace, from 1; empty when {@link #traceId()} is. */
    public Optional<Integer> stepNumber() {
        return Optional.ofNullable(stepNumber);
    }

    /**
     * Records a tool call made during this step.
     *
     * @see ReasoningMemory#recordToolCall(UUID, NewToolCall)
     */
    public CompletableFuture<ToolCall> recordToolCall(NewToolCall call) {
        return client.reasoning().recordToolCall(id, call);
    }

    /**
     * Explains this step.
     *
     * @see ReasoningMemory#explainStep(UUID)
     */
    public CompletableFuture<AgentStepExplanation> explanation() {
        return client.reasoning().explainStep(id);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof AgentStep that && Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
