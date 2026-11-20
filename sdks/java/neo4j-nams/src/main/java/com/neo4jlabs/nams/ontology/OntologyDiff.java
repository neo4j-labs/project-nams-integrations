package com.neo4jlabs.nams.ontology;

import java.util.Objects;
import java.util.Optional;

/**
 * How two revisions of an Ontology differ.
 *
 * @param fromRevision the earlier revision, or null when the service sends none
 * @param toRevision the later revision, or null when the service sends none
 * @param entityTypes how their entity types differ
 * @param relationships how their relationship types differ
 * @param modeChange the change of validation mode, or null when it did not change
 */
public record OntologyDiff(
        Integer fromRevision,
        Integer toRevision,
        EntityTypeDiff entityTypes,
        RelationshipDiff relationships,
        ModeChange modeChange) {
    public OntologyDiff {
        Objects.requireNonNull(entityTypes, "entityTypes");
        Objects.requireNonNull(relationships, "relationships");
    }

    public Optional<ModeChange> getModeChange() {
        return Optional.ofNullable(modeChange);
    }
}
