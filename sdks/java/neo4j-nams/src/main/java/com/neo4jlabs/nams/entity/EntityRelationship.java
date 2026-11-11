package com.neo4jlabs.nams.entity;

import java.util.Optional;
import java.util.UUID;

/**
 * A relationship from an Entity to another Entity, as an Entity read lists it.
 *
 * @param id the relationship's identity; the hosted service does not always make it a UUID
 * @param type the relationship type
 * @param targetId the related Entity
 * @param targetName the related Entity's name, or null
 */
public record EntityRelationship(String id, String type, UUID targetId, String targetName) {
    public Optional<String> getTargetName() {
        return Optional.ofNullable(targetName);
    }
}
