package com.neo4jlabs.nams.reasoning;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A step of a TCK reasoning trace. Equality is by identity.
 *
 * @param id the step's identity
 * @param traceId the trace it belongs to
 * @param stepNumber its position in the trace, from 1
 * @param thought the thought, or null
 * @param action the action, or null
 * @param observation the observation, or null
 * @param toolCalls an immutable list of its Tool Calls
 * @param sessionId the Session of the step, or null on the bridge
 * @param metadata an immutable map of the step's metadata, in the order the service sent it; empty when there is
 *     none and on the bridge
 * @param createdAt when the step was recorded, or null on the bridge
 */
public record ReasoningStep(
        UUID id,
        UUID traceId,
        int stepNumber,
        String thought,
        String action,
        String observation,
        List<ToolCall> toolCalls,
        UUID sessionId,
        Map<String, String> metadata,
        Instant createdAt) {
    public ReasoningStep {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        metadata = ReasoningTrace.immutableCopy(metadata);
    }

    /** A step with only the fields that the TCK bridge protocol carries. */
    public ReasoningStep(
            UUID id,
            UUID traceId,
            int stepNumber,
            String thought,
            String action,
            String observation,
            List<ToolCall> toolCalls) {
        this(id, traceId, stepNumber, thought, action, observation, toolCalls, null, null, null);
    }

    public Optional<String> getThought() {
        return Optional.ofNullable(thought);
    }

    public Optional<String> getAction() {
        return Optional.ofNullable(action);
    }

    public Optional<String> getObservation() {
        return Optional.ofNullable(observation);
    }

    public Optional<UUID> getSessionId() {
        return Optional.ofNullable(sessionId);
    }

    public Optional<Instant> getCreatedAt() {
        return Optional.ofNullable(createdAt);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof ReasoningStep that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
