package com.neo4jlabs.nams.skill;

/**
 * The Skill features that the service enables, and its publish thresholds.
 *
 * @param distillation whether Skill generation is on; when off, the operations that start a run fail with HTTP 501
 * @param composition whether extracting steps into a sub-procedure is on
 * @param autosuggest whether the auto-suggest scan is on
 * @param attestationConfigured whether an attestation key is configured, so publishing signs the version
 * @param groundingThreshold the lowest grounding score that a distilled version can have
 * @param coverageThreshold the lowest coverage score that a distilled version can have
 */
public record SkillCapabilities(
        boolean distillation,
        boolean composition,
        boolean autosuggest,
        boolean attestationConfigured,
        double groundingThreshold,
        double coverageThreshold) {}
