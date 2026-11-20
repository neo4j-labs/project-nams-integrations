package com.neo4jlabs.nams.skill;

/**
 * A node that a Skill step is grounded in.
 *
 * @param id the node
 * @param kind its label, such as {@code AgentStep}, {@code ToolCall}, {@code Entity}, or {@code Skill} for the Skill
 *     that a call step runs
 */
public record SkillGroundingRef(String id, String kind) {}
