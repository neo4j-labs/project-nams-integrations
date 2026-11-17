package com.neo4jlabs.nams.conversation;

import java.util.List;

/**
 * A Conversation read with its Messages, oldest first. The Conversation carries
 * the details the read returned; its handle is bound to the client that read it.
 *
 * @param conversation the live Conversation handle
 * @param messages an immutable snapshot of the Messages the read returned
 * @param truncated whether the hosted service returned as many Messages as the
 *        limit (50 when none is sent), so older Messages may exist; the service
 *        returns only the newest 200, and the bridge transport reports false
 */
public record ConversationHistory(Conversation conversation, List<Message> messages, boolean truncated) {
    public ConversationHistory {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }

    public ConversationHistory(Conversation conversation, List<Message> messages) {
        this(conversation, messages, false);
    }
}
