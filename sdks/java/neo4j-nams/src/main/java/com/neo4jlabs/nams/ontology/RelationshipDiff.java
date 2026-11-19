package com.neo4jlabs.nams.ontology;

import java.util.List;

/**
 * How the relationship types of two revisions differ. Each list is immutable and empty when nothing changed that
 * way.
 *
 * @param added the relationship types that the later revision adds
 * @param removed the relationship types that it removes
 */
public record RelationshipDiff(List<RelationshipDef> added, List<RelationshipDef> removed) {
    public RelationshipDiff {
        added = added == null ? List.of() : List.copyOf(added);
        removed = removed == null ? List.of() : List.copyOf(removed);
    }
}
