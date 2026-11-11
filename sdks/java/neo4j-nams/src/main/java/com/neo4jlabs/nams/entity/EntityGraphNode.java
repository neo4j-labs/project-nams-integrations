package com.neo4jlabs.nams.entity;

import java.util.UUID;

/**
 * An Entity in an {@link EntityGraph}.
 *
 * @param id the Entity
 * @param name its name
 * @param type its type
 */
public record EntityGraphNode(UUID id, String name, String type) {}
