package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A claim of a version and the memory that grounds it.
 *
 * @param claimId the claim
 * @param component its {@code SKILL.md} component, such as {@code procedure} or {@code success_criteria}
 * @param text its text
 * @param groundedIn what grounds it
 */
public record SkillClaimProvenance(
        String claimId, String component, String text, List<SkillProvenanceSource> groundedIn) {
    public SkillClaimProvenance {
        groundedIn = groundedIn == null ? List.of() : List.copyOf(groundedIn);
    }
}
