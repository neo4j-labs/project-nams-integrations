package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.BridgeCalls.instant;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ConversationContext;
import com.neo4jlabs.nams.conversation.ConversationHistory;
import com.neo4jlabs.nams.conversation.ConversationPage;
import com.neo4jlabs.nams.conversation.ConversationPurge;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ExtractionStatus;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageRole;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.conversation.Observation;
import com.neo4jlabs.nams.conversation.PurgeCounts;
import com.neo4jlabs.nams.conversation.Reflection;
import com.neo4jlabs.nams.conversation.SessionInfo;
import com.neo4jlabs.nams.conversation.ShortTermMemory;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Short-term memory over the TCK bridge protocol. */
final class BridgeShortTermMemory implements ShortTermMemory {
    private final MemoryClient client;
    private final BridgeCalls bridge;

    BridgeShortTermMemory(MemoryClient client, BridgeCalls bridge) {
        this.client = client;
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<Conversation> createConversation(CreateConversation request) {
        return bridge.call(
                "createConversation",
                "create_conversation",
                () -> new CreateConversationRequest(
                        request.userId(), request.metadata().isEmpty() ? null : request.metadata()),
                ConversationResponse.class,
                response -> conversation(response, null));
    }

    @Override
    public CompletableFuture<ConversationPage> listConversations(ListConversations request) {
        if (request.userId() != null) {
            return bridge.notSupported("listConversations", UserScope.notSupportedOnTheBridge("listConversations"));
        }
        if (request.cursor() != null) {
            return bridge.restOnlyPart("listConversations", "cursor");
        }
        return bridge.call(
                "listConversations",
                "list_conversations",
                () -> new ListConversationsRequest(request.limit()),
                ConversationResponse[].class,
                response -> new ConversationPage(
                        Arrays.stream(response).map(this::conversation).toList(), null));
    }

    @Override
    public CompletableFuture<List<SessionInfo>> listSessions(int limit) {
        return bridge.call(
                "listSessions",
                "list_sessions",
                () -> new ListSessions(limit),
                SessionResponse[].class,
                response -> Arrays.stream(response)
                        .map(session -> new SessionInfo(
                                UUID.fromString(Objects.requireNonNull(session.sessionId(), "session_id is required")),
                                session.messageCount() == null ? 0 : session.messageCount(),
                                instant(session.createdAt()),
                                instant(session.updatedAt())))
                        .toList());
    }

    @Override
    public CompletableFuture<Conversation> getConversationMetadata(UUID conversationId) {
        return bridge.call(
                "getConversationMetadata",
                "get_conversation_metadata",
                () -> new ConversationRequest(conversationId),
                ConversationResponse.class,
                response -> conversation(response, conversationId));
    }

    @Override
    public CompletableFuture<Void> deleteConversation(UUID conversationId) {
        return bridge.call(
                "deleteConversation", "clear_session", () -> new ClearSession(conversationId), null, ignored -> null);
    }

    @Override
    public CompletableFuture<PurgeCounts> deleteConversation(UUID conversationId, ConversationPurge purge) {
        Objects.requireNonNull(purge, "purge");
        return bridge.notSupported(
                "deleteConversation", "a purge on deleteConversation is not supported by the bridge transport");
    }

    @Override
    public CompletableFuture<Void> clearSession(UUID sessionId) {
        return bridge.call("clearSession", "clear_session", () -> new ClearSession(sessionId), null, ignored -> null);
    }

    @Override
    public CompletableFuture<List<Message>> searchMessages(MessageSearch search) {
        if (search.userId() != null) {
            return bridge.notSupported("searchMessages", UserScope.notSupportedOnTheBridge("searchMessages"));
        }
        return bridge.call(
                "searchMessages",
                "search_messages",
                () -> new SearchMessages(search.query(), search.sessionId(), search.limit(), search.threshold()),
                WireMessage[].class,
                response -> ScoredMessage.atOrAbove(
                        search.threshold(),
                        Arrays.stream(response)
                                .map(message -> new ScoredMessage(
                                        message.id(),
                                        message.role(),
                                        message.content(),
                                        metadata(message.metadata()),
                                        message.score()))
                                .toList()));
    }

    @Override
    public CompletableFuture<Boolean> deleteMessage(UUID messageId) {
        return bridge.call(
                "deleteMessage",
                "delete_message",
                () -> new DeleteMessage(messageId),
                Deleted.class,
                response -> Objects.requireNonNull(response.deleted(), "deleted is required"));
    }

    @Override
    public CompletableFuture<Message> addMessage(UUID sessionId, NewMessage message) {
        return bridge.call(
                "addMessage",
                "add_message",
                () -> new AddMessage(
                        sessionId,
                        message.role(),
                        message.content(),
                        message.metadata().isEmpty() ? null : message.metadata()),
                WireMessage.class,
                this::message);
    }

    @Override
    public CompletableFuture<List<Message>> bulkAddMessages(UUID conversationId, List<NewMessage> messages) {
        var snapshot = RestShortTermMemory.bulk(messages).stream()
                .map(message -> new BulkMessage(
                        message.role(), message.content(), message.metadata().isEmpty() ? null : message.metadata()))
                .toList();
        return bridge.call(
                "bulkAddMessages",
                "bulk_add_messages",
                () -> new BulkAddMessages(conversationId, snapshot),
                WireMessage[].class,
                this::messages);
    }

    @Override
    public CompletableFuture<List<Observation>> getObservations(UUID conversationId) {
        return bridge.call(
                "getObservations",
                "get_observations",
                () -> new GetObservations(conversationId, null),
                Observation[].class,
                List::of);
    }

    @Override
    public CompletableFuture<List<Observation>> getObservations(UUID conversationId, int limit) {
        return bridge.call(
                "getObservations",
                "get_observations",
                () -> new GetObservations(conversationId, limit),
                Observation[].class,
                List::of);
    }

    @Override
    public CompletableFuture<List<Reflection>> getReflections(UUID conversationId) {
        return bridge.call(
                "getReflections",
                "get_reflections",
                () -> new ConversationRequest(conversationId),
                Reflection[].class,
                List::of);
    }

    @Override
    public CompletableFuture<ConversationHistory> getConversation(UUID sessionId) {
        return readHistory(new GetConversation(sessionId, null));
    }

    @Override
    public CompletableFuture<ConversationHistory> getConversation(UUID sessionId, int limit) {
        if (limit < 1 || limit > 200) {
            throw new IllegalArgumentException("limit must be between 1 and 200");
        }
        return readHistory(new GetConversation(sessionId, limit));
    }

    @Override
    public CompletableFuture<ConversationContext> getContext(UUID conversationId) {
        return bridge.call(
                "getContext",
                "get_context",
                () -> new ConversationRequest(conversationId),
                ContextResponse.class,
                response -> new ConversationContext(
                        response.reflections(), response.observations(), messages(response.recentMessages())));
    }

    @Override
    public CompletableFuture<ExtractionStatus> getExtractionStatus(UUID conversationId) {
        return bridge.notSupported("getExtractionStatus");
    }

    private CompletableFuture<ConversationHistory> readHistory(GetConversation request) {
        return bridge.call(
                "getConversation",
                "get_conversation",
                () -> request,
                ConversationResponse.class,
                response -> new ConversationHistory(
                        new Conversation(
                                client,
                                request.sessionId(),
                                null,
                                null,
                                instant(response.createdAt()),
                                instant(response.updatedAt()),
                                response.title(),
                                null,
                                null),
                        messages(Objects.requireNonNull(response.messages(), "messages array is required"))));
    }

    private Conversation conversation(ConversationResponse response) {
        return conversation(response, null);
    }

    /**
     * A bridge Conversation's UUID is its session ID; one without a session ID is
     * identified by its ID, and one with neither by {@code requested}.
     */
    private Conversation conversation(ConversationResponse response, UUID requested) {
        var id = response.sessionId() != null ? response.sessionId() : response.id();
        if (id == null && requested != null) {
            id = requested.toString();
        }
        return new Conversation(
                client,
                UUID.fromString(Objects.requireNonNull(id, "session_id is required")),
                response.userId(),
                metadata(response.metadata()),
                instant(response.createdAt()),
                instant(response.updatedAt()),
                response.title(),
                null,
                response.messageCount());
    }

    private Message message(WireMessage message) {
        return new Message(message.id(), message.role(), message.content(), metadata(message.metadata()));
    }

    private List<Message> messages(WireMessage[] messages) {
        return messages(Arrays.asList(messages));
    }

    private List<Message> messages(List<WireMessage> messages) {
        return messages == null ? null : messages.stream().map(this::message).toList();
    }

    /**
     * Reads a value that is not a string as its JSON text: the client's metadata is string-only, as NAMS stores it, but
     * the TCK reference bridge adds a search's similarity as a number.
     */
    private Map<String, String> metadata(Map<String, Object> metadata) {
        if (metadata == null) {
            return null;
        }
        var strings = new LinkedHashMap<String, String>();
        metadata.forEach((key, value) -> strings.put(key, value instanceof String text ? text : bridge.text(value)));
        return strings;
    }

    private record WireMessage(UUID id, MessageRole role, String content, Map<String, Object> metadata, Double score) {}

    private record AddMessage(
            @JsonProperty("session_id") UUID sessionId,
            MessageRole role,
            String content,
            Map<String, String> metadata) {}

    private record GetConversation(
            @JsonProperty("session_id") UUID sessionId, Integer limit) {}

    private record ConversationResponse(
            String id,
            @JsonProperty("session_id") String sessionId,
            List<WireMessage> messages,
            String title,
            @JsonProperty("created_at") String createdAt,
            @JsonProperty("updated_at") String updatedAt,
            @JsonProperty("user_id") String userId,
            Map<String, Object> metadata,
            @JsonProperty("message_count") Long messageCount) {}

    private record ListSessions(int limit) {}

    private record SessionResponse(
            @JsonProperty("session_id") String sessionId,
            @JsonProperty("message_count") Long messageCount,
            @JsonProperty("created_at") String createdAt,
            @JsonProperty("updated_at") String updatedAt) {}

    private record ListConversationsRequest(int limit) {}

    private record ClearSession(@JsonProperty("session_id") UUID sessionId) {}

    private record ConversationRequest(
            @JsonProperty("conversation_id") UUID conversationId) {}

    private record CreateConversationRequest(
            @JsonProperty("user_id") String userId, Map<String, String> metadata) {}

    private record BulkMessage(MessageRole role, String content, Map<String, String> metadata) {}

    private record BulkAddMessages(
            @JsonProperty("conversation_id") UUID conversationId, List<BulkMessage> messages) {}

    private record GetObservations(
            @JsonProperty("conversation_id") UUID conversationId, Integer limit) {}

    private record ContextResponse(
            List<Reflection> reflections,
            List<Observation> observations,
            @JsonProperty("recent_messages") List<WireMessage> recentMessages) {}

    private record SearchMessages(
            String query, @JsonProperty("session_id") UUID sessionId, int limit, Double threshold) {}

    private record DeleteMessage(@JsonProperty("message_id") UUID messageId) {}

    private record Deleted(Boolean deleted) {}
}
