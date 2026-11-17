package com.neo4jlabs.nams.entity;

import java.util.List;

/**
 * Entities in service order, most recently updated first.
 *
 * @param entities an immutable list of Entities
 * @param truncated whether the hosted service returned as many Entities as the
 *        limit (50 when none is sent), so there may be more; the service has no
 *        cursor for this list, and the bridge transport reports false
 */
public record EntityList(List<Entity> entities, boolean truncated) {
    public EntityList {
        entities = entities == null ? List.of() : List.copyOf(entities);
    }
}
