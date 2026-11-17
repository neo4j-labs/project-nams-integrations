package com.neo4jlabs.nams.exception;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public sealed class MemoryServiceException extends MemoryClientException
        permits AuthenticationException,
                BadRequestException,
                ConflictException,
                UnprocessableEntityException,
                ExternalDatabaseException,
                RateLimitException,
                ServiceUnavailableException {
    private static final long serialVersionUID = 1L;

    private final ResponseDiagnostics diagnostics;
    private final Map<String, List<String>> responseHeaders;
    private final String code;
    private final Duration retryAfter;

    public MemoryServiceException(
            String operation,
            int statusCode,
            Map<String, List<String>> responseHeaders,
            String contentType,
            String responseBodyExcerpt) {
        this(
                operation + " failed with HTTP " + statusCode,
                operation,
                statusCode,
                responseHeaders,
                contentType,
                responseBodyExcerpt,
                null,
                null);
    }

    /**
     * Creates a failure with its own message, and the NAMS error code and {@code Retry-After} delay of the
     * response, either of which may be null.
     */
    public MemoryServiceException(
            String message,
            String operation,
            int statusCode,
            Map<String, List<String>> responseHeaders,
            String contentType,
            String responseBodyExcerpt,
            String code,
            Duration retryAfter) {
        super(message);
        this.diagnostics = new ResponseDiagnostics(operation, statusCode, contentType, responseBodyExcerpt);
        this.responseHeaders = immutableHeaders(responseHeaders);
        this.code = code;
        this.retryAfter = retryAfter;
    }

    public String operation() {
        return diagnostics.operation();
    }

    public int statusCode() {
        return diagnostics.statusCode();
    }

    public Map<String, List<String>> responseHeaders() {
        return responseHeaders;
    }

    public String contentType() {
        return diagnostics.contentType();
    }

    public String responseBodyExcerpt() {
        return diagnostics.responseBodyExcerpt();
    }

    /** The NAMS error code, such as {@code database_busy}, when the response gives one. */
    public Optional<String> code() {
        return Optional.ofNullable(code);
    }

    /**
     * The {@code Retry-After} delay, when the response gives it in seconds. An HTTP-date value counts as
     * absent.
     */
    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }

    private static Map<String, List<String>> immutableHeaders(Map<String, List<String>> headers) {
        var copy = new LinkedHashMap<String, List<String>>();
        headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        return Collections.unmodifiableMap(copy);
    }
}
