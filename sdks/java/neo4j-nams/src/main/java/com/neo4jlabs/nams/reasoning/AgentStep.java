package com.neo4jlabs.nams.reasoning;

import com.neo4jlabs.nams.MemoryClient;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class AgentStep {
    private final MemoryClient client;
    private final UUID id;
    private final UUID conversationId;
    private final String reasoning;
    private final String actionTaken;
    private final String result;
    private final Instant createdAt;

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
        this.client = client;
        this.id = id;
        this.conversationId = conversationId;
        this.reasoning = reasoning;
        this.actionTaken = actionTaken;
        this.result = result;
        this.createdAt = createdAt;
    }

    public UUID id() {
        return id;
    }

    public UUID conversationId() {
        return conversationId;
    }

    public String reasoning() {
        return reasoning;
    }

    public String actionTaken() {
        return actionTaken;
    }

    public Optional<String> result() {
        return Optional.ofNullable(result);
    }

    public Optional<Instant> createdAt() {
        return Optional.ofNullable(createdAt);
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
