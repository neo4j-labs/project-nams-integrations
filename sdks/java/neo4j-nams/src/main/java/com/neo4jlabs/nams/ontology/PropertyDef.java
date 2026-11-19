package com.neo4jlabs.nams.ontology;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A typed property of an entity type or a relationship type of an Ontology.
 *
 * @param name the property's name
 * @param type its type: string, datetime, date, float or integer
 * @param required whether an Entity of the type must have it
 * @param unique whether its value identifies an Entity of the type
 * @param enumValues an immutable list of the values it may take, empty when any value is allowed
 * @param pii whether the workspace's PII action transforms its values wherever they flow
 * @param defaultValue its default, any JSON value as the service sends it, or null
 */
public record PropertyDef(
        String name,
        String type,
        boolean required,
        boolean unique,
        List<String> enumValues,
        boolean pii,
        Object defaultValue) {
    public PropertyDef {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        enumValues = enumValues == null ? List.of() : List.copyOf(enumValues);
    }

    /**
     * An optional property without a default, which any value may fill.
     *
     * @param name the property's name
     * @param type its type
     */
    public PropertyDef(String name, String type) {
        this(name, type, false, false, List.of(), false, null);
    }

    public Optional<Object> getDefaultValue() {
        return Optional.ofNullable(defaultValue);
    }
}
