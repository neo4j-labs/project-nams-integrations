package com.neo4jlabs.nams.conversation;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * A listed Conversation as the TCK sees it: its session ID, message count, and times.
 *
 * @param sessionId the Conversation's UUID, which is also its bridge session ID
 * @param messageCount the number of Messages; zero when the response has none
 * @param createdAt the creation time, or null when the response has none
 * @param updatedAt the last update time, or null when the response has none
 */
public record SessionInfo(UUID sessionId, long messageCount, Instant createdAt, Instant updatedAt) {
    public Optional<Instant> getCreatedAt() {
        return Optional.ofNullable(createdAt);
    }

    public Optional<Instant> getUpdatedAt() {
        return Optional.ofNullable(updatedAt);
    }
}
