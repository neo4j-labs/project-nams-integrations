package com.neo4jlabs.nams.skill;

/**
 * The answer to {@link SkillsClient#delete(String)}.
 *
 * @param status {@code deleted}
 * @param skillId the Skill
 */
public record DeleteSkillResult(String status, String skillId) {}
