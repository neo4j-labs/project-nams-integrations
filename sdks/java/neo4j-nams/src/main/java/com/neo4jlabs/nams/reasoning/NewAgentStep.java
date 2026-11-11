package com.neo4jlabs.nams.reasoning;

import java.util.Optional;

public record NewAgentStep(
        String reasoning,
        String actionTaken,
        String result) {
    public NewAgentStep(String reasoning, String actionTaken) {
        this(reasoning, actionTaken, null);
    }

    public Optional<String> getResult() {
        return Optional.ofNullable(result);
    }
}
