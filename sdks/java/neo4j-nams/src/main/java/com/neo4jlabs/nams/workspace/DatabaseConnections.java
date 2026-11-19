package com.neo4jlabs.nams.workspace;

/**
 * The connections of a managed database.
 *
 * @param rw the read-write connection, or null
 * @param ro the read-only connection, or null
 */
public record DatabaseConnections(DatabaseConnection rw, DatabaseConnection ro) {}
