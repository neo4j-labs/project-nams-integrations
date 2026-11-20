package com.neo4jlabs.nams.ontology;

/**
 * A change of validation mode between two revisions.
 *
 * @param from the mode of the earlier revision
 * @param to the mode of the later revision
 */
public record ModeChange(String from, String to) {}
