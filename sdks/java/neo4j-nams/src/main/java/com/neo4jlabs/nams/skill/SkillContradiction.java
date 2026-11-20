package com.neo4jlabs.nams.skill;

/**
 * A script step whose grounded tool calls no longer end in the status that it expects.
 *
 * @param stepId the step
 * @param expectStatus the status that it expects
 * @param liveStatus the status that its tool calls end in now
 */
public record SkillContradiction(String stepId, String expectStatus, String liveStatus) {}
