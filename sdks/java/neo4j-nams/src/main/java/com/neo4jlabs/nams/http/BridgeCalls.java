package com.neo4jlabs.nams.http;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.neo4jlabs.nams.exception.NotSupportedException;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoField;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

/**
 * Sends Bridge Methods: each is one {@code POST {baseUrl}/{snake_case_method}} with a
 * snake_case JSON body, sharing the logging and failure mapping of the REST client.
 */
final class BridgeCalls {
    private final URI endpoint;
    private final String apiKey;
    private final JsonCodec jsonCodec;
    private final JsonExchange exchange;
    private final ClientLogging logging;

    BridgeCalls(URI endpoint, String apiKey, HttpTransport transport, JsonCodec jsonCodec, ClientLogging logging) {
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.jsonCodec = jsonCodec;
        this.exchange = new JsonExchange(transport, jsonCodec);
        this.logging = logging;
    }

    /**
     * Posts the request that {@code wireRequest} supplies to the Bridge Method. A null
     * {@code wireType} ignores the response body.
     */
    <W, T> CompletableFuture<T> call(
            String operation, String method, Supplier<?> wireRequest, Class<W> wireType, Function<W, T> transform) {
        return logging.call(
                operation,
                log -> exchange.post(
                        operation, uri(method), Map.of(), headers(), wireRequest, wireType, transform, log));
    }

    private String uri(String method) {
        return endpoint.toString().replaceAll("/+$", "") + "/" + method;
    }

    /** Posts a Bridge Method and ignores its body, failing only on a status that {@code fails} accepts. */
    CompletableFuture<Void> probe(String operation, String method, IntPredicate fails) {
        return logging.call(
                operation,
                log -> exchange.<Void, Void>post(
                                operation, uri(method), Map.of(), headers(), Empty::new, null, ignored -> null, log)
                        .exceptionally(failure -> RestCalls.tolerate(failure, fails)));
    }

    /** Completes at once without a request. */
    CompletableFuture<Void> noOp(String operation) {
        return logging.call(operation, log -> CompletableFuture.completedFuture(null));
    }

    <T> CompletableFuture<T> notSupported(String operation) {
        return notSupported(operation, operation + " is not supported by the bridge transport");
    }

    <T> CompletableFuture<T> notSupported(String operation, String message) {
        return logging.call(
                operation, log -> CompletableFuture.failedFuture(new NotSupportedException(operation, message)));
    }

    /** Fails without a request: the bridge protocol has no field for this part of the operation. */
    <T> CompletableFuture<T> restOnlyPart(String operation, String part) {
        return notSupported(operation, operation + " takes no " + part + " on the bridge transport: it is REST-only");
    }

    Object json(String text) {
        return jsonCodec.decode(text.getBytes(UTF_8), Object.class);
    }

    String text(Object json) {
        return new String(jsonCodec.encode(json), UTF_8);
    }

    private Map<String, String> headers() {
        var headers = new LinkedHashMap<String, String>();
        if (apiKey != null) {
            headers.put("Authorization", "Bearer " + apiKey);
        }
        headers.put("Accept", "application/json");
        headers.put("Content-Type", "application/json");
        return headers;
    }

    private record Empty() {}

    /** Parses an ISO 8601 date-time; one without an offset is read as UTC. */
    static Instant instant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        var parsed = DateTimeFormatter.ISO_DATE_TIME.parse(value);
        return parsed.isSupported(ChronoField.OFFSET_SECONDS)
                ? Instant.from(parsed)
                : LocalDateTime.from(parsed).toInstant(ZoneOffset.UTC);
    }
}
