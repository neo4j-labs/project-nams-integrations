package com.neo4jlabs.nams.reasoning;

import java.util.List;
import java.util.UUID;

/**
 * The Agent Steps that influenced an Entity, in service order.
 *
 * @param entityId the Entity
 * @param steps an immutable list of live Agent Steps
 */
public record EntityProvenance(UUID entityId, List<AgentStep> steps) {
    public EntityProvenance {
        steps = steps == null ? List.of() : List.copyOf(steps);
    }
}
