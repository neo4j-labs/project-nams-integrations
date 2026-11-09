package com.neo4jlabs.nams.exception;

public class MemoryClientException extends RuntimeException {
    public MemoryClientException(String message) {
        super(message);
    }

    public MemoryClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
