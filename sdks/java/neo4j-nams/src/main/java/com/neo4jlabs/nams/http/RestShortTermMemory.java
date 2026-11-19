package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.RestCalls.instant;
import static com.neo4jlabs.nams.http.RestCalls.nullToEmpty;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ConversationContext;
import com.neo4jlabs.nams.conversation.ConversationHistory;
import com.neo4jlabs.nams.conversation.ConversationPage;
import com.neo4jlabs.nams.conversation.ConversationPurge;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ExtractionState;
import com.neo4jlabs.nams.conversation.ExtractionStatus;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageExtractionStatus;
import com.neo4jlabs.nams.conversation.MessageRole;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.conversation.Observation;
import com.neo4jlabs.nams.conversation.PurgeCounts;
import com.neo4jlabs.nams.conversation.Reflection;
import com.neo4jlabs.nams.conversation.SessionInfo;
import com.neo4jlabs.nams.conversation.ShortTermMemory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Short-term memory over the hosted REST API. */
final class RestShortTermMemory implements ShortTermMemory {
    /** The largest page that the conversation and message routes accept. */
    private static final int MAX_LIMIT = 200;
    /** The service's page of Messages when no limit is sent. */
    private static final int DEFAULT_MESSAGE_LIMIT = 50;

    private final MemoryClient client;
    private final RestCalls rest;

    RestShortTermMemory(MemoryClient client, RestCalls rest) {
        this.client = client;
        this.rest = rest;
    }

    @Override
    public CompletableFuture<Conversation> createConversation(CreateConversation request) {
        var body = new CreateConversationRequest(
                request.userId(), request.metadata().isEmpty() ? null : request.metadata());
        return rest.post(
                "createConversation", "/conversations", Map.of(), body, ConversationResponse.class, this::conversation);
    }

    @Override
    public CompletableFuture<ConversationPage> listConversations(ListConversations request) {
        var calls = new CancelForwarding();
        return calls.of(calls.track(listPage("listConversations", request.limit(), request.userId(), request.cursor()))
                .thenApply(page -> new ConversationPage(
                        page.conversations().stream().map(this::conversation).toList(), page.nextCursor())));
    }

    @Override
    public CompletableFuture<List<SessionInfo>> listSessions(int limit) {
        var calls = new CancelForwarding();
        return calls.of(calls.track(listPage("listSessions", limit, null, null))
                .thenApply(page -> page.conversations().stream()
                        .map(conversation -> new SessionInfo(
                                conversation.id(),
                                conversation.messageCount() == null ? 0 : conversation.messageCount(),
                                instant(conversation.createdAt()),
                                instant(conversation.updatedAt())))
                        .toList()));
    }

    private CompletableFuture<ConversationsResponse> listPage(
            String operation, int limit, String userId, String cursor) {
        var path = new StringBuilder("/conversations?limit={limit}");
        var variables = new HashMap<String, Object>();
        variables.put("limit", limit);
        if (userId != null) {
            path.append("&userId={userId}");
            variables.put("userId", userId);
        }
        if (cursor != null) {
            path.append("&cursor={cursor}");
            variables.put("cursor", cursor);
        }
        return rest.get(operation, path.toString(), variables, ConversationsResponse.class, response -> {
            Objects.requireNonNull(response.conversations(), "conversations array is required");
            return response;
        });
    }

    @Override
    public CompletableFuture<Conversation> getConversationMetadata(UUID conversationId) {
        return rest.get(
                "getConversationMetadata",
                "/conversations/{conversationId}",
                Map.of("conversationId", conversationId),
                ConversationResponse.class,
                this::conversation);
    }

    @Override
    public CompletableFuture<Void> deleteConversation(UUID conversationId) {
        return rest.delete(
                "deleteConversation",
                "/conversations/{conversationId}",
                Map.of("conversationId", conversationId),
                null,
                ignored -> null);
    }

    @Override
    public CompletableFuture<PurgeCounts> deleteConversation(UUID conversationId, ConversationPurge purge) {
        Objects.requireNonNull(purge, "purge");
        return rest.delete(
                "deleteConversation",
                "/conversations/{conversationId}?purge={purge}",
                Map.of("conversationId", conversationId, "purge", purge.wireValue()),
                DeleteConversationResponse.class,
                response -> Objects.requireNonNull(response.purged(), "purged is required"));
    }

    @Override
    public CompletableFuture<Void> clearSession(UUID sessionId) {
        return rest.delete(
                "clearSession",
                "/conversations/{conversationId}",
                Map.of("conversationId", sessionId),
                null,
                ignored -> null);
    }

    @Override
    public CompletableFuture<List<Message>> searchMessages(MessageSearch search) {
        // The Conversation's route takes no user; the workspace route takes a Conversation and a user.
        var acrossConversations = search.sessionId() == null || search.userId() != null;
        var body = acrossConversations
                ? new SearchMessagesRequest(search.query(), search.limit(), search.sessionId(), search.userId())
                : new SearchMessagesRequest(search.query(), search.limit(), null, null);
        var path = acrossConversations ? "/messages/search" : "/conversations/{conversationId}/search";
        Map<String, Object> variables = acrossConversations ? Map.of() : Map.of("conversationId", search.sessionId());
        return rest.post(
                "searchMessages",
                path,
                variables,
                body,
                SearchMessagesResponse.class,
                response -> ScoredMessage.atOrAbove(search.threshold(), nullToEmpty(response.messages())));
    }

    @Override
    public CompletableFuture<Boolean> deleteMessage(UUID messageId) {
        return rest.notSupported("deleteMessage");
    }

    @Override
    public CompletableFuture<Message> addMessage(UUID sessionId, NewMessage message) {
        return rest.post(
                "addMessage",
                "/conversations/{conversationId}/messages",
                Map.of("conversationId", sessionId),
                new AddMessageRequest(message),
                Message.class,
                response -> response);
    }

    @Override
    public CompletableFuture<List<Message>> bulkAddMessages(UUID conversationId, List<NewMessage> messages) {
        var snapshot = RestShortTermMemory.bulk(messages).stream()
                .map(AddMessageRequest::new)
                .toList();
        return rest.post(
                "bulkAddMessages",
                "/conversations/{conversationId}/messages/bulk",
                Map.of("conversationId", conversationId),
                new AddMessagesRequest(snapshot),
                MessagesResponse.class,
                response -> List.copyOf(nullToEmpty(response.messages())));
    }

    @Override
    public CompletableFuture<ConversationHistory> getConversation(UUID sessionId) {
        return readHistory(
                sessionId,
                "/conversations/{conversationId}/messages",
                Map.of("conversationId", sessionId),
                DEFAULT_MESSAGE_LIMIT);
    }

    @Override
    public CompletableFuture<ConversationHistory> getConversation(UUID sessionId, int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and 200");
        }
        return readHistory(
                sessionId,
                "/conversations/{conversationId}/messages?limit={limit}",
                Map.of("conversationId", sessionId, "limit", limit),
                limit);
    }

    /**
     * The service lists the newest Messages first; the history is oldest first. A page
     * as long as the limit may have older Messages behind it.
     */
    private CompletableFuture<ConversationHistory> readHistory(
            UUID sessionId, String path, Map<String, Object> variables, int limit) {
        return rest.get("getConversation", path, variables, MessagesResponse.class, response -> {
            var messages = new ArrayList<>(Objects.requireNonNull(response.messages(), "messages array is required"));
            Collections.reverse(messages);
            return new ConversationHistory(
                    new Conversation(client, sessionId, null), messages, messages.size() >= limit);
        });
    }

    @Override
    public CompletableFuture<List<Observation>> getObservations(UUID conversationId) {
        return rest.get(
                "getObservations",
                "/conversations/{conversationId}/observations",
                Map.of("conversationId", conversationId),
                ObservationsResponse.class,
                response -> List.copyOf(nullToEmpty(response.observations())));
    }

    @Override
    public CompletableFuture<List<Observation>> getObservations(UUID conversationId, int limit) {
        return rest.get(
                "getObservations",
                "/conversations/{conversationId}/observations?limit={limit}",
                Map.of("conversationId", conversationId, "limit", limit),
                ObservationsResponse.class,
                response -> List.copyOf(nullToEmpty(response.observations())));
    }

    @Override
    public CompletableFuture<List<Reflection>> getReflections(UUID conversationId) {
        return rest.get(
                "getReflections",
                "/conversations/{conversationId}/reflections",
                Map.of("conversationId", conversationId),
                ReflectionsResponse.class,
                response -> List.copyOf(nullToEmpty(response.reflections())));
    }

    /** Copies a bulk write's messages, which must number at most 100 and none of them null. */
    static List<NewMessage> bulk(List<NewMessage> messages) {
        var snapshot = List.copyOf(messages);
        if (snapshot.size() > 100) {
            throw new IllegalArgumentException("bulkAddMessages accepts at most 100 messages");
        }
        return snapshot;
    }

    @Override
    public CompletableFuture<ConversationContext> getContext(UUID conversationId) {
        return rest.get(
                "getContext",
                "/conversations/{conversationId}/context",
                Map.of("conversationId", conversationId),
                ConversationContext.class,
                response -> response);
    }

    @Override
    public CompletableFuture<ExtractionStatus> getExtractionStatus(UUID conversationId) {
        return rest.get(
                "getExtractionStatus",
                "/conversations/{conversationId}/extraction-status",
                Map.of("conversationId", conversationId),
                ExtractionStatusResponse.class,
                response -> new ExtractionStatus(
                        Objects.requireNonNull(response.messages(), "messages array is required").stream()
                                .map(message -> new MessageExtractionStatus(
                                        message.id(),
                                        message.role(),
                                        ExtractionState.fromWireValue(message.status()),
                                        instant(message.lastRunAt()),
                                        message.attempts() == null ? 0 : message.attempts(),
                                        message.error()))
                                .toList(),
                        response.summary()));
    }

    private Conversation conversation(ConversationResponse response) {
        return new Conversation(
                client,
                response.id(),
                response.userId(),
                response.metadata(),
                instant(response.createdAt()),
                instant(response.updatedAt()),
                response.title(),
                response.firstMessageSnippet(),
                response.messageCount());
    }

    private record CreateConversationRequest(String userId, Map<String, String> metadata) {}

    private record ConversationResponse(
            UUID id,
            String userId,
            Map<String, String> metadata,
            String createdAt,
            String updatedAt,
            String title,
            String firstMessageSnippet,
            Long messageCount) {}

    /** A page of Conversations as the service sends it; operation logging counts its Conversations. */
    record ConversationsResponse(
            List<ConversationResponse> conversations,
            @JsonProperty("next_cursor") String nextCursor) {}

    private record MessagesResponse(List<Message> messages) {}

    private record AddMessageRequest(MessageRole role, String content, Map<String, String> metadata) {
        AddMessageRequest(NewMessage message) {
            this(message.role(), message.content(), message.metadata().isEmpty() ? null : message.metadata());
        }
    }

    private record AddMessagesRequest(List<AddMessageRequest> messages) {}

    private record ObservationsResponse(List<Observation> observations) {}

    private record DeleteConversationResponse(PurgeCounts purged) {}

    private record ExtractionStatusResponse(List<MessageExtractionResponse> messages, Map<String, Long> summary) {}

    private record MessageExtractionResponse(
            UUID id, MessageRole role, String status, String lastRunAt, Long attempts, String error) {}

    private record ReflectionsResponse(List<Reflection> reflections) {}

    private record SearchMessagesRequest(String query, int limit, UUID conversationId, String userId) {}

    private record SearchMessagesResponse(List<ScoredMessage> messages) {}
}
