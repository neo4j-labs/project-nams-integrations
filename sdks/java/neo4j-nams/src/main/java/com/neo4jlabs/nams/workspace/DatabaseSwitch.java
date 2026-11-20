package com.neo4jlabs.nams.workspace;

/**
 * The answer to {@link WorkspaceClient#switchDatabase(DatabaseMode, ExternalDatabase)}. A switch to managed whose
 * database is still starting has {@code retry}: the workspace is already managed, and
 * {@link WorkspaceClient#provision()} continues the work.
 *
 * @param mode the workspace's mode after the switch
 * @param status {@code active}, or {@code provisioning} while the managed database starts, or null
 * @param reused whether a switch to managed reused the workspace's earlier managed database
 * @param retry whether the managed database is still starting, so that {@link WorkspaceClient#provision()} continues
 *     the work
 * @param message the service's note, or null
 */
public record DatabaseSwitch(String mode, String status, boolean reused, boolean retry, String message) {}
