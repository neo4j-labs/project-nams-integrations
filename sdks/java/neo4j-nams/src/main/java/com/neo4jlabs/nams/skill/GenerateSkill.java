package com.neo4jlabs.nams.skill;

import java.util.Objects;
import java.util.Optional;

/**
 * Generation input.
 *
 * @param scope the memory to distill
 * @param nameHint a suggested name for the Skill, or null
 * @param skillId the Skill to distill a new version of, or null for a new Skill
 * @param procedureFormat the procedure format of this run, or null for the service's choice
 */
public record GenerateSkill(SkillScope scope, String nameHint, String skillId, SkillProcedureFormat procedureFormat) {
    public GenerateSkill {
        Objects.requireNonNull(scope, "scope");
    }

    public GenerateSkill(SkillScope scope) {
        this(scope, null, null, null);
    }

    public Optional<String> getNameHint() {
        return Optional.ofNullable(nameHint);
    }

    public Optional<String> getSkillId() {
        return Optional.ofNullable(skillId);
    }

    public Optional<SkillProcedureFormat> getProcedureFormat() {
        return Optional.ofNullable(procedureFormat);
    }
}
