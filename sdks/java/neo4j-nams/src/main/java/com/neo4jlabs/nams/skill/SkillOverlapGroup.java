package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * Skills whose steps are grounded in the same sources.
 *
 * @param skillIds the Skills
 * @param skillNames their names
 * @param sharedSourceCount the sources that exactly these Skills are grounded in
 * @param sampleSources up to five of the shared sources
 * @param overlapRatio the shared sources over the sources of the group's smallest Skill
 */
public record SkillOverlapGroup(
        List<String> skillIds,
        List<String> skillNames,
        int sharedSourceCount,
        List<SkillSourceRef> sampleSources,
        double overlapRatio) {
    public SkillOverlapGroup {
        skillIds = skillIds == null ? List.of() : List.copyOf(skillIds);
        skillNames = skillNames == null ? List.of() : List.copyOf(skillNames);
        sampleSources = sampleSources == null ? List.of() : List.copyOf(sampleSources);
    }
}
