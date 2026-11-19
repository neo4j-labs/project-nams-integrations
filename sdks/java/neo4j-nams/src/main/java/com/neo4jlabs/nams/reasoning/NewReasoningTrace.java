package com.neo4jlabs.nams.reasoning;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Input for starting a Reasoning Trace. The metadata and the triggering message are REST only: the bridge transport
 * fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} when either is given.
 *
 * @param task the task
 * @param metadata an immutable map of the trace's metadata, in the order given; empty for none
 * @param triggeredByMessageId the message that started the trace, or null
 */
public record NewReasoningTrace(String task, Map<String, String> metadata, UUID triggeredByMessageId) {
    public NewReasoningTrace {
        metadata = ReasoningTrace.immutableCopy(metadata);
    }

    public NewReasoningTrace(String task) {
        this(task, null, null);
    }

    public Optional<UUID> getTriggeredByMessageId() {
        return Optional.ofNullable(triggeredByMessageId);
    }
}
