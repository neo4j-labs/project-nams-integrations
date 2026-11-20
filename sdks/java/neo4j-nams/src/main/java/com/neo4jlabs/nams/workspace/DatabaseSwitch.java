package com.neo4jlabs.nams.workspace;

/**
 * The answer to {@link WorkspaceClient#switchDatabase(DatabaseMode, ExternalDatabase)}.
 *
 * @param mode the workspace's mode after the switch
 * @param status the workspace's status, or null
 * @param reused whether a switch to managed reused the workspace's earlier managed database
 */
public record DatabaseSwitch(String mode, String status, boolean reused) {}
