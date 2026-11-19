package com.neo4jlabs.nams.ontology;

/**
 * The name of an Ontology. The service takes an Ontology's identity from its {@code id} and {@code name}.
 *
 * @param id the domain's identifier
 * @param name its name
 * @param description its description, or null
 * @param tagline its tagline, or null
 * @param emoji its emoji, or null
 */
public record DomainInfo(String id, String name, String description, String tagline, String emoji) {
    /**
     * A domain with only its identity.
     *
     * @param id the domain's identifier
     * @param name its name
     */
    public DomainInfo(String id, String name) {
        this(id, name, null, null, null);
    }
}
