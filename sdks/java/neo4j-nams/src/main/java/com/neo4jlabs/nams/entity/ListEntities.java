package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * Entity listing input; an absent type or limit is not sent, so the service chooses.
 *
 * @param type the type to list, or null for every type
 * @param limit the maximum number of Entities, or null for the service default
 */
public record ListEntities(String type, Integer limit) {
    public ListEntities() {
        this(null, null);
    }

    public ListEntities(int limit) {
        this(null, limit);
    }

    public Optional<String> getType() {
        return Optional.ofNullable(type);
    }

    public Optional<Integer> getLimit() {
        return Optional.ofNullable(limit);
    }
}
