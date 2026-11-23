package com.neo4jlabs.nams;

import com.neo4jlabs.nams.auth.AuthClient;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ShortTermMemory;
import com.neo4jlabs.nams.entity.LongTermMemory;
import com.neo4jlabs.nams.exception.ConflictException;
import com.neo4jlabs.nams.exception.MemoryClientException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.MissingJsonCodecException;
import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.exception.ResponseDecodingException;
import com.neo4jlabs.nams.http.BridgeMemoryClient;
import com.neo4jlabs.nams.http.HttpMemoryClient;
import com.neo4jlabs.nams.ontology.OntologyClient;
import com.neo4jlabs.nams.query.QueryConsole;
import com.neo4jlabs.nams.reasoning.AgentStep;
import com.neo4jlabs.nams.reasoning.ReasoningMemory;
import com.neo4jlabs.nams.review.ReviewsClient;
import com.neo4jlabs.nams.skill.SkillsClient;
import com.neo4jlabs.nams.user.UserMemoryDeletion;
import com.neo4jlabs.nams.workspace.WorkspaceClient;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Provides asynchronous operations on agent memory, grouped as in the other SDKs:
 * {@link #shortTerm()} for Conversations and Messages, {@link #longTerm()} for
 * Entities, relationships, preferences, and facts, {@link #reasoning()} for traces,
 * Agent Steps, and Tool Calls, {@link #query()} for the Cypher console,
 * {@link #auth()} for API keys, {@link #reviews()} for the entity-resolution review queue, {@link #skills()} for
 * Skills, and {@link #workspace()} for workspace administration. The client itself
 * connects, closes, clears all data, and deletes a user's memory.
 *
 * <p>Implementations return domain values and live handles. Every returned
 * {@link Conversation} and {@link AgentStep}, including steps inside
 * traces and explanations, is bound to the client that produced it.
 * Handle operations use that client and the handle's stored identity.
 *
 * <p>Returned collections are immutable snapshots that preserve service
 * order. A live handle's detail fields describe the response that created
 * it; fetch the handle again to observe later changes to those fields.
 * Successful writes do not establish that extraction or enrichment is ready.
 *
 * <p>Remote failures complete the returned future exceptionally. Local
 * validation can throw before a future is returned, as documented by each
 * method. Implementations must preserve the documented validation timing,
 * result ordering, snapshot semantics, and client-owned failure contract.
 * The HTTP adapters use {@link MemoryServiceException} for a
 * non-success HTTP response, {@link ResponseDecodingException} for an
 * invalid success payload, and {@link MemoryClientException} for encoding
 * or transport failures.
 *
 * <p>Over REST, a 400, 401, 403, 409, 422, 424, 429 or 503 fails with its own
 * {@link MemoryServiceException} subclass, such as {@link ConflictException}.
 * The REST client sends a request again after the service refused it before
 * acting, with a {@code Retry-After} it is willing to wait for, and sends a GET
 * or DELETE again after its exchange failed with an I/O error or timeout; it
 * never sends a POST again after a failed exchange, since the write may have
 * been applied. {@link MemoryClientConfiguration#maxRetries()} bounds this.
 * Cancelling an operation's future stops any further attempt but does not
 * confirm transport cancellation. The {@code await} helpers bound the
 * caller's wait without cancelling or completing the supplied future.
 *
 * <p>The configured {@link TransportMode} selects the wire protocol: the hosted
 * REST API, or the TCK bridge protocol that conformance servers speak. On the
 * bridge, every operation posts its Bridge Method, and a Conversation's UUID is the
 * bridge session ID. On REST, an operation that the hosted API has no route for
 * completes exceptionally with {@link NotSupportedException} without sending a
 * request, as in the TypeScript client. {@link #deleteUserMemory(String)} has no
 * Bridge Method and fails the same way on the bridge.
 *
 * <p>The REST API requires a Workspace API key bound to the target workspace;
 * the bridge needs no key. Admin keys with an explicitly supplied workspace ID are not yet supported.
 *
 * <p>The static {@code create} methods use the configured HTTP client,
 * or a new default JDK HTTP client when none is configured.
 * Another adapter can implement this interface and its namespaces and bind
 * the same live handle classes to itself.
 */
public interface MemoryClient {
    /**
     * Waits for a supplied future using NAMS_AWAIT_TIMEOUT_SECONDS, or 300 seconds.
     * The environment default is resolved once on first use. Missing or invalid
     * configuration logs its fallback through System.Logger.
     *
     * @param future the operation to await; may already have started
     * @param <T> the result type
     * @return the result, including null for successful void operations
     * @throws NullPointerException if future is null
     * @throws MemoryClientException on timeout, interruption, or a checked failure
     * @throws java.util.concurrent.CancellationException if the operation was cancelled
     * @see #await(CompletableFuture, Duration)
     */
    static <T> T await(CompletableFuture<T> future) {
        return AwaitSupport.await(future);
    }

    /**
     * Waits interruptibly for a supplied future with an explicit timeout.
     * This overload bypasses environment configuration and default-timeout logging.
     * Waiting starts here, rather than when the operation started. Timeout and
     * interruption leave the future running; interruption restores the thread's flag.
     * Async wrappers are removed, preserving client exceptions, other runtime
     * exceptions, and errors. Checked failures become MemoryClientException causes.
     *
     * @param future the operation to await; may already have started
     * @param timeout a positive duration representable as a long number of nanoseconds
     * @param <T> the result type
     * @return the result, including null for successful void operations
     * @throws NullPointerException if future is null
     * @throws IllegalArgumentException if timeout is null, nonpositive, or too large
     * @throws MemoryClientException on timeout, interruption, or a checked failure
     * @throws java.util.concurrent.CancellationException if the operation was cancelled
     */
    static <T> T await(CompletableFuture<T> future, Duration timeout) {
        return AwaitSupport.await(future, timeout);
    }

    /**
     * Constructs a client with environment settings and a new default JDK HTTP client.
     * Equivalent to create(MemoryClientConfiguration.builder().build()).
     * MEMORY_API_KEY is required for a REST endpoint and optional for a bridge endpoint.
     * MEMORY_ENDPOINT defaults to
     * https://memory.neo4jlabs.com/v1 when absent or blank.
     * Construction logs the base URL and makes no remote request.
     *
     * @return a client using the resolved environment settings
     * @throws IllegalArgumentException if environment settings are invalid
     * @throws MissingJsonCodecException if neither Jackson 3 nor Jackson 2 is usable
     * @see MemoryClientConfiguration.Builder#build()
     */
    static MemoryClient create() {
        return create(MemoryClientConfiguration.builder().build());
    }

    /**
     * Constructs a client from validated configuration using the configured HTTP
     * client or transport, or the default JDK HTTP client when none is configured.
     * The configuration's transport mode selects the REST or bridge client.
     * Logs the base URL without checking remote reachability or authentication.
     *
     * @param configuration immutable settings produced by the configuration builder
     * @return a client using the supplied settings
     * @throws NullPointerException if configuration is null
     * @throws MissingJsonCodecException if neither Jackson 3 nor Jackson 2 is usable
     */
    static MemoryClient create(MemoryClientConfiguration configuration) {
        Objects.requireNonNull(configuration, "configuration");
        return configuration.transportMode() == TransportMode.BRIDGE
                ? BridgeMemoryClient.create(configuration)
                : HttpMemoryClient.create(configuration);
    }

    /** Short-term memory: Conversations and their Messages. */
    ShortTermMemory shortTerm();

    /** Long-term memory: Entities, relationships, preferences, and facts. */
    LongTermMemory longTerm();

    /** Reasoning memory: traces, Agent Steps, Tool Calls, and provenance. */
    ReasoningMemory reasoning();

    /** The read-only Cypher console. */
    QueryConsole query();

    /** API-key management and token refresh. */
    AuthClient auth();

    /** The Ontologies that extraction validates against; hosted-only. */
    OntologyClient ontology();

    /** The entity-resolution review queue; hosted-only. */
    ReviewsClient reviews();

    /** The Skills distilled from the workspace's memory. */
    SkillsClient skills();

    /** Workspace administration: workspaces, their members and invitations, database, and settings. */
    WorkspaceClient workspace();

    /**
     * Checks that the endpoint answers and accepts the configured key. REST reads one
     * Conversation and fails with {@link MemoryServiceException} on HTTP 401, 403, or a
     * 5xx status; the bridge posts {@code setup} and fails only on HTTP 401 or 403, as
     * the other SDKs do. Operations need no prior call.
     *
     * @return a future that completes with null when the endpoint answers
     */
    CompletableFuture<Void> connect();

    /**
     * Completes at once. The client holds no connection: the application owns the HTTP
     * client and its executor.
     *
     * @return a completed future
     */
    CompletableFuture<Void> close();

    /**
     * Deletes all memory of the whole workspace, for every user: Conversations and their Messages, traces, Agent
     * Steps and Tool Calls, Entities with their aliases, relationships and feedback, and skills. The ontology,
     * settings, members and API keys stay. The service requires the {@code memory:write} and {@code entities:write}
     * scopes. The service deletes in batches and answers incomplete when it runs out of time, so on REST the call is
     * sent again until the service answers deleted. Each round can take up to about a minute, so an HTTP client whose
     * request timeout is below 60 seconds can fail it.
     *
     * @return a future that completes with null when the memory is deleted
     */
    CompletableFuture<Void> clearAllData();

    /**
     * Deletes the identified user's User Memory. Shared Entities and other users' memory stay. The service requires
     * the {@code memory:write} and {@code entities:write} scopes. The service deletes in batches and answers
     * incomplete when it runs out of time, so on REST the call is sent again until the service answers deleted, and
     * the result adds up what each call deleted. Each round can take up to about a minute, so an HTTP client whose
     * request timeout is below 60 seconds can fail it. A cancel of the future cancels the call in flight and sends no
     * further call.
     *
     * @param userId the user whose User Memory is deleted
     * @return a future containing the user ID and the counts of what was deleted
     * @throws NullPointerException if userId is null, with message {@code userId};
     *         thrown before this method returns a future
     * @throws IllegalArgumentException if userId is blank, with message
     *         {@code userId must not be blank}; thrown before this method returns a future
     */
    CompletableFuture<UserMemoryDeletion> deleteUserMemory(String userId);
}
