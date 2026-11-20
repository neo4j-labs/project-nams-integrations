package com.neo4jlabs.nams.ontology;

import java.util.List;

/**
 * The fields of an entity type that changed between two revisions.
 *
 * @param label the entity type
 * @param fields an immutable list of the names of the fields that changed
 */
public record EntityTypeChange(String label, List<String> fields) {
    public EntityTypeChange {
        fields = fields == null ? List.of() : List.copyOf(fields);
    }
}
