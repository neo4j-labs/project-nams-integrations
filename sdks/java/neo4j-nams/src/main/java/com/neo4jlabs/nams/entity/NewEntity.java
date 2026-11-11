package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * Entity creation input.
 *
 * @param name the Entity's name
 * @param type its type
 * @param description its description, or null
 */
public record NewEntity(String name, String type, String description) {
    public NewEntity(String name, String type) {
        this(name, type, null);
    }

    public Optional<String> getDescription() {
        return Optional.ofNullable(description);
    }
}
