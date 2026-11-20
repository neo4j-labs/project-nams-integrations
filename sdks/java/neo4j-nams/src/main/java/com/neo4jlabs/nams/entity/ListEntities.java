package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * Entity listing input; an absent type or limit is not sent, so the service chooses. With a user ID, only that
 * user's Entities are listed, so shared Entities are left out. A user ID is REST only.
 * A blank user ID throws {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * @param type the type to list, or null for every type
 * @param limit the maximum number of Entities, or null for the service default
 * @param userId the user whose Entities to list, or null for every user's and the shared ones
 */
public record ListEntities(String type, Integer limit, String userId) {
    public ListEntities {
        UserIds.requireNotBlank(userId);
    }

    public Optional<String> getType() {
        return Optional.ofNullable(type);
    }

    public Optional<Integer> getLimit() {
        return Optional.ofNullable(limit);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
