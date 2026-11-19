package com.neo4jlabs.nams.workspace;

import java.time.Instant;

/**
 * A snapshot of a workspace's database, written when the service deleted the database for inactivity.
 *
 * @param id the snapshot's identity, which {@link WorkspaceClient#provision(String)} restores
 * @param createdAt when it was written, or null
 * @param expiresAt when the service drops it, or null
 * @param nodes the nodes it holds
 * @param relationships the relationships it holds
 */
public record WorkspaceArchive(String id, Instant createdAt, Instant expiresAt, long nodes, long relationships) {}
