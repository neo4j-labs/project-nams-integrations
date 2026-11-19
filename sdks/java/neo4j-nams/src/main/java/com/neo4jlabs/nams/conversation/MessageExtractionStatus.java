package com.neo4jlabs.nams.conversation;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Entity extraction for one Message of a Conversation.
 *
 * @param id the identity of the Message
 * @param role the role of the Message's author
 * @param status where extraction stands, or null for a state this client does not know
 * @param lastRunAt when extraction last ran on the Message, or null before the first run
 * @param attempts how many times extraction has run on the Message
 * @param error why the last run failed, or null unless the status is {@link ExtractionState#ERROR}
 */
public record MessageExtractionStatus(
        UUID id, MessageRole role, ExtractionState status, Instant lastRunAt, long attempts, String error) {
    public Optional<ExtractionState> getStatus() {
        return Optional.ofNullable(status);
    }

    public Optional<Instant> getLastRunAt() {
        return Optional.ofNullable(lastRunAt);
    }

    public Optional<String> getError() {
        return Optional.ofNullable(error);
    }
}
