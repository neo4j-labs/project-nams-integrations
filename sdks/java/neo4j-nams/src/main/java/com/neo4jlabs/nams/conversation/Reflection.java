package com.neo4jlabs.nams.conversation;

import java.util.UUID;

/**
 * A memory reflection derived from a Conversation. Two reflections are equal when their ids are equal.
 *
 * @param id the identity of the reflection
 * @param content the text of the reflection
 */
public record Reflection(UUID id, String content) {
    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof Reflection that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
