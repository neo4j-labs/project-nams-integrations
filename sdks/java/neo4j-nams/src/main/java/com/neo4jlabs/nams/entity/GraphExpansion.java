package com.neo4jlabs.nams.entity;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * An expansion of the graph around one node of any memory label: an Entity, a Message, a Conversation, a Reasoning
 * Trace and so on. A blank user ID throws {@link IllegalArgumentException} with the message
 * {@code userId must not be blank}.
 *
 * @param nodeId the node to expand
 * @param loadedIds the nodes already shown, whose relationships to the new neighbours the service includes; null
 *     becomes an immutable empty list. The service takes 1000 at most.
 * @param depth the hops to walk, 1 through 3, or null for the service's 1
 * @param userId the user whose memory to expand within, or null for every user's and the shared one
 */
public record GraphExpansion(String nodeId, List<String> loadedIds, Integer depth, String userId) {
    public GraphExpansion {
        Objects.requireNonNull(nodeId, "nodeId");
        loadedIds = loadedIds == null ? List.of() : List.copyOf(loadedIds);
        UserIds.requireNotBlank(userId);
    }

    public Optional<Integer> getDepth() {
        return Optional.ofNullable(depth);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
