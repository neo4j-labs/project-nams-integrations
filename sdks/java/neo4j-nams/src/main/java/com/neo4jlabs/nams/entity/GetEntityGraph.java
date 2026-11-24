package com.neo4jlabs.nams.entity;

import java.time.Instant;
import java.util.Optional;

/**
 * Entity graph input; an absent value is not sent, so the service chooses. Every part is REST only: on the bridge
 * each fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
 * A blank user ID throws {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * @param limit the maximum number of nodes, from 1 through 1000, or null for the service's default of 250
 * @param userId the user whose Entities to read, or null for every user's and the shared ones
 * @param type the type of the Entities to read, compared without regard to case, or null for every type;
 *     {@code __other__} reads those whose type the active Ontology does not declare
 * @param from the earliest creation time to read, inclusive, or null for none
 * @param to the latest creation time to read, inclusive, or null for none
 */
public record GetEntityGraph(Integer limit, String userId, String type, Instant from, Instant to) {
    public GetEntityGraph {
        UserIds.requireNotBlank(userId);
    }

    public GetEntityGraph(Integer limit, String userId) {
        this(limit, userId, null, null, null);
    }

    public GetEntityGraph(String userId) {
        this(null, userId, null, null, null);
    }

    public Optional<Integer> getLimit() {
        return Optional.ofNullable(limit);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }

    public Optional<String> getType() {
        return Optional.ofNullable(type);
    }

    public Optional<Instant> getFrom() {
        return Optional.ofNullable(from);
    }

    public Optional<Instant> getTo() {
        return Optional.ofNullable(to);
    }
}
