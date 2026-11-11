package com.neo4jlabs.nams.entity;

import java.util.UUID;

/**
 * A relationship in an {@link EntityGraph}.
 *
 * @param id the edge's identity; the hosted service builds it from the endpoints and type
 * @param source the Entity the relationship starts at
 * @param target the Entity the relationship ends at
 * @param type the relationship type
 */
public record EntityGraphEdge(String id, UUID source, UUID target, String type) {}
