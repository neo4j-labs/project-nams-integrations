package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.TokenProvider;
import com.neo4jlabs.nams.exception.MemoryClientException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.NotSupportedException;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

/** Sends REST calls for the hosted service, with its authentication, logging, and failure mapping. */
final class RestCalls {
    private final URI endpoint;
    private final String apiKey;
    private final JsonExchange exchange;
    private final ClientLogging logging;
    private final int maxRetries;
    private final Duration maxRetryWait;
    private final String workspaceId;
    private final TokenProvider tokenProvider;

    RestCalls(URI endpoint, String apiKey, HttpTransport transport, JsonCodec jsonCodec, ClientLogging logging) {
        this(endpoint, apiKey, transport, jsonCodec, logging, DEFAULT_MAX_RETRIES, DEFAULT_MAX_RETRY_WAIT, null, null);
    }

    RestCalls(
            URI endpoint,
            String apiKey,
            HttpTransport transport,
            JsonCodec jsonCodec,
            ClientLogging logging,
            int maxRetries,
            Duration maxRetryWait,
            String workspaceId,
            TokenProvider tokenProvider) {
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.workspaceId = workspaceId;
        this.tokenProvider = tokenProvider;
        this.exchange = new JsonExchange(transport, jsonCodec, new RestFailures(jsonCodec)::of);
        this.logging = logging;
        this.maxRetries = maxRetries;
        this.maxRetryWait = maxRetryWait;
    }

    <W, T> CompletableFuture<T> get(
            String operation, String path, Map<String, Object> variables, Class<W> wireType, Function<W, T> transform) {
        return logging.call(
                operation,
                log -> retrying(
                        "GET",
                        () -> authorized(token -> exchange.send(
                                operation,
                                HttpCall.get(uriTemplate(path), variables, headers(path, token)),
                                wireType,
                                transform,
                                log))));
    }

    /** Sends a GET whose 404 completes the future with an empty {@code Optional}, as a read of nothing. */
    <W, T> CompletableFuture<Optional<T>> find(
            String operation, String path, Map<String, Object> variables, Class<W> wireType, Function<W, T> transform) {
        return logging.call(
                operation,
                log -> retrying(
                        "GET",
                        () -> authorized(token -> exchange.send(
                                        operation,
                                        HttpCall.get(uriTemplate(path), variables, headers(path, token)),
                                        wireType,
                                        transform.andThen(Optional::of),
                                        log)
                                .exceptionally(RestCalls::emptyWhenNotFound))));
    }

    /** Reads a 404 as an empty {@code Optional}, and rethrows any other failure. */
    static <T> Optional<T> emptyWhenNotFound(Throwable failure) {
        var cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        if (cause instanceof MemoryServiceException service && service.statusCode() == 404) {
            return Optional.empty();
        }
        throw failure instanceof CompletionException completion ? completion : new CompletionException(failure);
    }

    /** Sends a GET that accepts {@code mediaType}, and returns the body's bytes undecoded. */
    CompletableFuture<byte[]> getBytes(String operation, String path, Map<String, Object> variables, String mediaType) {
        return logging.call(
                operation,
                log -> retrying(
                        "GET",
                        () -> authorized(token -> exchange.bytes(
                                operation,
                                HttpCall.get(uriTemplate(path), variables, headers(path, token, mediaType)),
                                log))));
    }

    <W, T> CompletableFuture<T> post(
            String operation,
            String path,
            Map<String, Object> variables,
            Object wireRequest,
            Class<W> wireType,
            Function<W, T> transform) {
        return logging.call(
                operation,
                log -> retrying(
                        "POST",
                        () -> authorized(token -> exchange.post(
                                operation,
                                uriTemplate(path),
                                variables,
                                headers(path, token),
                                () -> wireRequest,
                                wireType,
                                transform,
                                log))));
    }

    <W, T> CompletableFuture<T> postWithoutBody(
            String operation, String path, Map<String, Object> variables, Class<W> wireType, Function<W, T> transform) {
        return logging.call(
                operation,
                log -> retrying(
                        "POST",
                        () -> authorized(token -> exchange.send(
                                operation,
                                HttpCall.post(
                                        uriTemplate(path), variables, headers(path, token), new HttpCall.NoBody()),
                                wireType,
                                transform,
                                log))));
    }

    <W, T> CompletableFuture<T> put(
            String operation,
            String path,
            Map<String, Object> variables,
            Object wireRequest,
            Class<W> wireType,
            Function<W, T> transform) {
        return logging.call(
                operation,
                log -> retrying(
                        "PUT",
                        () -> authorized(token -> exchange.put(
                                operation,
                                uriTemplate(path),
                                variables,
                                headers(path, token),
                                () -> wireRequest,
                                wireType,
                                transform,
                                log))));
    }

    <W, T> CompletableFuture<T> delete(
            String operation, String path, Map<String, Object> variables, Class<W> wireType, Function<W, T> transform) {
        return logging.call(
                operation,
                log -> retrying(
                        "DELETE",
                        () -> authorized(token -> exchange.send(
                                operation,
                                HttpCall.delete(uriTemplate(path), variables, headers(path, token)),
                                wireType,
                                transform,
                                log))));
    }

    /**
     * Sends a GET and ignores its body, failing only on a status that {@code fails} accepts.
     */
    CompletableFuture<Void> probe(String operation, String path, Map<String, Object> variables, IntPredicate fails) {
        return logging.call(
                operation,
                log -> authorized(token -> exchange.<Void, Void>send(
                                operation,
                                HttpCall.get(uriTemplate(path), variables, headers(path, token)),
                                null,
                                ignored -> null,
                                log))
                        .exceptionally(failure -> tolerate(failure, fails)));
    }

    /** Completes a probe unless the failure is a service response whose status {@code fails} accepts. */
    static Void tolerate(Throwable failure, IntPredicate fails) {
        var cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        if (cause instanceof MemoryServiceException service && !fails.test(service.statusCode())) {
            return null;
        }
        throw failure instanceof CompletionException completion ? completion : new CompletionException(failure);
    }

    /** The service's routes under these prefixes act on the caller and name no workspace. */
    private static final List<String> ACCOUNT_LEVEL_PATHS = List.of("/auth/", "/users/me/", "/workspaces");

    static final int DEFAULT_MAX_RETRIES = 2;
    static final Duration DEFAULT_MAX_RETRY_WAIT = Duration.ofMinutes(2);

    // Codes NAMS refuses with before it acts, by status, so a request refused with one and a Retry-After is
    // safe to send again.
    private static final Map<Integer, Set<String>> REFUSALS = Map.of(
            409, Set.of("database_busy"),
            429, Set.of("rate_limited"),
            503, Set.of("writes_paused", "user_partition_not_ready"));

    /**
     * Sends with {@code send}, and again while {@link #retryWait} says to, completing one future. Once that
     * future is done, which a caller's cancel makes it, nothing more is sent.
     */
    private <T> CompletableFuture<T> retrying(String httpMethod, Supplier<CompletableFuture<T>> send) {
        var result = new CompletableFuture<T>();
        attempt(result, httpMethod, send, 0);
        return result;
    }

    private <T> void attempt(
            CompletableFuture<T> result, String httpMethod, Supplier<CompletableFuture<T>> send, int retries) {
        if (result.isDone()) {
            return;
        }
        var unusedAttempt = send.get().whenComplete((value, failure) -> {
            try {
                if (failure == null) {
                    result.complete(value);
                    return;
                }
                var wait = retryWait(failure, httpMethod, retries);
                if (wait == null) {
                    result.completeExceptionally(failure);
                    return;
                }
                CompletableFuture.delayedExecutor(wait.toNanos(), TimeUnit.NANOSECONDS)
                        .execute(() -> {
                            try {
                                attempt(result, httpMethod, send, retries + 1);
                            } catch (RuntimeException thrown) {
                                result.completeExceptionally(thrown);
                            }
                        });
            } catch (RuntimeException thrown) {
                result.completeExceptionally(thrown);
            }
        });
    }

    /**
     * How long to wait before sending again after {@code failure}, or null to give up. A refusal waits its
     * Retry-After. A GET, PUT or DELETE whose exchange failed may have reached NAMS, so it is sent again after
     * 0.5s and then 1s; a POST is not.
     */
    private Duration retryWait(Throwable failure, String httpMethod, int retries) {
        if (retries >= maxRetries) {
            return null;
        }
        var cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        if (cause.getClass() == MemoryClientException.class && unknownOutcome(cause)) {
            return "POST".equals(httpMethod) ? null : Duration.ofMillis(500L << retries);
        }
        if (cause instanceof MemoryServiceException service
                && service.retryAfter().isPresent()
                && service.code()
                        .filter(REFUSALS.getOrDefault(service.statusCode(), Set.of())::contains)
                        .isPresent()) {
            var wait = service.retryAfter().orElseThrow();
            return wait.compareTo(maxRetryWait) <= 0 ? wait : null;
        }
        return null;
    }

    /** Whether a transport failure is an I/O error or a timeout, after which the outcome is unknown. */
    private static boolean unknownOutcome(Throwable failure) {
        for (var cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof IOException || cause instanceof TimeoutException) {
                return true;
            }
        }
        return false;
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
        return logging.call(
                operation, log -> CompletableFuture.failedFuture(new NotSupportedException(operation, message)));
    }

    private String uriTemplate(String path) {
        return endpoint.toString().replaceAll("/+$", "") + path;
    }

    /**
     * Sends with the bearer token of one request: the token provider's when one is configured, else the API key. A
     * provider that fails, or answers no token, fails the request.
     */
    private <T> CompletableFuture<T> authorized(Function<String, CompletableFuture<T>> send) {
        if (tokenProvider == null) {
            return send.apply(apiKey);
        }
        final CompletableFuture<String> token;
        try {
            token = tokenProvider.token();
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(tokenProviderFailed(failure));
        }
        if (token == null) {
            return CompletableFuture.failedFuture(new MemoryClientException("the token provider returned no token"));
        }
        return token.exceptionallyCompose(failure -> CompletableFuture.failedFuture(tokenProviderFailed(failure)))
                .thenCompose(value -> {
                    if (value == null || value.isBlank()) {
                        throw new MemoryClientException("the token provider returned no token");
                    }
                    return send.apply(value);
                });
    }

    private static MemoryClientException tokenProviderFailed(Throwable failure) {
        return new MemoryClientException("the token provider failed", JsonExchange.unwrap(failure));
    }

    /** The memory headers of a request to {@code path} that accepts JSON. */
    private Map<String, String> headers(String path, String token) {
        return headers(path, token, "application/json");
    }

    /** The memory headers of a request to {@code path} that accepts {@code accept}. */
    private Map<String, String> headers(String path, String token, String accept) {
        var headers = new LinkedHashMap<String, String>();
        headers.put("Authorization", "Bearer " + token);
        headers.put("Accept", accept);
        headers.put("Content-Type", "application/json");
        if (workspaceId != null && ACCOUNT_LEVEL_PATHS.stream().noneMatch(path::startsWith)) {
            headers.put("X-Workspace-Id", workspaceId);
        }
        return headers;
    }

    static Instant instant(String value) {
        return value == null || value.isBlank() ? null : Instant.parse(value);
    }

    static <T> List<T> nullToEmpty(List<T> values) {
        return values == null ? List.of() : values;
    }
}
