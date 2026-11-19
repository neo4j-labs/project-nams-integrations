package com.neo4jlabs.nams.workspace;

import java.util.Objects;

/**
 * An external Neo4j, which {@link WorkspaceClient#switchDatabase(DatabaseMode, ExternalDatabase)} switches to and
 * {@link WorkspaceClient#testDatabaseConnection(ExternalDatabase)} tests.
 *
 * @param uri the database's URI
 * @param username the user to connect as
 * @param password the user's password
 * @param database the database's name, or null for the instance's home database
 */
public record ExternalDatabase(String uri, String username, String password, String database) {
    /**
     * Validates the connection.
     *
     * @throws NullPointerException if {@code uri}, {@code username} or {@code password} is null
     */
    public ExternalDatabase {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(password, "password");
    }

    /**
     * Connects to the instance's home database.
     *
     * @param uri the database's URI
     * @param username the user to connect as
     * @param password the user's password
     */
    public ExternalDatabase(String uri, String username, String password) {
        this(uri, username, password, null);
    }
}
