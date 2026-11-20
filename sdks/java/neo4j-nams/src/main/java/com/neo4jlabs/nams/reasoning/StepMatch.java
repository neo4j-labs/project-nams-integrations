package com.neo4jlabs.nams.reasoning;

import java.util.Optional;

/**
 * A Reasoning Step that a step search found, with what the search adds beside it.
 *
 * @param step the Reasoning Step, read as a Reasoning Trace reads its steps
 * @param score the similarity the search ranked the step by, or null for a text match
 * @param task the task of the step's Reasoning Trace, or null for a step recorded without one
 * @param outcome the outcome of the step's Reasoning Trace, or null until it is completed
 * @param success whether the step's Reasoning Trace succeeded, or null until it is completed
 */
public record StepMatch(ReasoningStep step, Double score, String task, String outcome, Boolean success) {
    public Optional<Double> getScore() {
        return Optional.ofNullable(score);
    }

    public Optional<String> getTask() {
        return Optional.ofNullable(task);
    }

    public Optional<String> getOutcome() {
        return Optional.ofNullable(outcome);
    }

    public Optional<Boolean> getSuccess() {
        return Optional.ofNullable(success);
    }
}
