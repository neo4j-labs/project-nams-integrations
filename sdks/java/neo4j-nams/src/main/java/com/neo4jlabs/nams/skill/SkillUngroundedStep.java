package com.neo4jlabs.nams.skill;

/**
 * A step that lost its grounding.
 *
 * @param skillId its Skill
 * @param skillName its Skill's name
 * @param stepId the step
 * @param stepName its name
 */
public record SkillUngroundedStep(String skillId, String skillName, String stepId, String stepName) {}
