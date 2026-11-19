package com.neo4jlabs.nams.workspace;

/**
 * The answer to {@link WorkspaceClient#testDatabaseConnection(ExternalDatabase)}.
 *
 * @param success whether the service reached the database
 * @param error the service's reason when it did not, or null
 */
public record ConnectionTestResult(boolean success, String error) {}
