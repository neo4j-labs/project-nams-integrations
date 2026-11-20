package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A Skill and its served version: the published one, else the latest. The served version's components are null when
 * that version is missing.
 *
 * @param id the Skill
 * @param name its name
 * @param description its description
 * @param status {@code draft}, {@code in_review} or {@code published}
 * @param latestVersionId its latest version
 * @param publishedVersionId its published version, or null until it is published
 * @param servedVersionId its served version, or null
 * @param skillMd the served version's {@code SKILL.md}, or null
 * @param procedureFormat {@code graph} or {@code prose}
 * @param requestedProcedureFormat the format that the run asked for, or empty when the version does not record it
 * @param procedureDegradeReason why a requested graph became prose, or empty
 * @param coherenceScore the coherence score, or null
 * @param coherenceCommunities the step communities that the distiller found
 * @param coherenceClusterConvIds the Conversations of the cluster that the Skill was distilled from
 * @param attested whether the served version was signed at publish time
 * @param leadingWord the concept that the description leads with, or null
 * @param qualityReport the quality findings of the served version
 * @param driftStatus {@code current}, {@code drifted} or {@code unknown}
 * @param driftStaleClaims the stale claims and steps that the last drift check found, or null
 * @param driftCheckedAt when the drift check last ran, or null
 * @param createdAt when the Skill was made
 * @param updatedAt when it changed last
 */
public record Skill(
        String id,
        String name,
        String description,
        String status,
        String latestVersionId,
        String publishedVersionId,
        String servedVersionId,
        String skillMd,
        String procedureFormat,
        String requestedProcedureFormat,
        String procedureDegradeReason,
        Double coherenceScore,
        int coherenceCommunities,
        List<String> coherenceClusterConvIds,
        boolean attested,
        String leadingWord,
        List<SkillQualityFinding> qualityReport,
        String driftStatus,
        Integer driftStaleClaims,
        String driftCheckedAt,
        String createdAt,
        String updatedAt) {
    public Skill {
        coherenceClusterConvIds = coherenceClusterConvIds == null ? List.of() : List.copyOf(coherenceClusterConvIds);
        qualityReport = qualityReport == null ? List.of() : List.copyOf(qualityReport);
    }
}
