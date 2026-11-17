package com.neo4jlabs.nams.entity;

import java.util.Optional;
import java.util.UUID;

/**
 * How the service resolved the name of an Entity that {@code addEntity} sent.
 *
 * @param outcome the service's resolution, {@code merged}
 * @param mergedInto the existing Entity
 * @param confidence the confidence of the match, or null when the service sends none
 */
public record EntityResolution(String outcome, UUID mergedInto, Double confidence) {
    public Optional<Double> getConfidence() {
        return Optional.ofNullable(confidence);
    }
}
