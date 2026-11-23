package com.neo4jlabs.nams.entity;

/**
 * A relationship of an {@link ExpandedGraph}. Its identity is the same in every expansion.
 *
 * @param id the relationship's identity
 * @param sourceId the node it starts at
 * @param targetId the node it ends at
 * @param type its type
 * @param legacyType the type it was first stored under, or empty
 * @param confidence its confidence
 * @param method how it was written, or empty
 * @param predicate the type as the caller wrote it, when the service stored the relationship under its fallback type;
 *     otherwise empty
 * @param sourceMessageCount the messages it was extracted from
 */
public record ExpandedEdge(
        String id,
        String sourceId,
        String targetId,
        String type,
        String legacyType,
        double confidence,
        String method,
        String predicate,
        int sourceMessageCount) {}
