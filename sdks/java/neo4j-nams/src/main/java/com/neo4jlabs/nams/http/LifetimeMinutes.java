package com.neo4jlabs.nams.http;

/**
 * The lifetime in minutes that a new API key or workspace carries, checked before any request: a service release that
 * does not know the field ignores it, so what was to be temporary would stay.
 */
final class LifetimeMinutes {
    private static final int MIN = 5;
    private static final int MAX = 1440;

    private LifetimeMinutes() {}

    static void requireServed(String operation, String field, Integer minutes) {
        if (minutes != null && (minutes < MIN || minutes > MAX)) {
            throw new IllegalArgumentException("%s needs %s from %d to %d on the REST transport: NAMS requires it"
                    .formatted(operation, field, MIN, MAX));
        }
    }
}
