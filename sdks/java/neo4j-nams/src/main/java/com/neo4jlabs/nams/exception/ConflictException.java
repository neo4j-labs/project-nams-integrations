package com.neo4jlabs.nams.exception;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** A REST call that conflicts with the current state (409). */
public final class ConflictException extends MemoryServiceException {
    private static final long serialVersionUID = 1L;

    public ConflictException(
            String message,
            String operation,
            int statusCode,
            Map<String, List<String>> responseHeaders,
            String contentType,
            String responseBodyExcerpt,
            String code,
            Duration retryAfter) {
        super(message, operation, statusCode, responseHeaders, contentType, responseBodyExcerpt, code, retryAfter);
    }
}
