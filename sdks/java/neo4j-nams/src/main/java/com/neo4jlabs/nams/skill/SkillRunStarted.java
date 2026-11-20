package com.neo4jlabs.nams.skill;

/**
 * A run that the service queued, to read with {@link SkillsClient#getRun(String)}.
 *
 * @param runId the run
 * @param status the run's status, {@code queued}
 */
public record SkillRunStarted(String runId, String status) {}
