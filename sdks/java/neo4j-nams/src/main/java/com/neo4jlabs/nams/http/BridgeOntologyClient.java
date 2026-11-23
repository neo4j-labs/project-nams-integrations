package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.ontology.ActiveOntology;
import com.neo4jlabs.nams.ontology.ImportDocument;
import com.neo4jlabs.nams.ontology.MigrationJob;
import com.neo4jlabs.nams.ontology.MigrationSpec;
import com.neo4jlabs.nams.ontology.NewOntologyRevision;
import com.neo4jlabs.nams.ontology.Ontology;
import com.neo4jlabs.nams.ontology.OntologyClient;
import com.neo4jlabs.nams.ontology.OntologyDiff;
import com.neo4jlabs.nams.ontology.OntologyImportResult;
import com.neo4jlabs.nams.ontology.OntologySummary;
import com.neo4jlabs.nams.ontology.OntologyVersion;
import com.neo4jlabs.nams.ontology.PendingType;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The ontology namespace over the TCK bridge protocol, which has no ontology method: each operation fails with
 * {@link NotSupportedException} before any request.
 */
final class BridgeOntologyClient implements OntologyClient {
    private final BridgeCalls bridge;

    BridgeOntologyClient(BridgeCalls bridge) {
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<List<OntologySummary>> list() {
        return bridge.notSupported("listOntologies");
    }

    @Override
    public CompletableFuture<Ontology> get(String ontologyId) {
        return bridge.notSupported("getOntology");
    }

    @Override
    public CompletableFuture<OntologyVersion> getVersion(String ontologyId, int revision) {
        return bridge.notSupported("getOntologyVersion");
    }

    @Override
    public CompletableFuture<ActiveOntology> getActive() {
        return bridge.notSupported("getActiveOntology");
    }

    @Override
    public CompletableFuture<OntologyVersion> cloneTemplate(String templateName) {
        return bridge.notSupported("cloneOntologyTemplate");
    }

    @Override
    public CompletableFuture<OntologyVersion> create(NewOntologyRevision revision) {
        return bridge.notSupported("createOntology");
    }

    @Override
    public CompletableFuture<OntologyVersion> update(String ontologyId, NewOntologyRevision revision) {
        return bridge.notSupported("updateOntology");
    }

    @Override
    public CompletableFuture<OntologyVersion> activate(String versionId) {
        return bridge.notSupported("activateOntology");
    }

    @Override
    public CompletableFuture<Void> delete(String ontologyId) {
        return bridge.notSupported("deleteOntology");
    }

    @Override
    public CompletableFuture<OntologyImportResult> importDocument(ImportDocument document) {
        return bridge.notSupported("importOntologyDocument");
    }

    @Override
    public CompletableFuture<OntologyDiff> diff(String ontologyId, int fromRevision, int toRevision) {
        return bridge.notSupported("diffOntology");
    }

    @Override
    public CompletableFuture<MigrationJob> migrate(String ontologyId, MigrationSpec spec) {
        return bridge.notSupported("migrateOntology");
    }

    @Override
    public CompletableFuture<MigrationJob> getMigration(String jobId) {
        return bridge.notSupported("getOntologyMigration");
    }

    @Override
    public CompletableFuture<List<PendingType>> listPendingTypes() {
        return bridge.notSupported("listPendingTypes");
    }

    @Override
    public CompletableFuture<List<PendingType>> listPendingTypes(String ontologyId) {
        RestOntologyClient.requireNotBlankOntologyId(ontologyId);
        return bridge.notSupported("listPendingTypes");
    }

    @Override
    public CompletableFuture<OntologyVersion> mapPendingType(String ontologyId, String pendingTypeId, String target) {
        return bridge.notSupported("mapPendingType");
    }
}
