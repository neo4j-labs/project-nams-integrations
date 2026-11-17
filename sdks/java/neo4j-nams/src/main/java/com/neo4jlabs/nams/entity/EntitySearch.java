package com.neo4jlabs.nams.entity;

/**
 * A search over Entities by query text, optionally restricted to one open, service-provided type.
 *
 * <p>The limit is 10 when not given. The type is null when the search is not restricted.
 *
 * @param query the text to search for
 * @param type the Entity type to restrict the search to, or null
 * @param limit the number of results to ask for
 */
public record EntitySearch(String query, String type, int limit) {
    private static final int DEFAULT_LIMIT = 10;

    public EntitySearch(String query) {
        this(query, null, DEFAULT_LIMIT);
    }

    public EntitySearch(String query, int limit) {
        this(query, null, limit);
    }

    public EntitySearch(String query, String type) {
        this(query, type, DEFAULT_LIMIT);
    }
}
