package com.neo4jlabs.nams.user;

import java.util.Objects;

/**
 * What {@code deleteUserMemory} deleted of a user's User Memory, over every service call it sent.
 *
 * @param userId the user whose User Memory was deleted
 * @param deleted the counts of what was deleted, by kind
 */
public record UserMemoryDeletion(String userId, UserMemoryCounts deleted) {
    public UserMemoryDeletion {
        Objects.requireNonNull(deleted, "deleted");
    }
}
