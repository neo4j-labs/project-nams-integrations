package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * A lookup of the Entity that best matches a name, optionally of one type and in one user's memory. A type and a user
 * ID are REST only: on the bridge either fails the future with
 * {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
 * A blank user ID throws {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * @param name the name to look up
 * @param type the type of the matches to keep, or null for every type
 * @param userId the user whose Entities to match, or null for every user's and the shared ones
 */
public record EntityLookup(String name, String type, String userId) {
    public EntityLookup {
        UserIds.requireNotBlank(userId);
    }

    public Optional<String> getType() {
        return Optional.ofNullable(type);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
