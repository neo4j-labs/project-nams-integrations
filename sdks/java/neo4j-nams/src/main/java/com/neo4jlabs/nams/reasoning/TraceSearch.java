package com.neo4jlabs.nams.reasoning;

import java.util.Optional;
import java.util.UUID;

/**
 * Input for finding Reasoning Traces for tasks like one. The minimum score, the Session and the user ID are REST only:
 * the bridge transport fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} when one is
 * given.
 *
 * @param task the task
 * @param limit the maximum number of Reasoning Traces
 * @param successOnly whether to keep only successful Reasoning Traces
 * @param minScore the lowest similarity, 0 to 1, of a vector hit to keep, or null to keep every hit
 * @param sessionId the Session whose Reasoning Traces to search, or null for every Session
 * @param userId the user whose Conversations' Reasoning Traces to search, or null for every user's; a blank one throws
 *     {@link IllegalArgumentException} with the message {@code userId must not be blank}
 */
public record TraceSearch(String task, int limit, boolean successOnly, Double minScore, UUID sessionId, String userId) {
    public TraceSearch {
        if (userId != null && userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
    }

    public Optional<Double> getMinScore() {
        return Optional.ofNullable(minScore);
    }

    public Optional<UUID> getSessionId() {
        return Optional.ofNullable(sessionId);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
