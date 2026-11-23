package com.neo4jlabs.nams.review;

/** A band of the pending queue: the two Entities of a pair have different types, or the same type. */
public enum ReviewBand {
    TYPE_CONFLICT("type_conflict"),
    SIMILARITY("similarity");

    private final String wireValue;

    ReviewBand(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code type_conflict} or {@code similarity}
     */
    public String wireValue() {
        return wireValue;
    }
}
