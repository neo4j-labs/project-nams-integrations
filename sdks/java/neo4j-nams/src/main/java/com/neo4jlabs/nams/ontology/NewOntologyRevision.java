package com.neo4jlabs.nams.ontology;

import java.util.Objects;

/**
 * A schema to store as a new Ontology, or as the next revision of one.
 *
 * @param schema the schema; the service takes a new Ontology's identity from its domain
 * @param validationMode strict, permissive or review, or null for the service's default
 * @param message a commit-style note on the revision, or null
 */
public record NewOntologyRevision(OntologyDocument schema, String validationMode, String message) {
    public NewOntologyRevision {
        Objects.requireNonNull(schema, "schema");
    }

    /**
     * A revision with the service's default validation mode and no note.
     *
     * @param schema the schema
     */
    public NewOntologyRevision(OntologyDocument schema) {
        this(schema, null, null);
    }
}
