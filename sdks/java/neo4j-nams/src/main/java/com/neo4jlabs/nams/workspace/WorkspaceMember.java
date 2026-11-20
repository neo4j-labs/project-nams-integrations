package com.neo4jlabs.nams.workspace;

import java.time.Instant;

/**
 * A member of a workspace.
 *
 * @param id the member's user identity
 * @param email the member's email, or null
 * @param name the member's name, or null
 * @param role {@code owner}, {@code admin}, {@code developer} or {@code viewer}
 * @param joinedAt when the member joined, or null
 */
public record WorkspaceMember(String id, String email, String name, String role, Instant joinedAt) {}
