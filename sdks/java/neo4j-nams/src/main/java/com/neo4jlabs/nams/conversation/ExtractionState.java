package com.neo4jlabs.nams.conversation;

/**
 * Where entity extraction stands for a Message. {@link #DONE} and {@link #SKIPPED} are final; a Message in
 * {@link #ERROR} may be retried.
 */
public enum ExtractionState {
    PENDING("pending"),
    PROCESSING("processing"),
    DONE("done"),
    ERROR("error"),
    SKIPPED("skipped");

    private final String wireValue;

    ExtractionState(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return the lower-case name, such as {@code done}
     */
    public String wireValue() {
        return wireValue;
    }

    /**
     * Returns the state that the service names, or null for a name this client does not know.
     *
     * @param wireValue the service's name, or null
     * @return the state, or null
     */
    public static ExtractionState fromWireValue(String wireValue) {
        for (var state : values()) {
            if (state.wireValue.equals(wireValue)) {
                return state;
            }
        }
        return null;
    }
}
