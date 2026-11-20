package com.neo4jlabs.nams.ontology;

/**
 * An entity type that was renamed between two revisions.
 *
 * @param from the label it had
 * @param to the label it has
 */
public record TypeRename(String from, String to) {}
