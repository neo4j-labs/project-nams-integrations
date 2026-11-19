package com.neo4jlabs.nams.reasoning;

import java.util.Optional;
import java.util.UUID;

/**
 * Reasoning Trace listing input; an absent limit or offset is not sent, so the service chooses.
 *
 * @param sessionId the Session whose Reasoning Traces to list, or null for every Session
 * @param limit the maximum number of Reasoning Traces in the page, or null for the service default (20 over REST)
 * @param offset the number of Reasoning Traces to skip, or null for none; the bridge transport does not send it
 * @param userId the user whose Conversations' Reasoning Traces to list, or null for every user's; REST only, and a
 *     blank one throws {@link IllegalArgumentException} with the message {@code userId must not be blank}
 */
public record ListTraces(UUID sessionId, Integer limit, Integer offset, String userId) {
    public ListTraces {
        if (userId != null && userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
    }

    public ListTraces() {
        this(null, null, null, null);
    }

    public ListTraces(UUID sessionId) {
        this(sessionId, null, null, null);
    }

    public ListTraces(UUID sessionId, Integer limit) {
        this(sessionId, limit, null, null);
    }

    public ListTraces(UUID sessionId, Integer limit, Integer offset) {
        this(sessionId, limit, offset, null);
    }

    public Optional<UUID> getSessionId() {
        return Optional.ofNullable(sessionId);
    }

    public Optional<Integer> getLimit() {
        return Optional.ofNullable(limit);
    }

    public Optional<Integer> getOffset() {
        return Optional.ofNullable(offset);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
