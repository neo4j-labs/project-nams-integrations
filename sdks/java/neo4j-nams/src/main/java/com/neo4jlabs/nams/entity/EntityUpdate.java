package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * Entity update input; an absent field is not sent and keeps its value.
 *
 * @param name the new name, or null
 * @param description the new description, or null
 */
public record EntityUpdate(String name, String description) {
    public Optional<String> getName() {
        return Optional.ofNullable(name);
    }

    public Optional<String> getDescription() {
        return Optional.ofNullable(description);
    }
}
