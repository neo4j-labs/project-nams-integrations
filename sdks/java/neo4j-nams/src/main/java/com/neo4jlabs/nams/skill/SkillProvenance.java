package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * The provenance of each claim and step of a version.
 *
 * @param skillId the Skill
 * @param claims its claims
 * @param steps its procedure steps in order; empty for a prose Skill
 */
public record SkillProvenance(String skillId, List<SkillClaimProvenance> claims, List<SkillStepProvenance> steps) {
    public SkillProvenance {
        claims = claims == null ? List.of() : List.copyOf(claims);
        steps = steps == null ? List.of() : List.copyOf(steps);
    }
}
