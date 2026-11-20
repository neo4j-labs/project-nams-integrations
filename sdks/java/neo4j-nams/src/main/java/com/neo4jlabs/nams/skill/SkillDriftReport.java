package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A version's provenance checked against the memory now.
 *
 * @param skillVersionId the version
 * @param status {@code current} or {@code drifted}
 * @param totalClaims its claims
 * @param staleClaims the claims whose sources were deleted or merged
 * @param totalSteps its procedure steps; 0 for a prose Skill
 * @param staleSteps the steps whose sources were deleted or merged
 * @param contradictedSteps the script steps whose tool calls now end in another status
 */
public record SkillDriftReport(
        String skillVersionId,
        String status,
        int totalClaims,
        List<SkillStaleEntry> staleClaims,
        int totalSteps,
        List<SkillStaleEntry> staleSteps,
        List<SkillContradiction> contradictedSteps) {
    public SkillDriftReport {
        staleClaims = staleClaims == null ? List.of() : List.copyOf(staleClaims);
        staleSteps = staleSteps == null ? List.of() : List.copyOf(staleSteps);
        contradictedSteps = contradictedSteps == null ? List.of() : List.copyOf(contradictedSteps);
    }
}
