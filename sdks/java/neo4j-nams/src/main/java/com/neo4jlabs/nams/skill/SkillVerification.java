package com.neo4jlabs.nams.skill;

/**
 * A version's attestation check. A verified one has a version, digest and workspace; one that is not has a reason.
 *
 * @param verified whether the attestation verifies and binds the current digest
 * @param reason why it does not, or null
 * @param versionId the version, or null
 * @param digest the digest, or null
 * @param workspaceId the workspace, or null
 */
public record SkillVerification(boolean verified, String reason, String versionId, String digest, String workspaceId) {}
