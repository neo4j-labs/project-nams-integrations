package com.neo4jlabs.nams.http;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.neo4jlabs.nams.exception.MemoryClientException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.ResponseDecodingException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Encodes, sends, and decodes one memory call, and maps each failure to the
 * client-owned exceptions. Shared by the REST and bridge clients.
 */
final class JsonExchange {
    private static final int BODY_EXCERPT_LIMIT = 1024;

    private final HttpTransport transport;
    private final JsonCodec jsonCodec;
    private final ServiceFailure serviceFailure;

    JsonExchange(HttpTransport transport, JsonCodec jsonCodec) {
        this(transport, jsonCodec, ServiceFailure.UNTYPED);
    }

    JsonExchange(HttpTransport transport, JsonCodec jsonCodec, ServiceFailure serviceFailure) {
        this.transport = transport;
        this.jsonCodec = jsonCodec;
        this.serviceFailure = serviceFailure;
    }

    /** Maps a non-success response to the exception its operation fails with. */
    @FunctionalInterface
    interface ServiceFailure {
        ServiceFailure UNTYPED = (operation, result, excerpt) ->
                new MemoryServiceException(operation, result.status(), result.headers(), result.contentType(), excerpt);

        MemoryServiceException of(String operation, HttpResult result, String excerpt);
    }

    /**
     * Encodes the request supplied by {@code wireRequest} and posts it. A failure
     * to build or encode the request fails the returned future before sending.
     */
    <W, T> CompletableFuture<T> post(
            String operation,
            String uriTemplate,
            Map<String, Object> variables,
            Map<String, String> headers,
            Supplier<?> wireRequest,
            Class<W> wireType,
            Function<W, T> transform,
            ClientLogging.Operation log) {
        return sendEncoded(
                operation, HttpCall::post, uriTemplate, variables, headers, wireRequest, wireType, transform, log);
    }

    /** As {@link #post}, with a PUT. */
    <W, T> CompletableFuture<T> put(
            String operation,
            String uriTemplate,
            Map<String, Object> variables,
            Map<String, String> headers,
            Supplier<?> wireRequest,
            Class<W> wireType,
            Function<W, T> transform,
            ClientLogging.Operation log) {
        return sendEncoded(
                operation, HttpCall::put, uriTemplate, variables, headers, wireRequest, wireType, transform, log);
    }

    @FunctionalInterface
    private interface CallWithBody {
        HttpCall of(String uriTemplate, Map<String, Object> variables, Map<String, String> headers, HttpCall.Body body);
    }

    private <W, T> CompletableFuture<T> sendEncoded(
            String operation,
            CallWithBody method,
            String uriTemplate,
            Map<String, Object> variables,
            Map<String, String> headers,
            Supplier<?> wireRequest,
            Class<W> wireType,
            Function<W, T> transform,
            ClientLogging.Operation log) {
        log.phase(ClientLogging.Phase.ENCODE);
        final byte[] body;
        try {
            body = jsonCodec.encode(wireRequest.get());
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(
                    new MemoryClientException(operation + " could not encode request JSON", failure));
        }
        log.phase(ClientLogging.Phase.REQUEST);
        var call = method.of(uriTemplate, variables, headers, new HttpCall.ByteArrayBody(body));
        return send(operation, call, wireType, transform, log);
    }

    /**
     * Sends the call and decodes a success body into {@code wireType}; a null
     * {@code wireType} ignores the body and passes null to {@code transform}.
     */
    <W, T> CompletableFuture<T> send(
            String operation, HttpCall call, Class<W> wireType, Function<W, T> transform, ClientLogging.Operation log) {
        return exchange(operation, call, log).thenApply(result -> {
            if (!result.isSuccess()) {
                throw serviceFailure.of(operation, result, excerpt(result.body()));
            }
            if (wireType == null) {
                return transform.apply(null);
            }
            log.phase(ClientLogging.Phase.DECODE);
            try {
                return transform.apply(jsonCodec.decode(result.body(), wireType));
            } catch (RuntimeException failure) {
                throw new ResponseDecodingException(
                        operation, result.status(), result.contentType(), excerpt(result.body()), failure);
            }
        });
    }

    /** Sends the call and returns a success body's bytes as the service sent them, in a new array. */
    CompletableFuture<byte[]> bytes(String operation, HttpCall call, ClientLogging.Operation log) {
        return exchange(operation, call, log).thenApply(result -> {
            if (!result.isSuccess()) {
                throw serviceFailure.of(operation, result, excerpt(result.body()));
            }
            return result.body().clone();
        });
    }

    private CompletableFuture<HttpResult> exchange(String operation, HttpCall call, ClientLogging.Operation log) {
        log.phase(ClientLogging.Phase.TRANSPORT);
        try {
            return transport.send(call).handle((result, failure) -> {
                if (failure != null) {
                    throw new MemoryClientException(operation + " HTTP request failed", unwrap(failure));
                }
                log.response(result);
                return result;
            });
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(
                    new MemoryClientException(operation + " HTTP request failed", failure));
        }
    }

    private static Throwable unwrap(Throwable failure) {
        var current = failure;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static String excerpt(byte[] body) {
        var text = new String(body, UTF_8);
        return text.length() <= BODY_EXCERPT_LIMIT ? text : text.substring(0, BODY_EXCERPT_LIMIT) + "…";
    }
}
