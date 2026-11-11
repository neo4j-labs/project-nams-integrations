package com.neo4jlabs.nams.conversation;

import java.util.Optional;
import java.util.UUID;

/**
 * Message search input. Without a session ID the bridge searches every Session; REST
 * needs one. A threshold drops results whose score is below it; a result without a
 * score is kept.
 *
 * @param query the search text
 * @param sessionId the Conversation to search, or null for every Session
 * @param limit the maximum number of Messages; 10 when not given
 * @param threshold the lowest score to keep, or null to keep every result
 */
public record MessageSearch(String query, UUID sessionId, int limit, Double threshold) {
    private static final int DEFAULT_LIMIT = 10;

    public MessageSearch(String query) {
        this(query, null, DEFAULT_LIMIT, null);
    }

    public MessageSearch(String query, UUID sessionId) {
        this(query, sessionId, DEFAULT_LIMIT, null);
    }

    public MessageSearch(String query, UUID sessionId, int limit) {
        this(query, sessionId, limit, null);
    }

    public Optional<UUID> getSessionId() {
        return Optional.ofNullable(sessionId);
    }

    public Optional<Double> getThreshold() {
        return Optional.ofNullable(threshold);
    }
}
