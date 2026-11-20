package com.neo4jlabs.nams.skill;

/**
 * A version of a Skill.
 *
 * @param id the version
 * @param version its number
 * @param groundingScore its grounding score
 * @param coverageScore its coverage score
 * @param reviewStatus {@code pending}, {@code approved} or {@code rejected}
 * @param reviewFeedback the reviewer's note, or null until it is reviewed
 * @param specLintStatus the spec lint's status
 * @param piiScanStatus the PII scan's status
 * @param piiFindings the PII matches redacted from it
 * @param digest its digest
 * @param attested whether it was signed at publish time
 * @param distilledAt when it was distilled
 * @param publishedAt when it was published, or null
 */
public record SkillVersion(
        String id,
        String version,
        double groundingScore,
        double coverageScore,
        String reviewStatus,
        String reviewFeedback,
        String specLintStatus,
        String piiScanStatus,
        int piiFindings,
        String digest,
        boolean attested,
        String distilledAt,
        String publishedAt) {}
