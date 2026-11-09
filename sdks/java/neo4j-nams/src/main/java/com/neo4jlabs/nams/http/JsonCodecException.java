package com.neo4jlabs.nams.http;

final class JsonCodecException extends RuntimeException {
    JsonCodecException(String message, Throwable cause) {
        super(message, cause);
    }
}
