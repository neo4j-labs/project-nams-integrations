package com.neo4jlabs.nams.entity;

import java.util.Optional;
import java.util.UUID;

/**
 * A typed relationship between two Entities. The bridge transport reports none of {@code predicate},
 * {@code confidence} and {@code created}, so they are null there.
 *
 * @param id the relationship's identity
 * @param sourceId the Entity the relationship starts at
 * @param targetId the Entity the relationship ends at
 * @param relationshipType the relationship type
 * @param predicate the type as the caller wrote it, when the service stored the relationship under its fallback type;
 *     otherwise null
 * @param confidence the relationship's confidence, or null when the service reports none
 * @param created false when the service re-asserted a relationship that already existed, or null when it does not say
 */
public record Relationship(
        String id,
        UUID sourceId,
        UUID targetId,
        String relationshipType,
        String predicate,
        Double confidence,
        Boolean created) {
    public Relationship(String id, UUID sourceId, UUID targetId, String relationshipType) {
        this(id, sourceId, targetId, relationshipType, null, null, null);
    }

    public Optional<String> getPredicate() {
        return Optional.ofNullable(predicate);
    }

    public Optional<Double> getConfidence() {
        return Optional.ofNullable(confidence);
    }

    public Optional<Boolean> getCreated() {
        return Optional.ofNullable(created);
    }
}
