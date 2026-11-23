package com.neo4jlabs.nams.entity;

import java.util.Optional;
import java.util.UUID;

/**
 * What the hosted service did with one Entity of a bulk add. When it did not write the Entity, {@code error} says
 * why, and {@code id} and {@code resolution} are null.
 *
 * @param index the Entity's position in the list sent
 * @param name the name sent
 * @param type the type, as the active Ontology spells it when it declares the type
 * @param id the Entity's identity; for a merged Entity, the identity of the Entity it was merged into
 * @param resolution {@code created}, {@code merged} or {@code review_pending}
 * @param mergedInto for a merged Entity, the Entity it was merged into, otherwise null
 * @param duplicateOf for a {@code review_pending} Entity, the Entity it was queued for review against, otherwise null
 * @param userId the user whose memory the Entity belongs to, or null for a shared Entity
 * @param error why the service did not write the Entity, or null
 */
public record BulkEntityOutcome(
        int index,
        String name,
        String type,
        UUID id,
        String resolution,
        UUID mergedInto,
        UUID duplicateOf,
        String userId,
        String error) {
    public Optional<UUID> getId() {
        return Optional.ofNullable(id);
    }

    public Optional<String> getResolution() {
        return Optional.ofNullable(resolution);
    }

    public Optional<UUID> getMergedInto() {
        return Optional.ofNullable(mergedInto);
    }

    public Optional<UUID> getDuplicateOf() {
        return Optional.ofNullable(duplicateOf);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }

    public Optional<String> getError() {
        return Optional.ofNullable(error);
    }
}
