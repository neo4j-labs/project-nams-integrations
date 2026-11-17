package com.neo4jlabs.nams.reasoning;

import java.util.List;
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
 */
public record ReasoningStep(
        UUID id,
        UUID traceId,
        int stepNumber,
        String thought,
        String action,
        String observation,
        List<ToolCall> toolCalls) {
    public ReasoningStep {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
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

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof ReasoningStep that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
