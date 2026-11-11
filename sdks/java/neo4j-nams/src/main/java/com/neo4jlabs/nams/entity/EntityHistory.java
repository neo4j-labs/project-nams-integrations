package com.neo4jlabs.nams.entity;

import java.util.List;
import java.util.UUID;

/**
 * The mentions of an Entity across Conversations, in service order.
 *
 * @param entityId the Entity
 * @param mentions an immutable list of its mentions
 */
public record EntityHistory(UUID entityId, List<EntityMention> mentions) {
    public EntityHistory {
        mentions = mentions == null ? List.of() : List.copyOf(mentions);
    }
}
