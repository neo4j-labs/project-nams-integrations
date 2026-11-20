package com.neo4jlabs.nams.ontology;

import java.util.Optional;

/**
 * The workspace's active schema and the version it is bound to, which can be older than its Ontology's latest
 * revision.
 *
 * @param document the active schema, or null when the service sends no ontology
 * @param ontologyId the Ontology of the bound version, or null when the service sends no version
 * @param versionId the bound version, or null when the service sends no version
 * @param revision the bound version's revision, or null when the service sends no version
 * @param validationMode the bound version's validation mode, or null when the service sends no version
 * @param schemaHash the bound version's schema hash, or null
 */
public record ActiveOntology(
        OntologyDocument document,
        String ontologyId,
        String versionId,
        Integer revision,
        String validationMode,
        String schemaHash) {
    public Optional<OntologyDocument> getDocument() {
        return Optional.ofNullable(document);
    }
}
