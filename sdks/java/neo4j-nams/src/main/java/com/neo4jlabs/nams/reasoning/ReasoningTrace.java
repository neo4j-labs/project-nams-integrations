package com.neo4jlabs.nams.reasoning;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * @param userId the Conversation's user, or null for a shared Conversation and on the bridge
 * @param errorKind the error category the trace was completed with, or null
 * @param metrics an immutable map of the metrics the trace was completed with, by the caller's names, in the
 *     order the service sent them; empty when there are none and on the bridge
 * @param metadata an immutable map of the trace's metadata, in the order the service sent it; empty when there
 *     is none and on the bridge
 * @param score the similarity a search ranked the trace by, or null elsewhere
 * @param updatedAt when the trace last changed, or null on the bridge
 */
public record ReasoningTrace(
        UUID id,
        UUID sessionId,
        String task,
        List<ReasoningStep> steps,
        String outcome,
        Boolean success,
        Instant startedAt,
        Instant completedAt,
        String userId,
        String errorKind,
        Map<String, Double> metrics,
        Map<String, String> metadata,
        Double score,
        Instant updatedAt) {
    public ReasoningTrace {
        steps = steps == null ? List.of() : List.copyOf(steps);
        metrics = immutableCopy(metrics);
        metadata = immutableCopy(metadata);
    }

    /** A trace with only the fields that the TCK bridge protocol carries. */
    public ReasoningTrace(
            UUID id,
            UUID sessionId,
            String task,
            List<ReasoningStep> steps,
            String outcome,
            Boolean success,
            Instant startedAt,
            Instant completedAt) {
        this(id, sessionId, task, steps, outcome, success, startedAt, completedAt, null, null, null, null, null, null);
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

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }

    public Optional<String> getErrorKind() {
        return Optional.ofNullable(errorKind);
    }

    public Optional<Double> getScore() {
        return Optional.ofNullable(score);
    }

    public Optional<Instant> getUpdatedAt() {
        return Optional.ofNullable(updatedAt);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof ReasoningTrace that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }

    static <V> Map<String, V> immutableCopy(Map<String, V> values) {
        return values == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
}
