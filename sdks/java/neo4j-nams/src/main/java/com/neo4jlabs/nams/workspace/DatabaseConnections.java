package com.neo4jlabs.nams.workspace;

/**
 * The connections of a managed database.
 *
 * @param rw the read-write connection, or null
 */
public record DatabaseConnections(DatabaseConnection rw) {}
