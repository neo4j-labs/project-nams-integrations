package com.neo4jlabs.nams.entity;

import java.util.List;

/**
 * Entities and the relationships among them, for visualization.
 *
 * @param nodes an immutable list of Entities
 * @param edges an immutable list of relationships among them
 * @param truncated whether the hosted service reports that it returned as many
 *        nodes as the limit (250 when none is sent), so the graph may have
 *        more; the bridge transport reports false
 */
public record EntityGraph(List<EntityGraphNode> nodes, List<EntityGraphEdge> edges, boolean truncated) {
    public EntityGraph {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
        edges = edges == null ? List.of() : List.copyOf(edges);
    }

    public EntityGraph(List<EntityGraphNode> nodes, List<EntityGraphEdge> edges) {
        this(nodes, edges, false);
    }
}
