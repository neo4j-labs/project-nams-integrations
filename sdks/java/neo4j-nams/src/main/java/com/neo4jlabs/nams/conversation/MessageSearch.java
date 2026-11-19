package com.neo4jlabs.nams.conversation;

import java.util.Optional;
import java.util.UUID;

/**
 * Message search input. Without a session ID the search covers every Session. A threshold drops results whose
 * score is below it; a result without a score is kept. With a user ID, only the Conversations created with that
 * user are searched; a user ID is REST only.
 * A blank user ID throws {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * @param query the search text
 * @param sessionId the Conversation to search, or null for every Session
 * @param limit the maximum number of Messages
 * @param threshold the lowest score to keep, or null to keep every result
 * @param userId the user whose Conversations to search, or null for every user's
 */
public record MessageSearch(String query, UUID sessionId, int limit, Double threshold, String userId) {
    public MessageSearch {
        if (userId != null && userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
    }

    public Optional<UUID> getSessionId() {
        return Optional.ofNullable(sessionId);
    }

    public Optional<Double> getThreshold() {
        return Optional.ofNullable(threshold);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
