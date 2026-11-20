package com.neo4jlabs.nams.skill;

/**
 * A Skill that the last drift check found drifted.
 *
 * @param skillId the Skill
 * @param skillName its name
 * @param staleClaims the stale claims and steps that the check found
 */
public record SkillDriftedRef(String skillId, String skillName, int staleClaims) {}
