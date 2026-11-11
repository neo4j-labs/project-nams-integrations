package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * Preference creation input.
 *
 * @param category the preference's category
 * @param preference the preference
 * @param context the context it applies in, or null
 */
public record NewPreference(String category, String preference, String context) {
    public NewPreference(String category, String preference) {
        this(category, preference, null);
    }

    public Optional<String> getContext() {
        return Optional.ofNullable(context);
    }
}
