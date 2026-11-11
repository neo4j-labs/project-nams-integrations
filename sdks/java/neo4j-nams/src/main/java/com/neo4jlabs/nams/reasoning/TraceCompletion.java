package com.neo4jlabs.nams.reasoning;

import java.util.Optional;

/**
 * Input for completing a TCK reasoning trace; each part is optional.
 *
 * @param outcome the outcome, or null
 * @param success whether the task succeeded, or null
 */
public record TraceCompletion(String outcome, Boolean success) {
    public Optional<String> getOutcome() {
        return Optional.ofNullable(outcome);
    }

    public Optional<Boolean> getSuccess() {
        return Optional.ofNullable(success);
    }
}
