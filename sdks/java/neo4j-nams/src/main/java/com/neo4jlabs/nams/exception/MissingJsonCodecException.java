package com.neo4jlabs.nams.exception;

public final class MissingJsonCodecException extends MemoryClientException {
    public MissingJsonCodecException(String message, Throwable cause) {
        super(message, cause);
    }
}
