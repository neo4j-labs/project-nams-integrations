package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A step of a Skill's procedure.
 *
 * @param id the step
 * @param name its name
 * @param description what it does
 * @param kind {@code script}, {@code description}, or {@code call}, which runs another Skill
 * @param tool the tool that a script step runs, or empty
 * @param inputs its inputs
 * @param outputs its outputs
 * @param expectStatus the status that a script step's tool call ends in, or empty
 * @param completionCriterion when the step is done
 * @param position its place in the procedure
 * @param dependsOn the steps that it runs after
 * @param branchType its branch, such as {@code seq}
 * @param condition the guard of a {@code one_of} or {@code retry} branch, or empty
 * @param grounded the memory that the step is grounded in, and the Skill that a call step runs
 */
public record SkillStep(
        String id,
        String name,
        String description,
        String kind,
        String tool,
        List<String> inputs,
        List<String> outputs,
        String expectStatus,
        String completionCriterion,
        int position,
        List<String> dependsOn,
        String branchType,
        String condition,
        List<SkillGroundingRef> grounded) {
    public SkillStep {
        inputs = inputs == null ? List.of() : List.copyOf(inputs);
        outputs = outputs == null ? List.of() : List.copyOf(outputs);
        dependsOn = dependsOn == null ? List.of() : List.copyOf(dependsOn);
        grounded = grounded == null ? List.of() : List.copyOf(grounded);
    }
}
