package com.neo4jlabs.nams.conversation;

import java.util.Optional;

/**
 * Listing input; a null user ID leaves Conversations unfiltered, and a null or
 * blank cursor reads the first page. A user ID is trimmed and REST only.
 * A blank user ID throws {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * @param limit the maximum number of Conversations, from 1 through 200
 * @param userId the user whose Conversations to list, or null for every user
 * @param cursor the {@link ConversationPage#nextCursor()} of the previous page, or null
 */
public record ListConversations(int limit, String userId, String cursor) {
    public ListConversations(int limit) {
        this(limit, null, null);
    }

    public ListConversations(int limit, String userId) {
        this(limit, userId, null);
    }

    public ListConversations {
        if (userId != null && userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        userId = blankToNull(userId);
        cursor = blankToNull(cursor);
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        var trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }

    public Optional<String> getCursor() {
        return Optional.ofNullable(cursor);
    }
}
