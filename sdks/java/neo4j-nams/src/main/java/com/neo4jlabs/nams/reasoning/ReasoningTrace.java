package com.neo4jlabs.nams.reasoning;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A TCK reasoning trace: the steps taken for one task in a Session, and its outcome.
 * Equality is by identity.
 *
 * @param id the trace's identity
 * @param sessionId the Session the trace belongs to
 * @param task the task
 * @param steps an immutable list of its steps in order
 * @param outcome the outcome once completed, or null
 * @param success whether the task succeeded, or null when not reported
 * @param startedAt when the trace started, or null when the response has no time
 * @param completedAt when the trace completed, or null
 */
public record ReasoningTrace(
        UUID id,
        UUID sessionId,
        String task,
        List<ReasoningStep> steps,
        String outcome,
        Boolean success,
        Instant startedAt,
        Instant completedAt) {
    public ReasoningTrace {
        steps = steps == null ? List.of() : List.copyOf(steps);
    }

    public Optional<String> getOutcome() {
        return Optional.ofNullable(outcome);
    }

    public Optional<Boolean> getSuccess() {
        return Optional.ofNullable(success);
    }

    public Optional<Instant> getCompletedAt() {
        return Optional.ofNullable(completedAt);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof ReasoningTrace that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
