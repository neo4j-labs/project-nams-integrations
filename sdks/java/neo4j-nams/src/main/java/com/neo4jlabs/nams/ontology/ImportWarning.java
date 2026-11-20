package com.neo4jlabs.nams.ontology;

/**
 * Where a conversion guessed or dropped something.
 *
 * @param code the warning's code, or null
 * @param message its text, or null
 * @param path where in the source document it applies, or null
 */
public record ImportWarning(String code, String message, String path) {}
