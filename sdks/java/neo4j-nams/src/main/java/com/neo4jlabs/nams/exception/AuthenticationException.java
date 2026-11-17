package com.neo4jlabs.nams.exception;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** A REST call the service refused because of its credentials (401). */
public sealed class AuthenticationException extends MemoryServiceException permits ForbiddenException {
    private static final long serialVersionUID = 1L;

    public AuthenticationException(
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
