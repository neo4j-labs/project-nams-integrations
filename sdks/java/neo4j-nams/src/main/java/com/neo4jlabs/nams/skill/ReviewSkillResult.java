package com.neo4jlabs.nams.skill;

/**
 * The answer to {@link SkillsClient#review(String, SkillReviewDecision, String)}.
 *
 * @param reviewStatus the latest version's review status: {@code approved} or {@code rejected}
 * @param skillId the Skill
 */
public record ReviewSkillResult(String reviewStatus, String skillId) {}
