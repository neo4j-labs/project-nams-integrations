package com.neo4jlabs.nams.reasoning;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Input for completing a Reasoning Trace; each part is optional. The error kind, the metrics and the related Entities
 * are REST only: the bridge transport fails the future with
 * {@link com.neo4jlabs.nams.exception.NotSupportedException} when one is given.
 *
 * @param outcome the outcome, or null
 * @param success whether the task succeeded, or null
 * @param errorKind an indexable error category, such as {@code timeout} or {@code no_results}, or null
 * @param metrics an immutable map of the metrics, by the caller's names, in the order given; empty for none
 * @param relatedEntityIds an immutable list of the Entities the run touched, which the service records from the
 *     trace's last step; empty for none
 */
public record TraceCompletion(
        String outcome, Boolean success, String errorKind, Map<String, Double> metrics, List<UUID> relatedEntityIds) {
    /**
     * Copies the parts.
     *
     * @throws IllegalArgumentException when a metric is null, NaN or infinite, which JSON cannot carry
     */
    public TraceCompletion {
        metrics = ReasoningTrace.immutableCopy(metrics);
        metrics.forEach((name, value) -> {
            if (value == null || !Double.isFinite(value)) {
                throw new IllegalArgumentException("metric \"" + name + "\" must be a finite number");
            }
        });
        relatedEntityIds = relatedEntityIds == null ? List.of() : List.copyOf(relatedEntityIds);
    }

    public TraceCompletion(String outcome, Boolean success) {
        this(outcome, success, null, null, null);
    }

    public Optional<String> getOutcome() {
        return Optional.ofNullable(outcome);
    }

    public Optional<Boolean> getSuccess() {
        return Optional.ofNullable(success);
    }

    public Optional<String> getErrorKind() {
        return Optional.ofNullable(errorKind);
    }
}
