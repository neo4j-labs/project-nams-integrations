package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * Entity creation input. With a user ID, the Entity belongs to that user's memory and its name resolves only
 * against that user's Entities; without one, it is shared and resolves only against shared Entities. A user ID is
 * REST only.
 * A blank user ID throws {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * @param name the Entity's name
 * @param type its type
 * @param description its description, or null
 * @param userId the user whose memory the Entity belongs to, or null for a shared Entity
 */
public record NewEntity(String name, String type, String description, String userId) {
    public NewEntity {
        UserIds.requireNotBlank(userId);
    }

    public Optional<String> getDescription() {
        return Optional.ofNullable(description);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
