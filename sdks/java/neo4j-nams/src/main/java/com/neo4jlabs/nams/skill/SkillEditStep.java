package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A step of a version with an edit applied.
 *
 * @param id the step
 * @param kind its kind
 * @param position its place in the procedure
 * @param dependsOn the steps that it runs after
 * @param branchType its branch
 * @param completionCriterion when it is done
 */
public record SkillEditStep(
        String id, String kind, int position, List<String> dependsOn, String branchType, String completionCriterion) {
    public SkillEditStep {
        dependsOn = dependsOn == null ? List.of() : List.copyOf(dependsOn);
    }
}
