package com.neo4jlabs.nams.workspace;

import java.time.Instant;

/**
 * A connection to a workspace's database, as the service reports it.
 *
 * @param uri the database's URI, or null
 * @param database the database's name, or null
 * @param username the user to connect as, or null
 * @param password the user's password, which only {@link WorkspaceClient#revealDatabaseCredentials()} returns; or
 *     null
 * @param expiresAt when the credentials expire, or null
 */
public record DatabaseConnection(String uri, String database, String username, String password, Instant expiresAt) {}
