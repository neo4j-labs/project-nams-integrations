package com.neo4jlabs.nams.ontology;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The schema of an Ontology: the entity types and relationship types that extraction validates against.
 *
 * @param domain the domain that names it, or null when the service sends none
 * @param entityTypes an immutable list of its entity types
 * @param relationships an immutable list of its relationship types
 * @param extractionAliases an immutable map from an extraction surface form to a declared entity-type label, in
 *     the service's order; empty when it has none
 */
public record OntologyDocument(
        DomainInfo domain,
        List<EntityTypeDef> entityTypes,
        List<RelationshipDef> relationships,
        Map<String, String> extractionAliases) {
    public OntologyDocument {
        entityTypes = entityTypes == null ? List.of() : List.copyOf(entityTypes);
        relationships = relationships == null ? List.of() : List.copyOf(relationships);
        var aliases = new LinkedHashMap<String, String>();
        if (extractionAliases != null) {
            extractionAliases.forEach(aliases::put);
        }
        extractionAliases = Collections.unmodifiableMap(aliases);
    }

    public Optional<DomainInfo> getDomain() {
        return Optional.ofNullable(domain);
    }
}
