package com.neo4jlabs.nams.entity;

import java.util.UUID;

/**
 * The outcome of merging one Entity into another.
 *
 * @param sourceId the Entity merged away
 * @param targetId the Entity that remains
 * @param status the service's merge status
 */
public record EntityMergeResult(UUID sourceId, UUID targetId, String status) {}
