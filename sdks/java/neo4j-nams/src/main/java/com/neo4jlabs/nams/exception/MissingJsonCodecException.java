package com.neo4jlabs.nams.exception;

/** Reports that neither Jackson 3 nor Jackson 2 is usable on the classpath, when a client is created. */
public final class MissingJsonCodecException extends MemoryClientException {
    private static final long serialVersionUID = 1L;

    public MissingJsonCodecException(String message, Throwable cause) {
        super(message, cause);
    }
}
