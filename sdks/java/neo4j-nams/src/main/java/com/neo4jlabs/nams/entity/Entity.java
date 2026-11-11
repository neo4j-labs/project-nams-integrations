package com.neo4jlabs.nams.entity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * An Entity snapshot. Equality is by identity.
 *
 * @param id the Entity's identity
 * @param name its name
 * @param type its service-provided type
 * @param description its description, or null
 * @param createdAt its creation time, or null when the response has none
 * @param relationships its relationships when the response lists them; empty otherwise
 */
public record Entity(
        UUID id,
        String name,
        String type,
        String description,
        Instant createdAt,
        List<EntityRelationship> relationships) {
    public Entity {
        relationships = relationships == null ? List.of() : List.copyOf(relationships);
    }

    public Entity(UUID id, String name, String type, String description) {
        this(id, name, type, description, null, null);
    }

    public Optional<String> getDescription() {
        return Optional.ofNullable(description);
    }

    public Optional<Instant> getCreatedAt() {
        return Optional.ofNullable(createdAt);
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof Entity that
                        && java.util.Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
