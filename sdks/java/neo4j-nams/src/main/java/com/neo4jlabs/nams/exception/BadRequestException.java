package com.neo4jlabs.nams.exception;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** A REST call the service rejected as malformed (400). */
public sealed class BadRequestException extends MemoryServiceException permits InvalidLimitException {
    private static final long serialVersionUID = 1L;

    public BadRequestException(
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
