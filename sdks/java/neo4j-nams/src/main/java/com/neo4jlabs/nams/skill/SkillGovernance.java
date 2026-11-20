package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * An audit of the latest version of each Skill of the workspace.
 *
 * @param ungroundedSteps the steps with no grounding and no called Skill
 * @param missingValidation the published Skills with no {@code success_criteria} component
 * @param reuseCandidates the groups with an overlap ratio below 0.8, the highest first
 * @param duplicateSkills the groups with an overlap ratio of 0.8 or more, the highest first
 * @param drifted the Skills that the last drift check found drifted
 */
public record SkillGovernance(
        List<SkillUngroundedStep> ungroundedSteps,
        List<SkillRef> missingValidation,
        List<SkillOverlapGroup> reuseCandidates,
        List<SkillOverlapGroup> duplicateSkills,
        List<SkillDriftedRef> drifted) {
    public SkillGovernance {
        ungroundedSteps = ungroundedSteps == null ? List.of() : List.copyOf(ungroundedSteps);
        missingValidation = missingValidation == null ? List.of() : List.copyOf(missingValidation);
        reuseCandidates = reuseCandidates == null ? List.of() : List.copyOf(reuseCandidates);
        duplicateSkills = duplicateSkills == null ? List.of() : List.copyOf(duplicateSkills);
        drifted = drifted == null ? List.of() : List.copyOf(drifted);
    }
}
