package com.neo4jlabs.nams.reasoning;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * A recorded Tool Call. Equality is by identity.
 *
 * @param error the tool's error message, or null
 */
public record ToolCall(
        UUID id,
        UUID stepId,
        String toolName,
        String input,
        String output,
        ToolCallStatus status,
        Duration duration,
        Instant createdAt,
        String error) {
    public ToolCall(
            UUID id,
            UUID stepId,
            String toolName,
            String input,
            String output,
            ToolCallStatus status,
            Duration duration,
            Instant createdAt) {
        this(id, stepId, toolName, input, output, status, duration, createdAt, null);
    }

    public Optional<String> getError() {
        return Optional.ofNullable(error);
    }

    public Optional<String> getOutput() {
        return Optional.ofNullable(output);
    }

    public Optional<Duration> getDuration() {
        return Optional.ofNullable(duration);
    }

    public Optional<Instant> getCreatedAt() {
        return Optional.ofNullable(createdAt);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof ToolCall that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
