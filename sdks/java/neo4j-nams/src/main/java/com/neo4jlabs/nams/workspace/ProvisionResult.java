package com.neo4jlabs.nams.workspace;

/**
 * The answer to {@link WorkspaceClient#provision()} or {@link WorkspaceClient#reprovision()}.
 *
 * @param status {@code active}, {@code restoring} or {@code provisioning}
 * @param adopted whether the service reused a database that it had already started
 * @param retry whether the database is still starting: call again, and that call continues the work
 * @param message the service's note, or null
 */
public record ProvisionResult(String status, boolean adopted, boolean retry, String message) {}
