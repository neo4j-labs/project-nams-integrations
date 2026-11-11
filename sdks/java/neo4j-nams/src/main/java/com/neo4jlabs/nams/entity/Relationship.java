package com.neo4jlabs.nams.entity;

import java.util.UUID;

/**
 * A typed relationship between two Entities.
 *
 * @param id the relationship's identity
 * @param sourceId the Entity the relationship starts at
 * @param targetId the Entity the relationship ends at
 * @param relationshipType the relationship type
 */
public record Relationship(String id, UUID sourceId, UUID targetId, String relationshipType) {}
