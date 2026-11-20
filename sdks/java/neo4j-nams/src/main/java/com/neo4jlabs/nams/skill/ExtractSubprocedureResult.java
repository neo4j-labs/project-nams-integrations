package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * The answer to {@link SkillsClient#extractSubprocedure(String, List, String)}.
 *
 * @param runId the run, to read with {@link SkillsClient#getRun(String)}
 * @param status the run's status, {@code queued}
 * @param composeStepIds the steps that the run lifts out, as requested
 */
public record ExtractSubprocedureResult(String runId, String status, List<String> composeStepIds) {
    public ExtractSubprocedureResult {
        composeStepIds = composeStepIds == null ? List.of() : List.copyOf(composeStepIds);
    }
}
