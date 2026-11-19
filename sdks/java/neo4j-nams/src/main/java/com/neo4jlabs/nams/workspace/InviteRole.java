package com.neo4jlabs.nams.workspace;

/** The role that an invitation gives in a workspace. An owner is never invited. */
public enum InviteRole {
    ADMIN("admin"),
    DEVELOPER("developer"),
    VIEWER("viewer");

    private final String wireValue;

    InviteRole(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code admin}, {@code developer} or {@code viewer}
     */
    public String wireValue() {
        return wireValue;
    }
}
