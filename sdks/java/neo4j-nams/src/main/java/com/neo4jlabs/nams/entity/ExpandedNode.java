package com.neo4jlabs.nams.entity;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A node of an {@link ExpandedGraph}, of any memory label.
 *
 * @param id the node's identity
 * @param labels an immutable list of its labels, such as {@code Entity} or {@code Message}
 * @param properties an immutable map of its properties as the service stores them, with their keys as written
 */
public record ExpandedNode(String id, List<String> labels, Map<String, Object> properties) {
    public ExpandedNode {
        labels = labels == null ? List.of() : List.copyOf(labels);
        properties = properties == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(properties));
    }
}
