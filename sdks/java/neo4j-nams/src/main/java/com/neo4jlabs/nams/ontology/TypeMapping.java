package com.neo4jlabs.nams.ontology;

import java.util.Objects;

/**
 * Re-labels the Entities of one type as another during a migration.
 *
 * @param from the type to re-label
 * @param to the type to give them
 * @param matchBy {@code label}, which matches nodes by label, or {@code property}, which matches them by their
 *     {@code type} property; null for the service's default, {@code label}
 * @param toPole the POLE base label to add in property mode, or null
 */
public record TypeMapping(String from, String to, String matchBy, String toPole) {
    public TypeMapping {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
    }

    /**
     * A mapping that matches nodes by label.
     *
     * @param from the type to re-label
     * @param to the type to give them
     */
    public TypeMapping(String from, String to) {
        this(from, to, null, null);
    }
}
