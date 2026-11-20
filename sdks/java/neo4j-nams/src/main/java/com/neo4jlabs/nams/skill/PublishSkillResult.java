package com.neo4jlabs.nams.skill;

/**
 * The answer to {@link SkillsClient#publish(String)}.
 *
 * @param status {@code published}
 * @param skillId the Skill
 * @param attested whether the version was signed; false when the service has no attestation key, or signing failed
 */
public record PublishSkillResult(String status, String skillId, boolean attested) {}
