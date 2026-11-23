package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.auth.AuthClient;
import com.neo4jlabs.nams.conversation.ShortTermMemory;
import com.neo4jlabs.nams.entity.LongTermMemory;
import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.ontology.OntologyClient;
import com.neo4jlabs.nams.query.QueryConsole;
import com.neo4jlabs.nams.reasoning.ReasoningMemory;
import com.neo4jlabs.nams.review.ReviewsClient;
import com.neo4jlabs.nams.skill.SkillsClient;
import com.neo4jlabs.nams.user.UserMemoryDeletion;
import com.neo4jlabs.nams.workspace.WorkspaceClient;
import java.net.URI;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Memory operations over the TCK bridge protocol: each operation is one
 * {@code POST {baseUrl}/{snake_case_method}} with a snake_case JSON body.
 * Internal implementation and not part of the {@link HttpTransport} SPI; use
 * MemoryClient factories.
 *
 * <p>A Conversation's UUID is the bridge {@code session_id}, so a Conversation
 * exists once a message is added to it. {@code deleteUserMemory} has no Bridge
 * Method and fails with {@link NotSupportedException} before any request.
 */
public final class BridgeMemoryClient implements MemoryClient {
    private final BridgeCalls bridge;
    private final ShortTermMemory shortTerm;
    private final LongTermMemory longTerm;
    private final ReasoningMemory reasoning;
    private final QueryConsole query;
    private final AuthClient auth;
    private final OntologyClient ontology;
    private final ReviewsClient reviews;
    private final SkillsClient skills;
    private final WorkspaceClient workspace;

    BridgeMemoryClient(
            URI endpoint, String apiKey, HttpTransport transport, JsonCodec jsonCodec, ClientLogging logging) {
        this.bridge = new BridgeCalls(endpoint, apiKey, transport, jsonCodec, logging);
        this.shortTerm = new BridgeShortTermMemory(this, bridge);
        this.longTerm = new BridgeLongTermMemory(bridge);
        this.reasoning = new BridgeReasoningMemory(this, bridge);
        this.query = new BridgeQueryConsole(bridge);
        this.auth = new BridgeAuthClient(bridge);
        this.ontology = new BridgeOntologyClient(bridge);
        this.reviews = new BridgeReviewsClient(bridge);
        this.skills = new BridgeSkillsClient(bridge);
        this.workspace = new BridgeWorkspaceClient(bridge);
        logging.initialized(endpoint, transport.name(), jsonCodec.name());
    }

    /** Creates a bridge client from the configuration. Performs no I/O: the endpoint is only logged. */
    public static MemoryClient create(MemoryClientConfiguration configuration) {
        return new BridgeMemoryClient(
                configuration.baseUrl(),
                configuration.apiKey(),
                configuration.httpTransport(),
                JsonCodecs.select(),
                new ClientLogging());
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
        return bridge.probe("connect", "setup", status -> status == 401 || status == 403);
    }

    @Override
    public CompletableFuture<Void> close() {
        return bridge.noOp("close");
    }

    @Override
    public CompletableFuture<Void> clearAllData() {
        return bridge.call("clearAllData", "clear_all_data", ClearAllData::new, null, ignored -> null);
    }

    private record ClearAllData() {}

    @Override
    public CompletableFuture<UserMemoryDeletion> deleteUserMemory(String userId) {
        Objects.requireNonNull(userId, "userId");
        if (userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        return bridge.notSupported("deleteUserMemory");
    }
}
