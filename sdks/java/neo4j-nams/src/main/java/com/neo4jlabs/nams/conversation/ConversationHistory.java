package com.neo4jlabs.nams.conversation;

import java.util.List;

/**
 * A Conversation read with its Messages, oldest first. The Conversation carries
 * the details the read returned; its handle is bound to the client that read it.
 *
 * @param conversation the live Conversation handle
 * @param messages an immutable snapshot of the Messages the read returned
 */
public record ConversationHistory(Conversation conversation, List<Message> messages) {
    public ConversationHistory {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
