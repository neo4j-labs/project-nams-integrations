package com.neo4jlabs.nams.ontology;

import java.util.List;
import java.util.Optional;

/**
 * The migration that a job runs, from one version of an Ontology to another.
 *
 * @param fromVersionId the version whose types the graph has
 * @param toVersionId the version to migrate the graph to
 * @param typeMappings an immutable list of the type mappings to apply
 * @param dryRun whether the job only counts the nodes that would change
 * @param batchSize the nodes of one transaction, or null for the service's default of 1000
 * @param dedupByName whether the job merges same-name Entities of one type after the mappings
 */
public record MigrationSpec(
        String fromVersionId,
        String toVersionId,
        List<TypeMapping> typeMappings,
        boolean dryRun,
        Integer batchSize,
        boolean dedupByName) {
    public MigrationSpec {
        typeMappings = typeMappings == null ? List.of() : List.copyOf(typeMappings);
    }

    /**
     * A migration that changes the graph, in batches of the service's default size.
     *
     * @param fromVersionId the version whose types the graph has
     * @param toVersionId the version to migrate the graph to
     * @param typeMappings the type mappings to apply
     */
    public MigrationSpec(String fromVersionId, String toVersionId, List<TypeMapping> typeMappings) {
        this(fromVersionId, toVersionId, typeMappings, false, null, false);
    }

    public Optional<Integer> getBatchSize() {
        return Optional.ofNullable(batchSize);
    }
}
