package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A Skill, every version of it, and its served version's steps.
 *
 * @param skill the Skill
 * @param versions its versions, the newest first
 * @param steps the served version's steps in order; empty for a prose Skill
 */
public record SkillDetail(Skill skill, List<SkillVersion> versions, List<SkillStep> steps) {
    public SkillDetail {
        versions = versions == null ? List.of() : List.copyOf(versions);
        steps = steps == null ? List.of() : List.copyOf(steps);
    }
}
