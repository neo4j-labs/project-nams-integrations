package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.BridgeCalls.instant;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.*;
import java.util.Arrays;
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
    public CompletableFuture<List<Conversation>> listConversations(ListConversations request) {
        return bridge.call(
                "listConversations",
                "list_conversations",
                () -> new ListConversationsRequest(request.limit(), request.userId()),
                ConversationResponse[].class,
                response -> Arrays.stream(response).map(this::conversation).toList());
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
                                UUID.fromString(Objects.requireNonNull(session.session_id(), "session_id is required")),
                                session.message_count() == null ? 0 : session.message_count(),
                                instant(session.created_at()),
                                instant(session.updated_at())))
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
    public CompletableFuture<Void> clearSession(UUID sessionId) {
        return bridge.call("clearSession", "clear_session", () -> new ClearSession(sessionId), null, ignored -> null);
    }

    @Override
    public CompletableFuture<List<Message>> searchMessages(MessageSearch search) {
        return bridge.call(
                "searchMessages",
                "search_messages",
                () -> new SearchMessages(search.query(), search.sessionId(), search.limit(), search.threshold()),
                ScoredMessage[].class,
                response -> ScoredMessage.atOrAbove(search.threshold(), Arrays.asList(response)));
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
                Message.class,
                response -> response);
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
                Message[].class,
                List::of);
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
                        response.reflections(), response.observations(), response.recent_messages()));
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
                                request.session_id(),
                                null,
                                null,
                                instant(response.created_at()),
                                instant(response.updated_at()),
                                response.title(),
                                null,
                                null),
                        Objects.requireNonNull(response.messages(), "messages array is required")));
    }

    private Conversation conversation(ConversationResponse response) {
        return conversation(response, null);
    }

    /**
     * A bridge Conversation's UUID is its session ID; one without a session ID is
     * identified by its ID, and one with neither by {@code requested}.
     */
    private Conversation conversation(ConversationResponse response, UUID requested) {
        var id = response.session_id() != null ? response.session_id() : response.id();
        if (id == null && requested != null) id = requested.toString();
        return new Conversation(
                client,
                UUID.fromString(Objects.requireNonNull(id, "session_id is required")),
                response.user_id(),
                response.metadata(),
                instant(response.created_at()),
                instant(response.updated_at()),
                response.title(),
                null,
                response.message_count());
    }

    private record AddMessage(UUID session_id, MessageRole role, String content, Map<String, String> metadata) {}

    private record GetConversation(UUID session_id, Integer limit) {}

    private record ConversationResponse(
            String id,
            String session_id,
            List<Message> messages,
            String title,
            String created_at,
            String updated_at,
            String user_id,
            Map<String, String> metadata,
            Long message_count) {}

    private record ListSessions(int limit) {}

    private record SessionResponse(String session_id, Long message_count, String created_at, String updated_at) {}

    private record ListConversationsRequest(int limit, String userId) {}

    private record ClearSession(UUID session_id) {}

    private record ConversationRequest(UUID conversation_id) {}

    private record CreateConversationRequest(String user_id, Map<String, String> metadata) {}

    private record BulkMessage(MessageRole role, String content, Map<String, String> metadata) {}

    private record BulkAddMessages(UUID conversation_id, List<BulkMessage> messages) {}

    private record GetObservations(UUID conversation_id, Integer limit) {}

    private record ContextResponse(
            List<Reflection> reflections, List<Observation> observations, List<Message> recent_messages) {}

    private record SearchMessages(String query, UUID session_id, int limit, Double threshold) {}

    private record DeleteMessage(UUID message_id) {}

    private record Deleted(Boolean deleted) {}
}
