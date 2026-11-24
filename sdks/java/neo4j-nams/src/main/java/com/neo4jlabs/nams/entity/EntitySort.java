package com.neo4jlabs.nams.entity;

/** The field that a listing of Entities is ordered by. */
public enum EntitySort {
    NAME("name"),
    TYPE("type"),
    /** The service lists only the Entities that have a confidence: one added without extraction has none. */
    CONFIDENCE("confidence"),
    UPDATED_AT("updatedAt");

    private final String wireValue;

    EntitySort(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code name}, {@code type}, {@code confidence} or {@code updatedAt}
     */
    public String wireValue() {
        return wireValue;
    }
}
