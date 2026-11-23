package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * An Entity that {@link LongTermMemory#getRelatedEntities(RelatedEntityLookup)} reached. Equality is by the Entity's
 * identity and the hop count.
 *
 * @param entity the Entity
 * @param hops the length of its shortest path from the start Entity, or null on the bridge transport, which does not
 *     report it
 */
public record RelatedEntity(Entity entity, Integer hops) {
    public Optional<Integer> getHops() {
        return Optional.ofNullable(hops);
    }
}
