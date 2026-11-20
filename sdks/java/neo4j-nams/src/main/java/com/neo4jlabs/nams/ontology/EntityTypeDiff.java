package com.neo4jlabs.nams.ontology;

import java.util.List;

/**
 * How the entity types of two revisions differ. Each list is immutable and empty when nothing changed that way.
 *
 * @param added the entity types that the later revision adds
 * @param removed the entity types that it removes
 * @param modified the entity types whose fields changed
 * @param renamed the entity types that were renamed
 */
public record EntityTypeDiff(
        List<EntityTypeDef> added,
        List<EntityTypeDef> removed,
        List<EntityTypeChange> modified,
        List<TypeRename> renamed) {
    public EntityTypeDiff {
        added = added == null ? List.of() : List.copyOf(added);
        removed = removed == null ? List.of() : List.copyOf(removed);
        modified = modified == null ? List.of() : List.copyOf(modified);
        renamed = renamed == null ? List.of() : List.copyOf(renamed);
    }
}
