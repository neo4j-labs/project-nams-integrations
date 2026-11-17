package com.neo4jlabs.nams.exception;

public final class MissingJsonCodecException extends MemoryClientException {
    private static final long serialVersionUID = 1L;

    public MissingJsonCodecException(String message, Throwable cause) {
        super(message, cause);
    }
}
