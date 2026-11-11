package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.NotSupportedException;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.IntPredicate;

/** Sends REST calls for the hosted service, with its authentication, logging, and failure mapping. */
final class RestCalls {
    private final URI endpoint;
    private final String apiKey;
    private final JsonExchange exchange;
    private final ClientLogging logging;

    RestCalls(URI endpoint, String apiKey, HttpTransport transport, JsonCodec jsonCodec, ClientLogging logging) {
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.exchange = new JsonExchange(transport, jsonCodec);
        this.logging = logging;
    }

    <W, T> CompletableFuture<T> get(String operation, String path, Map<String, Object> variables,
            Class<W> wireType, Function<W, T> transform) {
        return logging.call(operation, log -> exchange.send(
                operation, HttpCall.get(uriTemplate(path), variables, headers()), wireType, transform, log));
    }

    <W, T> CompletableFuture<T> post(String operation, String path, Map<String, Object> variables,
            Object wireRequest, Class<W> wireType, Function<W, T> transform) {
        return logging.call(operation, log -> exchange.post(
                operation, uriTemplate(path), variables, headers(), () -> wireRequest, wireType, transform, log));
    }

    <W, T> CompletableFuture<T> delete(String operation, String path, Map<String, Object> variables,
            Class<W> wireType, Function<W, T> transform) {
        return logging.call(operation, log -> exchange.send(
                operation, HttpCall.delete(uriTemplate(path), variables, headers()), wireType, transform, log));
    }

    /**
     * Sends a GET and ignores its body, failing only on a status that {@code fails} accepts.
     */
    CompletableFuture<Void> probe(String operation, String path, Map<String, Object> variables, IntPredicate fails) {
        return logging.call(operation, log -> exchange.<Void, Void>send(operation,
                HttpCall.get(uriTemplate(path), variables, headers()), null, ignored -> null, log)
                .exceptionally(failure -> tolerate(failure, fails)));
    }

    /** Completes a probe unless the failure is a service response whose status {@code fails} accepts. */
    static Void tolerate(Throwable failure, IntPredicate fails) {
        var cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause() : failure;
        if (cause instanceof MemoryServiceException service && !fails.test(service.statusCode())) {
            return null;
        }
        throw failure instanceof CompletionException completion ? completion : new CompletionException(failure);
    }

    /** Completes at once without a request, as an operation that the transport carries as a no-op. */
    CompletableFuture<Void> noOp(String operation) {
        return logging.call(operation, log -> CompletableFuture.completedFuture(null));
    }

    /** Fails with {@link NotSupportedException}, without a request, for an operation the hosted API lacks. */
    <T> CompletableFuture<T> notSupported(String operation) {
        return notSupported(operation, operation + " is not supported by the REST transport");
    }

    <T> CompletableFuture<T> notSupported(String operation, String message) {
        return logging.call(operation, log -> CompletableFuture.failedFuture(
                new NotSupportedException(operation, message)));
    }

    private String uriTemplate(String path) {
        return endpoint.toString().replaceAll("/+$", "") + path;
    }

    private Map<String, String> headers() {
        var headers = new LinkedHashMap<String, String>();
        headers.put("Authorization", "Bearer " + apiKey);
        headers.put("Accept", "application/json");
        headers.put("Content-Type", "application/json");
        return headers;
    }

    static Instant instant(String value) {
        return value == null || value.isBlank() ? null : Instant.parse(value);
    }

    static <T> List<T> nullToEmpty(List<T> values) {
        return values == null ? List.of() : values;
    }
}
