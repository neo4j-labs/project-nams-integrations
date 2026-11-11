package com.neo4jlabs.nams.reasoning;

import java.util.Optional;
import java.util.UUID;

/**
 * Trace listing input.
 *
 * @param sessionId the Session whose traces to list, or null for every Session
 * @param limit the maximum number of traces; 100 when not given
 */
public record ListTraces(UUID sessionId, int limit) {
    private static final int DEFAULT_LIMIT = 100;

    public ListTraces() {
        this(null, DEFAULT_LIMIT);
    }

    public ListTraces(UUID sessionId) {
        this(sessionId, DEFAULT_LIMIT);
    }

    public Optional<UUID> getSessionId() {
        return Optional.ofNullable(sessionId);
    }
}
