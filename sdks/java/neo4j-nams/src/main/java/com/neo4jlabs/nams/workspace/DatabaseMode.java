package com.neo4jlabs.nams.workspace;

/** Where a workspace's memory is stored: a database that the service manages, or an external Neo4j. */
public enum DatabaseMode {
    MANAGED("managed"),
    EXTERNAL("external");

    private final String wireValue;

    DatabaseMode(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code managed} or {@code external}
     */
    public String wireValue() {
        return wireValue;
    }
}
