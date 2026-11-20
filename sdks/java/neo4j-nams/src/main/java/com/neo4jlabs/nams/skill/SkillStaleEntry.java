package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A claim or a step whose sources were deleted or merged.
 *
 * @param claimId the claim, or null for a step
 * @param stepId the step, or null for a claim
 * @param missingSources the sources that were deleted
 * @param changedSources the sources that were merged into another node
 */
public record SkillStaleEntry(String claimId, String stepId, List<String> missingSources, List<String> changedSources) {
    public SkillStaleEntry {
        missingSources = missingSources == null ? List.of() : List.copyOf(missingSources);
        changedSources = changedSources == null ? List.of() : List.copyOf(changedSources);
    }
}
