package com.neo4jlabs.nams.ontology;

import java.util.List;
import java.util.Objects;

/**
 * An Ontology with its version history.
 *
 * @param record the Ontology
 * @param versions an immutable list of its versions, in the service's order
 */
public record Ontology(OntologyRecord record, List<OntologyVersion> versions) {
    public Ontology {
        Objects.requireNonNull(record, "record");
        versions = versions == null ? List.of() : List.copyOf(versions);
    }
}
