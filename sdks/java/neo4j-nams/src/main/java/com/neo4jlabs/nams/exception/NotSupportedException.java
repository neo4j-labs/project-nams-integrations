package com.neo4jlabs.nams.exception;

/**
 * Reports an operation that the selected transport cannot carry. The client
 * completes the operation's future with it before sending any request.
 */
public final class NotSupportedException extends MemoryClientException {
    private static final long serialVersionUID = 1L;

    private final String operation;

    public NotSupportedException(String operation, String message) {
        super(message);
        this.operation = operation;
    }

    /** The name of the operation that the transport cannot carry. */
    public String operation() {
        return operation;
    }
}
