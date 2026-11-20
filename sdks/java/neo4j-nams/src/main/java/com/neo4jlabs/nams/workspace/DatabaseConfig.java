package com.neo4jlabs.nams.workspace;

/**
 * A workspace's database: {@code connections} for a managed one, {@code connection} for an external one.
 *
 * @param mode {@code managed} or {@code external}
 * @param connection the connection of an external database, or null
 * @param connections the connections of a managed database, or null before it exists
 */
public record DatabaseConfig(String mode, DatabaseConnection connection, DatabaseConnections connections) {}
