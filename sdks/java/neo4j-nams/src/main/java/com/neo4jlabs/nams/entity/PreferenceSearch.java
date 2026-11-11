package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * Preference search input.
 *
 * @param query the search text
 * @param category the category to search, or null for every category
 * @param limit the maximum number of preferences; 10 when not given
 */
public record PreferenceSearch(String query, String category, int limit) {
    private static final int DEFAULT_LIMIT = 10;

    public PreferenceSearch(String query) {
        this(query, null, DEFAULT_LIMIT);
    }

    public Optional<String> getCategory() {
        return Optional.ofNullable(category);
    }
}
