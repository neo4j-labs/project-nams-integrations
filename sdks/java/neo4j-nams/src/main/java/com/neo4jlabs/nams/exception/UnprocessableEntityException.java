package com.neo4jlabs.nams.exception;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** A REST call that is well formed but cannot be applied (422). */
public final class UnprocessableEntityException extends MemoryServiceException {
    private static final long serialVersionUID = 1L;

    public UnprocessableEntityException(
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
