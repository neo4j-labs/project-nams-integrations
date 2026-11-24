package com.neo4jlabs.nams.http;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.entity.Entity;
import com.neo4jlabs.nams.entity.EntityRelationship;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The Entity shapes of the hosted service and of the bridge, and their mapping to {@link Entity}. */
final class EntityWire {
    private EntityWire() {}

    /** The hosted service names a relationship's type {@code relationshipType}, with the older {@code relType}. */
    record RestRelationship(
            String id, String relationshipType, String relType, String direction, UUID targetId, String targetName) {
        EntityRelationship relationship() {
            return new EntityRelationship(
                    id, firstNonBlank(relationshipType, relType), targetId, targetName, direction);
        }
    }

    record RestEntity(
            UUID id,
            String name,
            String type,
            String description,
            String createdAt,
            List<RestRelationship> relationships,
            String userId,
            Double confidence,
            String sourceStage) {
        Entity entity() {
            return new Entity(
                    id,
                    name,
                    type,
                    description,
                    RestCalls.instant(createdAt),
                    relationships == null
                            ? null
                            : relationships.stream()
                                    .map(relationship -> Objects.requireNonNull(relationship, "relationship")
                                            .relationship())
                                    .toList(),
                    null,
                    userId == null || userId.isEmpty() ? null : userId,
                    confidence,
                    sourceStage);
        }
    }

    record BridgeRelationship(
            String id,
            String type,
            @JsonProperty("relationship_type") String relationshipType,
            @JsonProperty("target_id") UUID targetId,
            @JsonProperty("target_name") String targetName) {
        EntityRelationship relationship() {
            return new EntityRelationship(id, firstNonBlank(type, relationshipType), targetId, targetName);
        }
    }

    record BridgeEntity(
            UUID id,
            String name,
            String type,
            String description,
            @JsonProperty("created_at") String createdAt,
            List<BridgeRelationship> relationships) {
        Entity entity() {
            return new Entity(
                    id,
                    name,
                    type,
                    description,
                    BridgeCalls.instant(createdAt),
                    relationships == null
                            ? null
                            : relationships.stream()
                                    .map(relationship -> Objects.requireNonNull(relationship, "relationship")
                                            .relationship())
                                    .toList());
        }
    }

    static List<Entity> entities(List<RestEntity> entities) {
        return RestCalls.nullToEmpty(entities).stream()
                .map(entity -> Objects.requireNonNull(entity, "entity").entity())
                .toList();
    }

    static List<Entity> entities(BridgeEntity[] entities) {
        return java.util.Arrays.stream(entities)
                .map(entity -> Objects.requireNonNull(entity, "entity").entity())
                .toList();
    }

    private static String firstNonBlank(String... values) {
        for (var value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
