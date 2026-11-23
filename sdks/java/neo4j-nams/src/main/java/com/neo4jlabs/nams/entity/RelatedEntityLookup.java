package com.neo4jlabs.nams.entity;

import java.util.Optional;
import java.util.UUID;

/**
 * A lookup of the Entities that relationships between Entities reach from one Entity, in both directions. A limit and
 * a user ID are REST only: on the bridge either fails the future with
 * {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request. A blank user ID throws
 * {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * @param entityId the Entity to start at
 * @param relationshipType the relationship type to walk, or null for every type; the hosted service normalizes it as
 *     {@code addRelationship} does, so {@code works at} is {@code WORKS_AT}
 * @param depth the hops to walk; the REST transport takes 1 through 3
 * @param limit the maximum number of Entities, or null for the service default of 50
 * @param userId the user whose memory to walk, or null for every user's and the shared one
 */
public record RelatedEntityLookup(UUID entityId, String relationshipType, int depth, Integer limit, String userId) {
    public RelatedEntityLookup {
        UserIds.requireNotBlank(userId);
    }

    public Optional<String> getRelationshipType() {
        return Optional.ofNullable(relationshipType);
    }

    public Optional<Integer> getLimit() {
        return Optional.ofNullable(limit);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
