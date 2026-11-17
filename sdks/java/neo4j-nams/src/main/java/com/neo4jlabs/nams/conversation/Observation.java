package com.neo4jlabs.nams.conversation;

import java.util.List;
import java.util.UUID;

/**
 * A memory observation derived from a Conversation. Two observations are equal when their ids are equal.
 *
 * @param id the identity of the observation
 * @param content the text of the observation
 * @param sourceMsgIds the messages it was made from; empty when the service names none
 */
public record Observation(UUID id, String content, List<UUID> sourceMsgIds) {
    public Observation {
        sourceMsgIds = sourceMsgIds == null ? List.of() : List.copyOf(sourceMsgIds);
    }

    public Observation(UUID id, String content) {
        this(id, content, null);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof Observation that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
