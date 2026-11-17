package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.exception.AuthenticationException;
import com.neo4jlabs.nams.exception.BadRequestException;
import com.neo4jlabs.nams.exception.ConflictException;
import com.neo4jlabs.nams.exception.ExternalDatabaseException;
import com.neo4jlabs.nams.exception.ForbiddenException;
import com.neo4jlabs.nams.exception.InvalidLimitException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.RateLimitException;
import com.neo4jlabs.nams.exception.ServiceUnavailableException;
import com.neo4jlabs.nams.exception.UnprocessableEntityException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** The exception a REST operation fails with for each non-success status. */
final class RestFailures {
    private final JsonCodec jsonCodec;

    RestFailures(JsonCodec jsonCodec) {
        this.jsonCodec = jsonCodec;
    }

    MemoryServiceException of(String operation, HttpResult result, String excerpt) {
        int status = result.status();
        var headers = result.headers();
        var contentType = result.contentType();
        var body = body(result);
        var code = text(body.code()) != null ? text(body.code()) : text(body.error());
        var said = text(body.message()) != null ? text(body.message()) : text(body.error());
        var message = message(operation, status, code, said);
        var retryAfter = retryAfter(result);
        if (status == 400 && "invalid_limit".equals(code)) {
            return new InvalidLimitException(
                    message,
                    operation,
                    status,
                    headers,
                    contentType,
                    excerpt,
                    code,
                    retryAfter,
                    body.max() instanceof Number max ? max.intValue() : null);
        }
        Failure type = switch (status) {
            case 400 -> BadRequestException::new;
            case 401 -> AuthenticationException::new;
            case 403 -> ForbiddenException::new;
            case 409 -> ConflictException::new;
            case 422 -> UnprocessableEntityException::new;
            case 424 -> ExternalDatabaseException::new;
            case 429 -> RateLimitException::new;
            case 503 -> ServiceUnavailableException::new;
            default -> MemoryServiceException::new;
        };
        return type.create(message, operation, status, headers, contentType, excerpt, code, retryAfter);
    }

    /** The constructor shared by the status-specific failures. */
    @FunctionalInterface
    private interface Failure {
        MemoryServiceException create(
                String message,
                String operation,
                int status,
                Map<String, List<String>> headers,
                String contentType,
                String excerpt,
                String code,
                Duration retryAfter);
    }

    /** {@code <operation> failed: HTTP <status>}, then the code and the text where present, without repeating one. */
    private static String message(String operation, int status, String code, String said) {
        var message = new StringBuilder(operation).append(" failed: HTTP ").append(status);
        if (code != null) {
            message.append(": ").append(code);
        }
        if (said != null && !said.equals(code)) {
            message.append(": ").append(said);
        }
        return message.toString();
    }

    /** The fields of a NAMS error body; any of them may be absent or of another JSON type. */
    private record ErrorBody(Object code, Object error, Object message, Object max) {}

    private ErrorBody body(HttpResult result) {
        try {
            var body = jsonCodec.decode(result.body(), ErrorBody.class);
            return body == null ? new ErrorBody(null, null, null, null) : body;
        } catch (RuntimeException notAnErrorBody) {
            return new ErrorBody(null, null, null, null);
        }
    }

    /** {@code Retry-After} in seconds; an HTTP date counts as absent. */
    private static Duration retryAfter(HttpResult result) {
        return result.firstHeader("Retry-After")
                .map(String::trim)
                .filter(value -> value.matches("[0-9]{1,9}"))
                .map(value -> Duration.ofSeconds(Long.parseLong(value)))
                .orElse(null);
    }

    private static String text(Object value) {
        return value instanceof String text && !text.isEmpty() ? text : null;
    }
}
