package com.neo4jlabs.nams.conversation;

/** What a delete of a Conversation also removes. */
public enum ConversationPurge {
    /** The Entities and relationships extracted only from the Conversation, with the aliases of those Entities. */
    EXTRACTED("extracted");

    private final String wireValue;

    ConversationPurge(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code extracted}
     */
    public String wireValue() {
        return wireValue;
    }
}
