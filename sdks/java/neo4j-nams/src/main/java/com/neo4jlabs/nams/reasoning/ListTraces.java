package com.neo4jlabs.nams.reasoning;

import java.util.Optional;
import java.util.UUID;

/**
 * Reasoning Trace listing input; an absent limit or offset is not sent, so the service chooses.
 *
 * @param sessionId the Session whose Reasoning Traces to list, or null for every Session
 * @param limit the maximum number of Reasoning Traces in the page, or null for the service default (20 over REST)
 * @param offset the number of Reasoning Traces to skip, or null for none; the bridge transport does not send it
 */
public record ListTraces(UUID sessionId, Integer limit, Integer offset) {
    public ListTraces() {
        this(null, null, null);
    }

    public ListTraces(UUID sessionId) {
        this(sessionId, null, null);
    }

    public ListTraces(UUID sessionId, Integer limit) {
        this(sessionId, limit, null);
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
}
