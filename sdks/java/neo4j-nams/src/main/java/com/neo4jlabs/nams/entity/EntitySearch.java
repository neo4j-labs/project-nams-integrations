package com.neo4jlabs.nams.entity;

import java.util.Optional;

/**
 * A search over Entities by query text, optionally restricted to one open, service-provided type and to one user's
 * memory.
 * A blank user ID throws {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * <p>The type is null when the search is not restricted. With a user ID, only that user's Entities are searched, so
 * shared Entities are left out; without one, every user's Entities and the shared ones are. A type and a user ID are
 * REST only: on the bridge either fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException}
 * without a request.
 *
 * @param query the text to search for
 * @param type the Entity type to restrict the search to, or null
 * @param limit the number of results to ask for
 * @param userId the user whose Entities to search, or null for every user's and the shared ones
 */
public record EntitySearch(String query, String type, int limit, String userId) {
    public EntitySearch {
        UserIds.requireNotBlank(userId);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
