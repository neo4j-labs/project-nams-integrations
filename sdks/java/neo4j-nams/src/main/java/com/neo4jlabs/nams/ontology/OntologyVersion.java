package com.neo4jlabs.nams.ontology;

import java.util.Optional;

/**
 * One immutable revision of an Ontology.
 *
 * @param id the version's identity, which {@link OntologyClient#activate(String)} binds
 * @param ontologyId the Ontology it belongs to
 * @param revision its revision number, from 1
 * @param validationMode how extraction validates against it: strict, permissive or review
 * @param document its schema, or null when the service sends one that is not a document
 * @param schemaHash the hash of its schema, or null
 * @param parentVersionId the version it was made from, or null
 * @param semverTag its semantic version tag, or null
 * @param createdBy who made it, or null
 * @param createdAt when it was made, as the service writes it, or null
 * @param message its commit-style note, or null
 */
public record OntologyVersion(
        String id,
        String ontologyId,
        int revision,
        String validationMode,
        OntologyDocument document,
        String schemaHash,
        String parentVersionId,
        String semverTag,
        String createdBy,
        String createdAt,
        String message) {
    public Optional<OntologyDocument> getDocument() {
        return Optional.ofNullable(document);
    }
}
