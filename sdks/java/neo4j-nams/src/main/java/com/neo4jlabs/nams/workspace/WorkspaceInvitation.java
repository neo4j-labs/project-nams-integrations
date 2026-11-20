package com.neo4jlabs.nams.workspace;

import java.time.Instant;

/**
 * An invitation to a workspace, addressed by email or by user identity.
 *
 * @param id the invitation's identity
 * @param workspaceId the workspace it joins
 * @param workspaceName that workspace's name, or null
 * @param email the invitee's email, or null
 * @param inviteeUserId the invitee's user identity, or null
 * @param role the role it gives
 * @param status {@code pending}, {@code accepted}, {@code declined}, {@code revoked} or {@code expired}
 * @param invitedBy the inviter's user identity, or null
 * @param invitedByName the inviter's name, or null
 * @param createdAt when it was sent, or null
 * @param expiresAt when it expires, or null
 */
public record WorkspaceInvitation(
        String id,
        String workspaceId,
        String workspaceName,
        String email,
        String inviteeUserId,
        String role,
        String status,
        String invitedBy,
        String invitedByName,
        Instant createdAt,
        Instant expiresAt) {}
