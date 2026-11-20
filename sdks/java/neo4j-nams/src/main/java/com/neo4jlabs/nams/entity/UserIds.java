package com.neo4jlabs.nams.entity;

/** The check of a user ID that a request carries: a blank one would read as no user at all. */
final class UserIds {
    private UserIds() {}

    static void requireNotBlank(String userId) {
        if (userId != null && userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
    }
}
