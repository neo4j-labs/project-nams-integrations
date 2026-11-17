package com.neo4jlabs.nams.reasoning;

/** The completion status of a Tool Call. */
public enum ToolCallStatus {
    PENDING,
    SUCCESS,
    FAILURE,
    ERROR,
    TIMEOUT,
    CANCELLED
}
