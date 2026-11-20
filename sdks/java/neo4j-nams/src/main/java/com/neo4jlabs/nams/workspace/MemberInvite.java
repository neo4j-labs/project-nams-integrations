package com.neo4jlabs.nams.workspace;

/**
 * The answer to {@link WorkspaceClient#inviteMember(NewInvitation)}: {@code invited}, with the invitation, or
 * {@code updated} when the user was a member and has the new role.
 *
 * @param status {@code invited} or {@code updated}
 * @param invitation the invitation, or null when a member's role changed
 * @param inviteToken accepts the invitation for whoever holds it, so it goes only to the invitee; or null
 * @param inviteUrl the invitation's link, or null
 */
public record MemberInvite(String status, WorkspaceInvitation invitation, String inviteToken, String inviteUrl) {}
