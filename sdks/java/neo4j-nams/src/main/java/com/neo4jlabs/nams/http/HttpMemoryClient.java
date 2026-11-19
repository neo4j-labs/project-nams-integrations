package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.auth.AuthClient;
import com.neo4jlabs.nams.conversation.ShortTermMemory;
import com.neo4jlabs.nams.entity.LongTermMemory;
import com.neo4jlabs.nams.ontology.OntologyClient;
import com.neo4jlabs.nams.query.QueryConsole;
import com.neo4jlabs.nams.reasoning.ReasoningMemory;
import com.neo4jlabs.nams.user.UserMemoryDeletion;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * HTTP memory operations. Internal implementation and not part of the
 * {@link HttpTransport} SPI; use MemoryClient factories.
 */
public final class HttpMemoryClient implements MemoryClient {
    private final RestCalls rest;
    private final ShortTermMemory shortTerm;
    private final LongTermMemory longTerm;
    private final ReasoningMemory reasoning;
    private final QueryConsole query;
    private final AuthClient auth;
    private final OntologyClient ontology;

    HttpMemoryClient(URI endpoint, String apiKey, HttpTransport transport, JsonCodec jsonCodec, ClientLogging logging) {
        this(
                endpoint,
                apiKey,
                transport,
                jsonCodec,
                logging,
                RestCalls.DEFAULT_MAX_RETRIES,
                RestCalls.DEFAULT_MAX_RETRY_WAIT,
                null);
    }

    HttpMemoryClient(
            URI endpoint,
            String apiKey,
            HttpTransport transport,
            JsonCodec jsonCodec,
            ClientLogging logging,
            int maxRetries,
            Duration maxRetryWait,
            String workspaceId) {
        this.rest =
                new RestCalls(endpoint, apiKey, transport, jsonCodec, logging, maxRetries, maxRetryWait, workspaceId);
        this.shortTerm = new RestShortTermMemory(this, rest);
        this.longTerm = new RestLongTermMemory(rest);
        this.reasoning = new RestReasoningMemory(this, rest);
        this.query = new RestQueryConsole(rest);
        this.auth = new RestAuthClient(rest);
        this.ontology = new RestOntologyClient(rest, jsonCodec);
        logging.initialized(endpoint, transport.name(), jsonCodec.name());
    }

    /** Creates a REST client from the configuration. Performs no I/O: the endpoint is only logged. */
    public static MemoryClient create(MemoryClientConfiguration configuration) {
        var jsonCodec = JsonCodecs.select();
        return new HttpMemoryClient(
                configuration.baseUrl(),
                configuration.apiKey(),
                configuration.httpTransport(),
                jsonCodec,
                new ClientLogging(),
                configuration.maxRetries(),
                configuration.maxRetryWait(),
                configuration.workspaceId());
    }

    @Override
    public ShortTermMemory shortTerm() {
        return shortTerm;
    }

    @Override
    public LongTermMemory longTerm() {
        return longTerm;
    }

    @Override
    public ReasoningMemory reasoning() {
        return reasoning;
    }

    @Override
    public QueryConsole query() {
        return query;
    }

    @Override
    public AuthClient auth() {
        return auth;
    }

    @Override
    public OntologyClient ontology() {
        return ontology;
    }

    @Override
    public CompletableFuture<Void> connect() {
        return rest.probe(
                "connect",
                "/conversations?limit={limit}",
                Map.of("limit", 1),
                status -> status == 400 || status == 401 || status == 403 || status >= 500);
    }

    @Override
    public CompletableFuture<Void> close() {
        return rest.noOp("close");
    }

    @Override
    public CompletableFuture<Void> clearAllData() {
        var calls = new CancelForwarding();
        return calls.of(clearAllData(calls));
    }

    /** NAMS answers incomplete when it ran out of time, and a repeated call continues the deletion. */
    private CompletableFuture<Void> clearAllData(CancelForwarding calls) {
        return calls.track(rest.delete(
                        "clearAllData",
                        "/memory/all",
                        Map.of(),
                        WorkspaceMemoryDeletionResponse.class,
                        response -> "incomplete".equals(response.status())))
                .thenCompose(incomplete -> incomplete ? clearAllData(calls) : CompletableFuture.completedFuture(null));
    }

    private record WorkspaceMemoryDeletionResponse(String status) {}

    @Override
    public CompletableFuture<UserMemoryDeletion> deleteUserMemory(String userId) {
        Objects.requireNonNull(userId, "userId");
        if (userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        return rest.delete(
                "deleteUserMemory",
                "/memory?userId={userId}",
                Map.of("userId", userId),
                UserMemoryDeletionResponse.class,
                response -> {
                    var complete = switch (Objects.requireNonNull(response.status(), "status is required")) {
                        case "deleted" -> true;
                        case "incomplete" -> false;
                        default -> throw new IllegalArgumentException("unknown deletion status");
                    };
                    return new UserMemoryDeletion(response.userId(), complete);
                });
    }

    private record UserMemoryDeletionResponse(String userId, String status) {}
}
