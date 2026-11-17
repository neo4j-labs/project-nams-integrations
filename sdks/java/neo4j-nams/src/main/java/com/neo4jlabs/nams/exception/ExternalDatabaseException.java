package com.neo4jlabs.nams.exception;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** A REST call that failed in the workspace's own database (424). */
public final class ExternalDatabaseException extends MemoryServiceException {
    private static final long serialVersionUID = 1L;

    public ExternalDatabaseException(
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
