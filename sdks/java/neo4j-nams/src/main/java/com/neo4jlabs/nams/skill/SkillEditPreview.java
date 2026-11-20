package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * The answer to {@link SkillsClient#previewEdit(String, List, String)}.
 *
 * @param valid whether the edited procedure is valid
 * @param errors what makes it invalid; empty when it is valid
 * @param steps the version's steps with the edit applied
 */
public record SkillEditPreview(boolean valid, List<String> errors, List<SkillEditStep> steps) {
    public SkillEditPreview {
        errors = errors == null ? List.of() : List.copyOf(errors);
        steps = steps == null ? List.of() : List.copyOf(steps);
    }
}
