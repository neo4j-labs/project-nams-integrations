package com.neo4jlabs.nams.entity;

import java.util.Optional;
import java.util.UUID;

/**
 * A stored user preference. Equality is by identity.
 *
 * @param id the preference's identity
 * @param category its category
 * @param preference the preference
 * @param context the context it applies in, or null
 */
public record Preference(UUID id, String category, String preference, String context) {
    public Optional<String> getContext() {
        return Optional.ofNullable(context);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof Preference that && java.util.Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hashCode(id);
    }
}
