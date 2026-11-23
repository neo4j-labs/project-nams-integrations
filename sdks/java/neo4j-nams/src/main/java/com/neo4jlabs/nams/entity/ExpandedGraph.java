package com.neo4jlabs.nams.entity;

import java.util.List;

/**
 * The neighbourhood of a node, from {@link LongTermMemory#expandGraph(GraphExpansion)}.
 *
 * @param nodes an immutable list of the new neighbours, nearest first and then most recently updated: neither the
 *     node nor the loaded ones
 * @param edges an immutable list of the relationships among the node, the loaded nodes and the new neighbours
 * @param truncated whether the service found more new neighbours than it returned: {@code total} is above
 *     {@code shown}
 * @param total the new neighbours that the service found
 * @param shown the new neighbours that it returned, 200 at most
 */
public record ExpandedGraph(
        List<ExpandedNode> nodes, List<ExpandedEdge> edges, boolean truncated, int total, int shown) {
    public ExpandedGraph {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
        edges = edges == null ? List.of() : List.copyOf(edges);
    }
}
