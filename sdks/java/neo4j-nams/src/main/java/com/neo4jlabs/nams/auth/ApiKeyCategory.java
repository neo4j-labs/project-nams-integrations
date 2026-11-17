package com.neo4jlabs.nams.auth;

/** The kind of an API key: a workspace key is bound to one workspace, and an admin key is account-wide. */
public enum ApiKeyCategory {
    WORKSPACE("workspace"),
    ADMIN("admin");

    private final String wireValue;

    ApiKeyCategory(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code workspace} or {@code admin}
     */
    public String wireValue() {
        return wireValue;
    }

    /**
     * Returns the category that the service names, or null for a name this client does not know.
     *
     * @param wireValue the service's name, or null
     * @return the category, or null
     */
    public static ApiKeyCategory fromWireValue(String wireValue) {
        for (var category : values()) {
            if (category.wireValue.equals(wireValue)) {
                return category;
            }
        }
        return null;
    }
}
