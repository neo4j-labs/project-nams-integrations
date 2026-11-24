package com.neo4jlabs.nams.entity;

/** The direction of the order of a listing of Entities. */
public enum SortOrder {
    ASC("asc"),
    DESC("desc");

    private final String wireValue;

    SortOrder(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code asc} or {@code desc}
     */
    public String wireValue() {
        return wireValue;
    }
}
