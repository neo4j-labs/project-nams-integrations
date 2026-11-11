package com.neo4jlabs.nams.entity;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * One mention of an Entity in a Conversation.
 *
 * @param conversationId the Conversation of the mention
 * @param messageId the Message of the mention, or null
 * @param content the text that mentions the Entity
 * @param timestamp when the mention was made, or null when the response has no time
 */
public record EntityMention(UUID conversationId, UUID messageId, String content, Instant timestamp) {
    public Optional<UUID> getMessageId() {
        return Optional.ofNullable(messageId);
    }

    public Optional<Instant> getTimestamp() {
        return Optional.ofNullable(timestamp);
    }
}
