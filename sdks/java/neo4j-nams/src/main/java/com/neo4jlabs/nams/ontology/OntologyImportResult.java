package com.neo4jlabs.nams.ontology;

import java.util.List;
import java.util.Optional;

/**
 * A draft converted from an external format, which the service does not store. Pass its document to
 * {@link OntologyClient#create(NewOntologyRevision)} to store it.
 *
 * @param document the draft, or null when the conversion produced none
 * @param warnings an immutable list of where the conversion guessed or dropped something
 * @param detectedFormat the converter that the service used, or null
 * @param suggestedName the name that the service suggests, or null
 */
public record OntologyImportResult(
        OntologyDocument document, List<ImportWarning> warnings, String detectedFormat, String suggestedName) {
    public OntologyImportResult {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public Optional<OntologyDocument> getDocument() {
        return Optional.ofNullable(document);
    }
}
