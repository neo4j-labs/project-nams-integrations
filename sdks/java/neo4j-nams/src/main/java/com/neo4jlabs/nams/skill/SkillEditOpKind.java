package com.neo4jlabs.nams.skill;

/** The change that a {@link SkillEditOp} makes to one step of a Skill's procedure. */
public enum SkillEditOpKind {
    REORDER("reorder"),
    RETYPE("retype"),
    EDIT_CRITERION("edit_criterion"),
    REMOVE("remove");

    private final String wireValue;

    SkillEditOpKind(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code reorder}, {@code retype}, {@code edit_criterion} or {@code remove}
     */
    public String wireValue() {
        return wireValue;
    }
}
