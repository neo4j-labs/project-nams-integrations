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
 * @param direction {@code "out"} for (entity)-[type]-&gt;(target), {@code "in"} for
 *        (target)-[type]-&gt;(entity), or null when the service does not say; {@code targetId} and
 *        {@code targetName} always name the other Entity
 */
public record EntityRelationship(String id, String type, UUID targetId, String targetName, String direction) {
    public EntityRelationship(String id, String type, UUID targetId, String targetName) {
        this(id, type, targetId, targetName, null);
    }

    public Optional<String> getTargetName() {
        return Optional.ofNullable(targetName);
    }
}
