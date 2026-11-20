package com.neo4jlabs.nams.reasoning;

import java.util.Optional;

/**
 * Input for searching Reasoning Steps; a part that is not given is not sent, so the service chooses.
 *
 * @param query the search text
 * @param limit the maximum number of steps, 1 to 50, or null for the service default of 10
 * @param successOnly whether to keep only steps of successful Reasoning Traces, which leaves out a step recorded
 *     without one, or null for every step
 * @param minScore the lowest similarity, 0 to 1, of a vector hit to keep, or null to keep every hit
 * @param userId the user whose Conversations' Reasoning Steps to search, or null for every user's; a blank one
 *     throws {@link IllegalArgumentException} with the message {@code userId must not be blank}
 */
public record StepSearch(String query, Integer limit, Boolean successOnly, Double minScore, String userId) {
    public StepSearch {
        if (userId != null && userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
    }

    public StepSearch(String query, String userId) {
        this(query, null, null, null, userId);
    }

    public Optional<Integer> getLimit() {
        return Optional.ofNullable(limit);
    }

    public Optional<Boolean> getSuccessOnly() {
        return Optional.ofNullable(successOnly);
    }

    public Optional<Double> getMinScore() {
        return Optional.ofNullable(minScore);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
