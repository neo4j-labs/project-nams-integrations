package com.neo4jlabs.nams.conversation;

import java.util.UUID;

/**
 * A memory observation derived from a Conversation. Two observations are equal when their ids are equal.
 *
 * @param id the identity of the observation
 * @param content the text of the observation
 */
public record Observation(UUID id, String content) {
    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof Observation that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
