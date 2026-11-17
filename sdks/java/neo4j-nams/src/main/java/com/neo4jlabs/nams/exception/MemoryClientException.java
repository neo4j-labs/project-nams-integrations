package com.neo4jlabs.nams.exception;

public class MemoryClientException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public MemoryClientException(String message) {
        super(message);
    }

    public MemoryClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
