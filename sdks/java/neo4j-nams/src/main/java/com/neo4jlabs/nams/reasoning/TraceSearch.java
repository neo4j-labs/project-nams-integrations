package com.neo4jlabs.nams.reasoning;

import java.util.Optional;
import java.util.UUID;

/**
 * Input for finding Reasoning Traces for tasks like one. The minimum score and the Session are REST only: the bridge
 * transport fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} when either is given.
 *
 * @param task the task
 * @param limit the maximum number of Reasoning Traces; 5 when not given
 * @param successOnly whether to keep only successful Reasoning Traces; true when not given
 * @param minScore the lowest similarity, 0 to 1, of a vector hit to keep, or null to keep every hit
 * @param sessionId the Session whose Reasoning Traces to search, or null for every Session
 */
public record TraceSearch(String task, int limit, boolean successOnly, Double minScore, UUID sessionId) {
    private static final int DEFAULT_LIMIT = 5;

    public TraceSearch(String task) {
        this(task, DEFAULT_LIMIT, true, null, null);
    }

    public TraceSearch(String task, int limit, boolean successOnly) {
        this(task, limit, successOnly, null, null);
    }

    public Optional<Double> getMinScore() {
        return Optional.ofNullable(minScore);
    }

    public Optional<UUID> getSessionId() {
        return Optional.ofNullable(sessionId);
    }
}
