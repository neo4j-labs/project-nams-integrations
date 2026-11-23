package com.neo4jlabs.nams.entity;

import java.util.Optional;
import java.util.UUID;

/**
 * What the hosted service did with one relationship of a bulk add. When it did not write the relationship,
 * {@code error} says why, and {@code id} is null.
 *
 * @param index the relationship's position in the list sent
 * @param id the relationship's identity, the one {@link LongTermMemory#getEntity(UUID, String)} reports
 * @param sourceId the Entity the relationship starts at, as sent, or null when the item had none
 * @param targetId the Entity the relationship ends at, as sent, or null when the item had none
 * @param relationshipType the type the service stored it under, or null
 * @param predicate the type as the caller wrote it, when the service stored the relationship under its fallback type;
 *     otherwise null
 * @param confidence the relationship's confidence, or null
 * @param created false when the service asserted a relationship that already existed, or did not write it
 * @param error why the service did not write the relationship, or null
 */
public record BulkRelationshipOutcome(
        int index,
        String id,
        UUID sourceId,
        UUID targetId,
        String relationshipType,
        String predicate,
        Double confidence,
        boolean created,
        String error) {
    public Optional<String> getId() {
        return Optional.ofNullable(id);
    }

    public Optional<String> getRelationshipType() {
        return Optional.ofNullable(relationshipType);
    }

    public Optional<String> getPredicate() {
        return Optional.ofNullable(predicate);
    }

    public Optional<Double> getConfidence() {
        return Optional.ofNullable(confidence);
    }

    public Optional<String> getError() {
        return Optional.ofNullable(error);
    }
}
