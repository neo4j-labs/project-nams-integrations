package com.neo4jlabs.nams.ontology;

import com.neo4jlabs.nams.MemoryClient;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The Ontologies that extraction validates against. Obtained from {@link MemoryClient#ontology()}. Hosted-only:
 * on the bridge transport each operation fails with {@link com.neo4jlabs.nams.exception.NotSupportedException}
 * before any request.
 */
public interface OntologyClient {
    /**
     * Lists the system templates and the workspace's own Ontologies.
     *
     * @return a future containing an immutable list of summaries
     */
    CompletableFuture<List<OntologySummary>> list();

    /**
     * Reads one Ontology, system or workspace-owned, with its version history.
     *
     * @param ontologyId the Ontology to read
     * @return a future containing the Ontology
     */
    CompletableFuture<Ontology> get(String ontologyId);

    /**
     * Reads one revision of an Ontology, with its schema.
     *
     * @param ontologyId the Ontology
     * @param revision the revision, from 1
     * @return a future containing the version
     */
    CompletableFuture<OntologyVersion> getVersion(String ontologyId, int revision);

    /**
     * Reads the workspace's active schema and the version it is bound to, which can be older than its Ontology's
     * latest revision.
     *
     * @return a future containing the active schema and its binding
     */
    CompletableFuture<ActiveOntology> getActive();

    /**
     * Copies a system template into a workspace-owned Ontology.
     *
     * @param templateName the template's name
     * @return a future containing the first revision of the copy
     */
    CompletableFuture<OntologyVersion> cloneTemplate(String templateName);

    /**
     * Stores a schema as a new workspace-owned Ontology, which the service names from the schema's domain.
     *
     * @param revision the schema, its validation mode, and a note
     * @return a future containing the first revision
     */
    CompletableFuture<OntologyVersion> create(NewOntologyRevision revision);

    /**
     * Stores a schema as the next revision of a workspace-owned Ontology. Revisions are immutable.
     *
     * @param ontologyId the Ontology to revise
     * @param revision the schema, its validation mode, and a note
     * @return a future containing the new revision
     */
    CompletableFuture<OntologyVersion> update(String ontologyId, NewOntologyRevision revision);

    /**
     * Binds a version: extraction validates against it from now on.
     *
     * @param versionId the version to bind
     * @return a future containing the bound version
     */
    CompletableFuture<OntologyVersion> activate(String versionId);

    /**
     * Deletes a workspace-owned Ontology.
     *
     * @param ontologyId the Ontology to delete
     * @return a future that completes with null when the Ontology is deleted
     */
    CompletableFuture<Void> delete(String ontologyId);

    /**
     * Converts an Arrows, Neo4j Data Importer, RDF, GraphQL, Cypher, LinkML or native document into a draft, which
     * the service does not store.
     *
     * @param document the document or its URL, and the converter
     * @return a future containing the draft and the conversion's warnings
     */
    CompletableFuture<OntologyImportResult> importDocument(ImportDocument document);

    /**
     * Reports how two revisions of an Ontology differ.
     *
     * @param ontologyId the Ontology
     * @param fromRevision the earlier revision
     * @param toRevision the later revision
     * @return a future containing the differences
     */
    CompletableFuture<OntologyDiff> diff(String ontologyId, int fromRevision, int toRevision);

    /**
     * Queues a migration that re-labels the Entities of the graph. The job runs on the service; poll
     * {@link #getMigration(String)} for its progress.
     *
     * @param ontologyId the Ontology to migrate to
     * @param spec the versions and type mappings
     * @return a future containing the queued job
     */
    CompletableFuture<MigrationJob> migrate(String ontologyId, MigrationSpec spec);

    /**
     * Reads a migration job.
     *
     * @param jobId the job to read
     * @return a future containing the job
     */
    CompletableFuture<MigrationJob> getMigration(String jobId);
}
