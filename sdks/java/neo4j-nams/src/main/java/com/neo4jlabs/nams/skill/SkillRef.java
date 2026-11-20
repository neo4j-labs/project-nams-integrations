package com.neo4jlabs.nams.skill;

/**
 * A Skill, by identity and name.
 *
 * @param skillId the Skill
 * @param skillName its name
 */
public record SkillRef(String skillId, String skillName) {}
