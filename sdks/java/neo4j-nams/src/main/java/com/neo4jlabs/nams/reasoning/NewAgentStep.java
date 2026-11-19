package com.neo4jlabs.nams.reasoning;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Input for recording an Agent Step. The result is null when the action has none yet. The Reasoning Trace and the
 * metadata are REST only: the bridge transport fails the future with
 * {@link com.neo4jlabs.nams.exception.NotSupportedException} when either is given.
 *
 * @param reasoning the application-supplied Reasoning behind the action
 * @param actionTaken the action carried out
 * @param result the result of the action, or null
 * @param traceId the Reasoning Trace of the Conversation to record the step under, as its next step, or null
 * @param metadata an immutable map of the step's metadata, in the order given; empty for none
 */
public record NewAgentStep(
        String reasoning, String actionTaken, String result, UUID traceId, Map<String, String> metadata) {
    public NewAgentStep {
        metadata = ReasoningTrace.immutableCopy(metadata);
    }

    public NewAgentStep(String reasoning, String actionTaken) {
        this(reasoning, actionTaken, null);
    }

    public NewAgentStep(String reasoning, String actionTaken, String result) {
        this(reasoning, actionTaken, result, null, null);
    }

    public Optional<String> getResult() {
        return Optional.ofNullable(result);
    }

    public Optional<UUID> getTraceId() {
        return Optional.ofNullable(traceId);
    }
}
