package com.neo4jlabs.nams.skill;

/**
 * A Skill with a summary of its latest version.
 *
 * @param id the Skill
 * @param name its name
 * @param description its description
 * @param status {@code draft}, {@code in_review} or {@code published}
 * @param latestVersionId its latest version
 * @param updatedAt when it changed last
 * @param latestVersion the latest version's number, or null when that version is missing
 * @param groundingScore the latest version's grounding score, or null
 * @param reviewStatus the latest version's review status, or null
 * @param attested whether the served version was signed at publish time
 * @param driftStatus {@code current}, {@code drifted}, or {@code unknown} until the drift check has run
 * @param driftStaleClaims the stale claims and steps that the last drift check found, or null before the first
 * @param driftCheckedAt when the drift check last ran, or null
 */
public record SkillSummary(
        String id,
        String name,
        String description,
        String status,
        String latestVersionId,
        String updatedAt,
        String latestVersion,
        Double groundingScore,
        String reviewStatus,
        boolean attested,
        String driftStatus,
        Integer driftStaleClaims,
        String driftCheckedAt) {}
