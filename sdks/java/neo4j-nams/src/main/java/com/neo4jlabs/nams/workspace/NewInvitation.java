package com.neo4jlabs.nams.workspace;

import java.util.Objects;

/**
 * Whom {@link WorkspaceClient#inviteMember(NewInvitation)} invites: exactly one of an email and a user identity,
 * with a role.
 *
 * @param email the invitee's email, or null
 * @param userId the invitee's user identity, or null
 * @param role the role to give
 */
public record NewInvitation(String email, String userId, InviteRole role) {
    /**
     * Validates the invitation.
     *
     * @throws NullPointerException if {@code role} is null
     * @throws IllegalArgumentException unless exactly one of {@code email} and {@code userId} is nonblank
     */
    public NewInvitation {
        Objects.requireNonNull(role, "role");
        if (blank(email) == blank(userId)) {
            throw new IllegalArgumentException("an invitation needs exactly one of email and userId");
        }
    }

    /**
     * Invites by email: a user whose verified email it is can accept.
     *
     * @param email the invitee's email
     * @param role the role to give
     * @return the invitation
     */
    public static NewInvitation byEmail(String email, InviteRole role) {
        return new NewInvitation(email, null, role);
    }

    /**
     * Invites by user identity, or gives a member a new role.
     *
     * @param userId the invitee's user identity
     * @param role the role to give
     * @return the invitation
     */
    public static NewInvitation byUserId(String userId, InviteRole role) {
        return new NewInvitation(null, userId, role);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
