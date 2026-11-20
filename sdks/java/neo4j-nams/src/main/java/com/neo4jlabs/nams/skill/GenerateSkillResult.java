package com.neo4jlabs.nams.skill;

/**
 * The answer to {@link SkillsClient#generate(GenerateSkill)}.
 *
 * @param runId the run, to read with {@link SkillsClient#getRun(String)}
 * @param status the run's status
 * @param deduplicated whether the same scope and Skill were sent less than two minutes before and that run has not
 *     finished: then {@code runId} is that run
 */
public record GenerateSkillResult(String runId, String status, boolean deduplicated) {}
