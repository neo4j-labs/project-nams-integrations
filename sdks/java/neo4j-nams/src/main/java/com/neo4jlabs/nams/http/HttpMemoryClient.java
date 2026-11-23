package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.TokenProvider;
import com.neo4jlabs.nams.auth.AuthClient;
import com.neo4jlabs.nams.conversation.ShortTermMemory;
import com.neo4jlabs.nams.entity.LongTermMemory;
import com.neo4jlabs.nams.ontology.OntologyClient;
import com.neo4jlabs.nams.query.QueryConsole;
import com.neo4jlabs.nams.reasoning.ReasoningMemory;
import com.neo4jlabs.nams.review.ReviewsClient;
import com.neo4jlabs.nams.skill.SkillsClient;
import com.neo4jlabs.nams.user.UserMemoryCounts;
import com.neo4jlabs.nams.user.UserMemoryDeletion;
import com.neo4jlabs.nams.workspace.WorkspaceClient;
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
    private final ReviewsClient reviews;
    private final SkillsClient skills;
    private final WorkspaceClient workspace;

    HttpMemoryClient(URI endpoint, String apiKey, HttpTransport transport, JsonCodec jsonCodec, ClientLogging logging) {
        this(
                endpoint,
                apiKey,
                transport,
                jsonCodec,
                logging,
                RestCalls.DEFAULT_MAX_RETRIES,
                RestCalls.DEFAULT_MAX_RETRY_WAIT,
                null,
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
            String workspaceId,
            TokenProvider tokenProvider) {
        this.rest = new RestCalls(
                endpoint, apiKey, transport, jsonCodec, logging, maxRetries, maxRetryWait, workspaceId, tokenProvider);
        this.shortTerm = new RestShortTermMemory(this, rest);
        this.longTerm = new RestLongTermMemory(rest);
        this.reasoning = new RestReasoningMemory(this, rest);
        this.query = new RestQueryConsole(rest);
        this.auth = new RestAuthClient(rest);
        this.ontology = new RestOntologyClient(rest, jsonCodec);
        this.reviews = new RestReviewsClient(rest);
        this.skills = new RestSkillsClient(rest);
        this.workspace = new RestWorkspaceClient(rest);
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
                configuration.workspaceId(),
                configuration.tokenProvider());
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
    public ReviewsClient reviews() {
        return reviews;
    }

    @Override
    public SkillsClient skills() {
        return skills;
    }

    @Override
    public WorkspaceClient workspace() {
        return workspace;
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
        var calls = new CancelForwarding();
        return calls.of(deleteUserMemory(calls, userId, new UserMemoryCounts(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)));
    }

    /** NAMS answers incomplete when it ran out of time, and a repeated call continues the deletion. */
    private CompletableFuture<UserMemoryDeletion> deleteUserMemory(
            CancelForwarding calls, String userId, UserMemoryCounts sofar) {
        return calls.track(rest.delete(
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
                            var deletion = new UserMemoryDeletion(
                                    response.userId() == null ? userId : response.userId(),
                                    plus(sofar, response.deleted()));
                            return new DeletionRound(complete, deletion);
                        }))
                .thenCompose(round -> round.complete()
                        ? CompletableFuture.completedFuture(round.deletion())
                        : deleteUserMemory(calls, userId, round.deletion().deleted()));
    }

    private static UserMemoryCounts plus(UserMemoryCounts sofar, CountsResponse more) {
        if (more == null) {
            return sofar;
        }
        return new UserMemoryCounts(
                sofar.conversations() + count(more.conversations()),
                sofar.messages() + count(more.messages()),
                sofar.entities() + count(more.entities()),
                sofar.relationships() + count(more.relationships()),
                sofar.aliases() + count(more.aliases()),
                sofar.observations() + count(more.observations()),
                sofar.reflections() + count(more.reflections()),
                sofar.reasoningTraces() + count(more.reasoningTraces()),
                sofar.agentSteps() + count(more.agentSteps()),
                sofar.toolCalls() + count(more.toolCalls()));
    }

    private static long count(Long reported) {
        return reported == null ? 0 : reported;
    }

    private record DeletionRound(boolean complete, UserMemoryDeletion deletion) {}

    private record UserMemoryDeletionResponse(String userId, String status, CountsResponse deleted) {}

    private record CountsResponse(
            Long conversations,
            Long messages,
            Long entities,
            Long relationships,
            Long aliases,
            Long observations,
            Long reflections,
            Long reasoningTraces,
            Long agentSteps,
            Long toolCalls) {}
}
