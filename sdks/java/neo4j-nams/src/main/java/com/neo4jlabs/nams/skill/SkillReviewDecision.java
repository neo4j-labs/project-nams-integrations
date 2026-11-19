package com.neo4jlabs.nams.skill;

/** A decision on the latest version of a Skill: an approved version can be published, a rejected one cannot. */
public enum SkillReviewDecision {
    APPROVE("approve"),
    REJECT("reject");

    private final String wireValue;

    SkillReviewDecision(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code approve} or {@code reject}
     */
    public String wireValue() {
        return wireValue;
    }
}
