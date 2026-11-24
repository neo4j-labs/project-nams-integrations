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
 * @param resolution how the service resolved the name that {@code addEntity} sent, when it merged
 *     the Entity onto an existing one; null otherwise
 * @param userId the user whose memory holds the Entity, or null for a shared Entity and on the bridge
 * @param confidence the confidence of its extraction, from 0 through 1, or null for an Entity added without
 *     extraction, when the response has none, and on the bridge
 * @param sourceStage the extraction stage that found it, or null for an Entity added without extraction, when the
 *     response has none, and on the bridge
 */
public record Entity(
        UUID id,
        String name,
        String type,
        String description,
        Instant createdAt,
        List<EntityRelationship> relationships,
        EntityResolution resolution,
        String userId,
        Double confidence,
        String sourceStage) {
    public Entity {
        relationships = relationships == null ? List.of() : List.copyOf(relationships);
    }

    public Entity(
            UUID id,
            String name,
            String type,
            String description,
            Instant createdAt,
            List<EntityRelationship> relationships) {
        this(id, name, type, description, createdAt, relationships, null, null, null, null);
    }

    public Entity(UUID id, String name, String type, String description) {
        this(id, name, type, description, null, null, null, null, null, null);
    }

    public Optional<String> getDescription() {
        return Optional.ofNullable(description);
    }

    public Optional<Instant> getCreatedAt() {
        return Optional.ofNullable(createdAt);
    }

    public Optional<EntityResolution> getResolution() {
        return Optional.ofNullable(resolution);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }

    public Optional<Double> getConfidence() {
        return Optional.ofNullable(confidence);
    }

    public Optional<String> getSourceStage() {
        return Optional.ofNullable(sourceStage);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof Entity that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
