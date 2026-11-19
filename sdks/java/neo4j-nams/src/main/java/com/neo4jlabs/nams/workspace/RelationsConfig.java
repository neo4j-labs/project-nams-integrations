package com.neo4jlabs.nams.workspace;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A workspace's typed-relation allowlist. A null component is one that the service did not send, or that
 * {@link WorkspaceClient#setRelationsConfig(RelationsConfig)} leaves to the service's default, not to its stored
 * value; the set sends neither {@code ontologyTypes} nor {@code effectiveAllowedTypes}. The lists and the map are
 * immutable.
 *
 * @param enabled whether the service types relationships, or null
 * @param allowedTypes the relationship types that the workspace allows, or null
 * @param fallbackType the type of a relationship outside the allowed ones, or null
 * @param minConfidence the lowest confidence of a relationship that the service keeps, or null
 * @param customDescriptions a description per relationship type, keyed as written, or null
 * @param ontologyTypes read-only: the types that the active ontology declares, or null
 * @param effectiveAllowedTypes read-only: {@code allowedTypes} and {@code ontologyTypes} together, or null
 */
public record RelationsConfig(
        Boolean enabled,
        List<String> allowedTypes,
        String fallbackType,
        Double minConfidence,
        Map<String, String> customDescriptions,
        List<String> ontologyTypes,
        List<String> effectiveAllowedTypes) {
    /** Copies the lists and the map, keeping the map's order. */
    public RelationsConfig {
        allowedTypes = allowedTypes == null ? null : List.copyOf(allowedTypes);
        customDescriptions = customDescriptions == null
                ? null
                : Collections.unmodifiableMap(new LinkedHashMap<>(customDescriptions));
        ontologyTypes = ontologyTypes == null ? null : List.copyOf(ontologyTypes);
        effectiveAllowedTypes = effectiveAllowedTypes == null ? null : List.copyOf(effectiveAllowedTypes);
    }

    /**
     * Returns a config with every component null, which sets the service's defaults.
     *
     * @return the config
     */
    public static RelationsConfig defaults() {
        return new RelationsConfig(null, null, null, null, null, null, null);
    }

    /**
     * Returns a copy with {@code enabled} set.
     *
     * @param value whether the service types relationships
     * @return the copy
     */
    public RelationsConfig withEnabled(boolean value) {
        return new RelationsConfig(
                value,
                allowedTypes,
                fallbackType,
                minConfidence,
                customDescriptions,
                ontologyTypes,
                effectiveAllowedTypes);
    }

    /**
     * Returns a copy with {@code allowedTypes} set.
     *
     * @param value the relationship types that the workspace allows
     * @return the copy
     * @throws NullPointerException if {@code value} or one of its types is null
     */
    public RelationsConfig withAllowedTypes(List<String> value) {
        return new RelationsConfig(
                enabled,
                List.copyOf(value),
                fallbackType,
                minConfidence,
                customDescriptions,
                ontologyTypes,
                effectiveAllowedTypes);
    }

    /**
     * Returns a copy with {@code fallbackType} set.
     *
     * @param value the type of a relationship outside the allowed ones
     * @return the copy
     */
    public RelationsConfig withFallbackType(String value) {
        return new RelationsConfig(
                enabled, allowedTypes, value, minConfidence, customDescriptions, ontologyTypes, effectiveAllowedTypes);
    }

    /**
     * Returns a copy with {@code minConfidence} set.
     *
     * @param value the lowest confidence of a relationship that the service keeps
     * @return the copy
     */
    public RelationsConfig withMinConfidence(double value) {
        return new RelationsConfig(
                enabled, allowedTypes, fallbackType, value, customDescriptions, ontologyTypes, effectiveAllowedTypes);
    }

    /**
     * Returns a copy with {@code customDescriptions} set.
     *
     * @param value a description per relationship type, keyed as written
     * @return the copy
     * @throws NullPointerException if {@code value} is null
     */
    public RelationsConfig withCustomDescriptions(Map<String, String> value) {
        return new RelationsConfig(
                enabled,
                allowedTypes,
                fallbackType,
                minConfidence,
                new LinkedHashMap<>(value),
                ontologyTypes,
                effectiveAllowedTypes);
    }
}
