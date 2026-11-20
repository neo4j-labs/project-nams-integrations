package com.neo4jlabs.nams.ontology;

import java.util.List;
import java.util.Objects;

/**
 * An entity type of an Ontology, mapped onto a POLE+O type.
 *
 * @param label the type's label
 * @param poleType its POLE+O type: PERSON, ORGANIZATION, LOCATION, EVENT or OBJECT
 * @param subtype its subtype, or null
 * @param description its description, or null
 * @param color its display color, or null
 * @param icon its display icon, or null
 * @param piiSensitive whether its Entities are subject to redaction policies
 * @param properties an immutable list of its properties, empty when it declares none
 */
public record EntityTypeDef(
        String label,
        String poleType,
        String subtype,
        String description,
        String color,
        String icon,
        boolean piiSensitive,
        List<PropertyDef> properties) {
    public EntityTypeDef {
        Objects.requireNonNull(label, "label");
        properties = properties == null ? List.of() : List.copyOf(properties);
    }

    /**
     * A type with no subtype, display hints or properties.
     *
     * @param label the type's label
     * @param poleType its POLE+O type
     */
    public EntityTypeDef(String label, String poleType) {
        this(label, poleType, null, null, null, null, false, List.of());
    }
}
