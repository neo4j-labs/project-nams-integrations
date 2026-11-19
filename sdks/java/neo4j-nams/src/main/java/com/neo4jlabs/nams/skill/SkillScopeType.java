package com.neo4jlabs.nams.skill;

/** What a Skill distillation reads from the workspace's memory. */
public enum SkillScopeType {
    WORKSPACE("workspace"),
    CONVERSATIONS("conversations"),
    TRACES("traces"),
    ENTITY("entity"),
    ONTOLOGY_CLASS("ontology_class"),
    TIME("time");

    private final String wireValue;

    SkillScopeType(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return the scope type as the service writes it, such as {@code ontology_class}
     */
    public String wireValue() {
        return wireValue;
    }
}
