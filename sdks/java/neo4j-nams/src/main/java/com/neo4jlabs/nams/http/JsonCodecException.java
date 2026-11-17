package com.neo4jlabs.nams.http;

final class JsonCodecException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    JsonCodecException(String message, Throwable cause) {
        super(message, cause);
    }
}
