package com.neo4jlabs.nams.conversation;

import java.util.List;

/**
 * A structured view of a Conversation's reflections, observations, and recent messages.
 *
 * <p>All three lists are present and immutable; a null list becomes empty.
 *
 * @param reflections the reflections of the Conversation
 * @param observations the observations of the Conversation
 * @param recentMessages the recent messages of the Conversation
 */
public record ConversationContext(
        List<Reflection> reflections, List<Observation> observations, List<Message> recentMessages) {
    public ConversationContext {
        reflections = immutable(reflections);
        observations = immutable(observations);
        recentMessages = immutable(recentMessages);
    }

    private static <T> List<T> immutable(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }
}
