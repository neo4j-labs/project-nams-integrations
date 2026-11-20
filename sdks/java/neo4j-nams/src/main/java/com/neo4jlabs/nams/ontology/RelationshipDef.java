package com.neo4jlabs.nams.ontology;

import java.util.List;
import java.util.Objects;

/**
 * A relationship type of an Ontology, between two entity types.
 *
 * @param type the relationship type
 * @param source the label of the entity type it starts at
 * @param target the label of the entity type it ends at
 * @param description its description, or null
 * @param cardinality its cardinality, or null
 * @param properties an immutable list of its properties, empty when it declares none
 */
public record RelationshipDef(
        String type,
        String source,
        String target,
        String description,
        String cardinality,
        List<PropertyDef> properties) {
    public RelationshipDef {
        Objects.requireNonNull(type, "type");
        properties = properties == null ? List.of() : List.copyOf(properties);
    }

    /**
     * A relationship type with no description, cardinality or properties.
     *
     * @param type the relationship type
     * @param source the label of the entity type it starts at
     * @param target the label of the entity type it ends at
     */
    public RelationshipDef(String type, String source, String target) {
        this(type, source, target, null, null, List.of());
    }
}
