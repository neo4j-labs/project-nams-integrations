package com.neo4jlabs.nams.reasoning;

import java.util.Optional;

/**
 * Input for recording an Agent Step. The result is null when the action has none yet.
 *
 * @param reasoning the application-supplied Reasoning behind the action
 * @param actionTaken the action carried out
 * @param result the result of the action, or null
 */
public record NewAgentStep(String reasoning, String actionTaken, String result) {
    public NewAgentStep(String reasoning, String actionTaken) {
        this(reasoning, actionTaken, null);
    }

    public Optional<String> getResult() {
        return Optional.ofNullable(result);
    }
}
