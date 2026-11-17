package com.neo4jlabs.nams.conversation;

import java.util.List;
import java.util.UUID;

/**
 * A memory reflection derived from a Conversation. Two reflections are equal when their ids are equal.
 *
 * @param id the identity of the reflection
 * @param content the text of the reflection
 * @param sourceObsIds the observations it was made from; empty when the service names none
 * @param supersededById the reflection that replaced this one, or null while none has
 */
public record Reflection(UUID id, String content, List<UUID> sourceObsIds, UUID supersededById) {
    public Reflection {
        sourceObsIds = sourceObsIds == null ? List.of() : List.copyOf(sourceObsIds);
    }

    public Reflection(UUID id, String content) {
        this(id, content, null, null);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof Reflection that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
