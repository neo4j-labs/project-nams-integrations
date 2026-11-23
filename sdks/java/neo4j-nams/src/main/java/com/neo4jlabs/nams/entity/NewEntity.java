package com.neo4jlabs.nams.entity;

import java.util.Map;
import java.util.Optional;

/**
 * Entity creation input. With a user ID, the Entity belongs to that user's memory and its name resolves only
 * against that user's Entities; without one, it is shared and resolves only against shared Entities. Properties and
 * a user ID are REST only.
 * A blank user ID throws {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * @param name the Entity's name
 * @param type its type
 * @param description its description, or null
 * @param properties its typed property values, sent with their keys as written; null becomes an immutable empty map,
 *     omitted on the wire. The active Ontology's required properties of the type must be there.
 * @param userId the user whose memory the Entity belongs to, or null for a shared Entity
 */
public record NewEntity(String name, String type, String description, Map<String, String> properties, String userId) {
    public NewEntity(String name, String type, String description, String userId) {
        this(name, type, description, null, userId);
    }

    public NewEntity {
        properties = properties == null ? Map.of() : Map.copyOf(properties);
        UserIds.requireNotBlank(userId);
    }

    public Optional<String> getDescription() {
        return Optional.ofNullable(description);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
