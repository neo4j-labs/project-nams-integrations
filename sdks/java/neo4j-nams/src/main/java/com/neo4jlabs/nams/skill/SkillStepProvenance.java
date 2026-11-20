package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A procedure step of a version and what grounds it.
 *
 * @param stepId the step
 * @param name its name
 * @param kind {@code script}, {@code description} or {@code call}
 * @param tool its tool, or empty
 * @param completionCriterion when it is done
 * @param groundedIn what grounds it
 */
public record SkillStepProvenance(
        String stepId,
        String name,
        String kind,
        String tool,
        String completionCriterion,
        List<SkillProvenanceSource> groundedIn) {
    public SkillStepProvenance {
        groundedIn = groundedIn == null ? List.of() : List.copyOf(groundedIn);
    }
}
