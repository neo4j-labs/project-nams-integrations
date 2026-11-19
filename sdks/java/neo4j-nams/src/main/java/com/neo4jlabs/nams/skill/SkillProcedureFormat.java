package com.neo4jlabs.nams.skill;

/** The form of a Skill's procedure: a graph of steps, or prose. */
public enum SkillProcedureFormat {
    GRAPH("graph"),
    PROSE("prose");

    private final String wireValue;

    SkillProcedureFormat(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code graph} or {@code prose}
     */
    public String wireValue() {
        return wireValue;
    }
}
