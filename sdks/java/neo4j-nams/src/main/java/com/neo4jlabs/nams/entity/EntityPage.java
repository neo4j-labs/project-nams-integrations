package com.neo4jlabs.nams.entity;

import java.util.List;
import java.util.Optional;

/**
 * One page of Entities, in service order. The service sends a next cursor whenever the page is full, so the page
 * after a full last one is empty.
 *
 * @param entities an immutable list of Entities
 * @param nextCursor the cursor that reads the next page, or null when there are no more and on the bridge
 */
public record EntityPage(List<Entity> entities, String nextCursor) {
    public EntityPage {
        entities = entities == null ? List.of() : List.copyOf(entities);
        if (nextCursor != null && nextCursor.isEmpty()) {
            nextCursor = null;
        }
    }

    public Optional<String> getNextCursor() {
        return Optional.ofNullable(nextCursor);
    }
}
