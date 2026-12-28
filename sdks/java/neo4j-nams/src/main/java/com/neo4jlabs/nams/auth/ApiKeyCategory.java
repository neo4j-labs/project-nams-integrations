package com.neo4jlabs.nams.auth;

/**
 * The kind of an API key. A workspace key is bound to one workspace; an admin key acts on the whole account; a
 * lifecycle key creates, provisions and deletes workspaces, and creates workspace keys for them, but reads and writes
 * no memory.
 */
public enum ApiKeyCategory {
    WORKSPACE("workspace"),
    ADMIN("admin"),
    LIFECYCLE("lifecycle");

    private final String wireValue;

    ApiKeyCategory(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code workspace}, {@code admin} or {@code lifecycle}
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
