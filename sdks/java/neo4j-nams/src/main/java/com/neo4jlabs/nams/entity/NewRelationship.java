package com.neo4jlabs.nams.entity;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A relationship of {@link LongTermMemory#addRelationship(NewRelationship)} or of
 * {@link LongTermMemory#bulkAddRelationships(java.util.List)}. Both Entities must belong to the user's memory, or,
 * without a user ID, to one user's or both be shared. A blank user ID throws {@link IllegalArgumentException} with the
 * message {@code userId must not be blank}.
 *
 * @param sourceId the Entity the relationship starts at
 * @param targetId the Entity the relationship ends at
 * @param relationshipType the relationship type
 * @param confidence the confidence, above 0 up to 1, or null for the service's 1; one outside that range fails the
 *     methods that take the record before any request
 * @param properties the relationship's properties, sent as they are; null becomes an immutable empty map, omitted on
 *     the wire
 * @param userId the user whose memory both Entities must belong to, or null
 */
public record NewRelationship(
        UUID sourceId,
        UUID targetId,
        String relationshipType,
        Double confidence,
        Map<String, ?> properties,
        String userId) {
    public NewRelationship {
        properties = properties == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        UserIds.requireNotBlank(userId);
    }

    public Optional<Double> getConfidence() {
        return Optional.ofNullable(confidence);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
