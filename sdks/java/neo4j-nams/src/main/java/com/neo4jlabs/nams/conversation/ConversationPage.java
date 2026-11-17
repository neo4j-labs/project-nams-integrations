package com.neo4jlabs.nams.conversation;

import java.util.List;
import java.util.Optional;

/**
 * One page of Conversations, in service order.
 *
 * @param conversations an immutable list of live Conversations
 * @param nextCursor the cursor that reads the next page, or null when there are no more
 */
public record ConversationPage(List<Conversation> conversations, String nextCursor) {
    public ConversationPage {
        conversations = conversations == null ? List.of() : List.copyOf(conversations);
        if (nextCursor != null && nextCursor.isEmpty()) {
            nextCursor = null;
        }
    }

    public Optional<String> getNextCursor() {
        return Optional.ofNullable(nextCursor);
    }
}
