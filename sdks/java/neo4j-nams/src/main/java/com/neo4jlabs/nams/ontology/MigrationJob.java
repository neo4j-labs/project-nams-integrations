package com.neo4jlabs.nams.ontology;

import java.util.Optional;

/**
 * An asynchronous migration that re-labels the Entities of the graph. Its times are as the service writes them.
 *
 * @param id the job's identity
 * @param ontologyId the Ontology it migrates to, or null
 * @param workspaceId the workspace it runs in, or null
 * @param spec what it runs, or null when the service sends none
 * @param status pending, running, paused, completed or failed, or null
 * @param total the nodes it will process
 * @param processed the nodes it has processed
 * @param errored the nodes it failed to process
 * @param errorMessage why it failed, or null
 * @param createdBy who queued it, or null
 * @param createdAt when it was queued, or null
 * @param updatedAt when it last changed, or null
 * @param startedAt when it started, or null
 * @param completedAt when it ended, or null
 */
public record MigrationJob(
        String id,
        String ontologyId,
        String workspaceId,
        MigrationSpec spec,
        String status,
        long total,
        long processed,
        long errored,
        String errorMessage,
        String createdBy,
        String createdAt,
        String updatedAt,
        String startedAt,
        String completedAt) {
    public Optional<MigrationSpec> getSpec() {
        return Optional.ofNullable(spec);
    }
}
