package com.neo4jlabs.nams.exception;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/** A REST call that asked for more than the service returns (400 {@code invalid_limit}). */
public final class InvalidLimitException extends BadRequestException {
    private static final long serialVersionUID = 1L;

    private final Integer max;

    public InvalidLimitException(
            String message,
            String operation,
            int statusCode,
            Map<String, List<String>> responseHeaders,
            String contentType,
            String responseBodyExcerpt,
            String code,
            Duration retryAfter,
            Integer max) {
        super(message, operation, statusCode, responseHeaders, contentType, responseBodyExcerpt, code, retryAfter);
        this.max = max;
    }

    /** The largest limit the service accepts, when the response gives it. */
    public OptionalInt max() {
        return max == null ? OptionalInt.empty() : OptionalInt.of(max);
    }
}
