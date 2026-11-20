package com.neo4jlabs.nams.ontology;

import java.util.Optional;

/**
 * One system template or workspace-owned Ontology, as the list reports it.
 *
 * @param id the Ontology's identity
 * @param name its name
 * @param displayName its display name, or null
 * @param description its description, or null
 * @param emoji its emoji, or null
 * @param tagline its tagline, or null
 * @param system whether it is a system template
 * @param currentRevision its latest revision, or null
 * @param active whether the workspace's active version belongs to it
 */
public record OntologySummary(
        String id,
        String name,
        String displayName,
        String description,
        String emoji,
        String tagline,
        boolean system,
        Integer currentRevision,
        boolean active) {
    public Optional<Integer> getCurrentRevision() {
        return Optional.ofNullable(currentRevision);
    }
}
