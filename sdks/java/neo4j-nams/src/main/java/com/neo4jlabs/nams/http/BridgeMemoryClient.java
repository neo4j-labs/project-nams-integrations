package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.conversation.*;
import com.neo4jlabs.nams.entity.Entity;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.reasoning.*;
import com.neo4jlabs.nams.user.UserMemoryDeletion;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Memory operations over the TCK bridge protocol: each operation is one
 * {@code POST {baseUrl}/{snake_case_method}} with a snake_case JSON body.
 * Internal implementation and not part of the {@link HttpTransport} SPI; use
 * MemoryClient factories.
 *
 * <p>A Conversation's UUID is the bridge {@code session_id}, so a Conversation
 * exists once a message is added to it. Operations without a bridge method fail
 * with {@link NotSupportedException} before any request.
 */
public final class BridgeMemoryClient implements MemoryClient {
    private final URI endpoint;
    private final String apiKey;
    private final JsonCodec jsonCodec;
    private final JsonExchange exchange;
    private final ClientLogging logging;

    BridgeMemoryClient(URI endpoint, String apiKey, HttpTransport transport, JsonCodec jsonCodec,
            ClientLogging logging) {
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.jsonCodec = jsonCodec;
        this.exchange = new JsonExchange(transport, jsonCodec);
        this.logging = logging;
        logging.initialized(endpoint, transport.name(), jsonCodec.name());
    }

    public static MemoryClient create(MemoryClientConfiguration configuration) {
        return new BridgeMemoryClient(configuration.baseUrl(), configuration.apiKey(),
                configuration.httpTransport(), JsonCodecs.select(), new ClientLogging());
    }

    @Override
    public CompletableFuture<Conversation> createConversation(CreateConversation request) {
        return notSupported("createConversation");
    }

    @Override
    public CompletableFuture<List<Conversation>> listConversations(ListConversations request) {
        if (request.getUserId().isPresent()) {
            return notSupported("listConversations",
                    "listConversations cannot filter by user on the bridge transport");
        }
        return call("listConversations", "list_sessions", () -> new ListSessions(request.limit()),
                SessionInfo[].class, response -> Arrays.stream(response).map(this::conversation).toList());
    }

    @Override
    public CompletableFuture<Conversation> getConversation(UUID conversationId) {
        return call("getConversation", "get_conversation", () -> new GetConversation(conversationId, null),
                ConversationResponse.class, response -> new Conversation(this, conversationId, null, null,
                        instant(response.created_at()), instant(response.updated_at()), response.title(),
                        null, null));
    }

    @Override
    public CompletableFuture<List<Entity>> searchEntities(EntitySearch search) {
        if (search.type() != null) {
            return notSupported("searchEntities", "searchEntities cannot filter by type on the bridge transport");
        }
        return call("searchEntities", "search_entities", () -> new SearchEntities(search.query(), search.limit()),
                Entity[].class, response -> Arrays.stream(response)
                        .map(entity -> Objects.requireNonNull(entity, "entity"))
                        .toList());
    }

    @Override
    public CompletableFuture<Message> addMessage(UUID conversationId, NewMessage message) {
        return call("addMessage", "add_message", () -> new AddMessage(conversationId, message.role(),
                        message.content(), message.metadata().isEmpty() ? null : message.metadata()),
                Message.class, response -> response);
    }

    @Override
    public CompletableFuture<List<Message>> addMessages(UUID conversationId, List<NewMessage> messages) {
        messages.forEach(Objects::requireNonNull);
        return notSupported("addMessages");
    }

    /** Reads the bridge's insertion-ordered messages and returns them newest first. */
    @Override
    public CompletableFuture<List<Message>> messages(UUID conversationId) {
        return readMessages(new GetConversation(conversationId, null));
    }

    /**
     * Reads the bridge's insertion-ordered messages and returns them newest
     * first. The bridge chooses which messages the limit keeps; the TCK
     * reference bridge keeps the oldest.
     */
    @Override
    public CompletableFuture<List<Message>> messages(UUID conversationId, int limit) {
        if (limit < 1 || limit > 200) {
            throw new IllegalArgumentException("limit must be between 1 and 200");
        }
        return readMessages(new GetConversation(conversationId, limit));
    }

    @Override
    public CompletableFuture<ConversationContext> context(UUID conversationId) {
        return notSupported("context");
    }

    @Override
    public CompletableFuture<ReasoningStep> recordStep(UUID conversationId, NewReasoningStep step) {
        return notSupported("recordStep");
    }

    /**
     * Sends the input as the bridge's {@code arguments}, which must be a JSON
     * object, and the output as its {@code result}, which must be JSON.
     */
    @Override
    public CompletableFuture<ToolCall> recordToolCall(UUID stepId, NewToolCall call) {
        return call("recordToolCall", "record_tool_call", () -> new RecordToolCall(stepId, call.toolName(),
                        arguments(call.input()), call.output() == null ? null : json(call.output()),
                        call.status(), call.duration() == null ? null : call.duration().toMillis()),
                ToolCallResponse.class, response -> new ToolCall(response.id(), stepId, response.tool_name(),
                        text(response.arguments()), response.result() == null ? null : text(response.result()),
                        response.status(),
                        response.duration_ms() == null ? null : Duration.ofMillis(response.duration_ms()),
                        null));
    }

    @Override
    public CompletableFuture<ReasoningTrace> trace(UUID conversationId) {
        return notSupported("trace");
    }

    @Override
    public CompletableFuture<ReasoningStepExplanation> explainReasoningStep(UUID stepId) {
        return notSupported("explainReasoningStep");
    }

    @Override
    public CompletableFuture<UserMemoryDeletion> deleteUserMemory(String userId) {
        Objects.requireNonNull(userId, "userId");
        if (userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        return notSupported("deleteUserMemory");
    }

    @Override
    public CompletableFuture<Void> deleteConversation(UUID conversationId) {
        return call("deleteConversation", "clear_session", () -> new ClearSession(conversationId), null,
                ignored -> null);
    }

    private CompletableFuture<List<Message>> readMessages(GetConversation request) {
        return call("messages", "get_conversation", () -> request, ConversationResponse.class, response -> {
            var messages = new ArrayList<>(Objects.requireNonNull(response.messages(), "messages array is required"));
            Collections.reverse(messages);
            return List.copyOf(messages);
        });
    }

    private Conversation conversation(SessionInfo session) {
        var id = UUID.fromString(Objects.requireNonNull(session.session_id(), "session_id is required"));
        return new Conversation(this, id, null, null, instant(session.created_at()),
                instant(session.updated_at()), null, null, session.message_count());
    }

    private Object arguments(String input) {
        var arguments = json(input);
        if (!(arguments instanceof Map)) {
            throw new IllegalArgumentException("the bridge needs tool call input that is a JSON object");
        }
        return arguments;
    }

    private Object json(String text) {
        return jsonCodec.decode(text.getBytes(UTF_8), Object.class);
    }

    private String text(Object json) {
        return new String(jsonCodec.encode(json), UTF_8);
    }

    private <W, T> CompletableFuture<T> call(String operation, String method, Supplier<?> wireRequest,
            Class<W> wireType, Function<W, T> transform) {
        return logging.call(operation, log -> exchange.post(operation,
                endpoint.toString().replaceAll("/+$", "") + "/" + method, Map.of(), headers(), wireRequest,
                wireType, transform, log));
    }

    private Map<String, String> headers() {
        var headers = new LinkedHashMap<String, String>();
        if (apiKey != null) headers.put("Authorization", "Bearer " + apiKey);
        headers.put("Accept", "application/json");
        headers.put("Content-Type", "application/json");
        return headers;
    }

    private <T> CompletableFuture<T> notSupported(String operation) {
        return notSupported(operation, operation + " is not supported by the bridge transport");
    }

    private <T> CompletableFuture<T> notSupported(String operation, String message) {
        return logging.call(operation, log -> CompletableFuture.failedFuture(
                new NotSupportedException(operation, message)));
    }

    /** Parses an ISO 8601 date-time; one without an offset is read as UTC. */
    private static Instant instant(String value) {
        if (value == null || value.isBlank()) return null;
        var parsed = DateTimeFormatter.ISO_DATE_TIME.parse(value);
        return parsed.isSupported(ChronoField.OFFSET_SECONDS)
                ? Instant.from(parsed)
                : LocalDateTime.from(parsed).toInstant(ZoneOffset.UTC);
    }

    private record AddMessage(UUID session_id, MessageRole role, String content, Map<String, String> metadata) {}

    private record GetConversation(UUID session_id, Integer limit) {}

    private record ConversationResponse(
            List<Message> messages, String title, String created_at, String updated_at) {}

    private record ListSessions(int limit) {}

    private record SessionInfo(String session_id, Long message_count, String created_at, String updated_at) {}

    private record ClearSession(UUID session_id) {}

    private record SearchEntities(String query, int limit) {}

    private record RecordToolCall(UUID step_id, String tool_name, Object arguments, Object result,
            ToolCallStatus status, Long duration_ms) {}

    private record ToolCallResponse(UUID id, String tool_name, Object arguments, Object result,
            ToolCallStatus status, Long duration_ms) {}
}
