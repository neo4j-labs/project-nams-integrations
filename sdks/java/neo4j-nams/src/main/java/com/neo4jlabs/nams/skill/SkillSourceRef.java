package com.neo4jlabs.nams.skill;

/**
 * A source node of a Skill's grounding.
 *
 * @param sourceId the node
 * @param sourceLabel its label
 */
public record SkillSourceRef(String sourceId, String sourceLabel) {}
