package com.neo4jlabs.nams.entity;

import java.util.List;

/**
 * The Entities that relationships reach from one Entity, in service order: on the hosted service nearest first, by
 * hop count, then name, then identity.
 *
 * @param entities an immutable list of related Entities
 * @param truncated whether the hosted service reached more Entities than the limit (50 when none is sent); the bridge
 *     transport reports false
 */
public record RelatedEntityList(List<RelatedEntity> entities, boolean truncated) {
    public RelatedEntityList {
        entities = entities == null ? List.of() : List.copyOf(entities);
    }
}
