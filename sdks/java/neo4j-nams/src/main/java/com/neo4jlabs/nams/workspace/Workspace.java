package com.neo4jlabs.nams.workspace;

import java.time.Instant;

/**
 * A workspace. Each operation fills the components that its service operation returns, and leaves the others null.
 *
 * @param id the workspace's identity
 * @param name its name, unique per owner
 * @param status {@code pending}, {@code active}, {@code restoring} or {@code error}, or null
 * @param statusMessage why the workspace is in {@code error}, or null
 * @param role the caller's role, from {@link WorkspaceClient#list()}, or null
 * @param dbMode {@code managed} or {@code external}, or null
 * @param plan its plan, or null
 * @param createdAt its creation time, or null
 * @param managedDbInactivityDays the days without activity after which the service deletes a managed database,
 *     keeping a snapshot, or null
 * @param deleteAt the time from which the service deletes the workspace, or null for a workspace that stays
 */
public record Workspace(
        String id,
        String name,
        String status,
        String statusMessage,
        String role,
        String dbMode,
        String plan,
        Instant createdAt,
        Integer managedDbInactivityDays,
        Instant deleteAt) {}
