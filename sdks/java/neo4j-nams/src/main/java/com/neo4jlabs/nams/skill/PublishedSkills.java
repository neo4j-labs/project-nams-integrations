package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * The workspace's published Skills as an agentskills.io discovery manifest.
 *
 * @param schema the manifest's {@code $schema}
 * @param workspaceId the workspace
 * @param skills its published Skills
 */
public record PublishedSkills(String schema, String workspaceId, List<PublishedSkill> skills) {
    public PublishedSkills {
        skills = skills == null ? List.of() : List.copyOf(skills);
    }
}
