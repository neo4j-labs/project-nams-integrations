package com.neo4jlabs.nams.skill;

/**
 * A finding of the Skill-quality lint.
 *
 * @param severity its severity, such as {@code warn}
 * @param code its code, such as {@code sprawl}
 * @param message what it found
 */
public record SkillQualityFinding(String severity, String code, String message) {}
