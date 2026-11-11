package com.neo4jlabs.nams.reasoning;

import java.util.Optional;

/**
 * Input for a step of a TCK reasoning trace; each part is optional.
 *
 * @param thought the thought, or null
 * @param action the action, or null
 * @param observation the observation, or null
 */
public record NewReasoningStep(String thought, String action, String observation) {
    public Optional<String> getThought() {
        return Optional.ofNullable(thought);
    }

    public Optional<String> getAction() {
        return Optional.ofNullable(action);
    }

    public Optional<String> getObservation() {
        return Optional.ofNullable(observation);
    }
}
