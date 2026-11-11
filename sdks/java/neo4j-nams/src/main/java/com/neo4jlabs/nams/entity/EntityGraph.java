package com.neo4jlabs.nams.entity;

import java.util.List;

/**
 * Entities and the relationships among them, for visualization.
 *
 * @param nodes an immutable list of Entities
 * @param edges an immutable list of relationships among them
 */
public record EntityGraph(List<EntityGraphNode> nodes, List<EntityGraphEdge> edges) {
    public EntityGraph {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
        edges = edges == null ? List.of() : List.copyOf(edges);
    }
}
