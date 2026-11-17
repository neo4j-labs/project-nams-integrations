package com.neo4jlabs.nams.entity;

import java.util.UUID;

/**
 * A stored subject, predicate, and object triple. Equality is by identity.
 *
 * @param id the fact's identity
 * @param subject its subject
 * @param predicate its predicate
 * @param object its object
 */
public record Fact(UUID id, String subject, String predicate, String object) {
    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof Fact that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
