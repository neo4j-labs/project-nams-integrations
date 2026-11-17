package com.neo4jlabs.nams.conversation;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.reasoning.AgentStep;
import com.neo4jlabs.nams.reasoning.ConversationTrace;
import com.neo4jlabs.nams.reasoning.NewAgentStep;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * A handle on one remote Conversation, bound to the client that produced it.
 *
 * <p>It carries the identity and the response details supplied when it was built, and
 * delegates each operation to that client. Two handles are equal when their ids are equal.
 */
public final class Conversation {
    private final MemoryClient client;
    private final UUID id;
    private final String userId;
    private final Map<String, String> metadata;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final String title;
    private final String firstMessageSnippet;
    private final Long messageCount;

    /**
     * Binds an existing remote identity and its supplied response details
     * to a client. Construction performs no remote operation and does not
     * verify that the remote identity exists.
     */
    public Conversation(MemoryClient client, UUID id, String userId) {
        this(client, id, userId, null, null, null, null, null, null);
    }

    /**
     * Binds an existing remote identity and its supplied response details
     * to a client. Construction performs no remote operation and does not
     * verify that the remote identity exists.
     */
    public Conversation(
            MemoryClient client,
            UUID id,
            String userId,
            Map<String, String> metadata,
            Instant createdAt,
            Instant updatedAt,
            String title,
            String firstMessageSnippet,
            Long messageCount) {
        this.client = client;
        this.id = id;
        this.userId = normalizeUserId(userId);
        this.metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.title = title;
        this.firstMessageSnippet = firstMessageSnippet;
        this.messageCount = messageCount;
    }

    /** The stable identity of this Conversation. */
    public UUID id() {
        return id;
    }

    /**
     * The user this Conversation is associated with; empty when none was supplied or the
     * supplied value is blank. A supplied value is trimmed.
     */
    public Optional<String> userId() {
        return Optional.ofNullable(userId);
    }

    /** Immutable wire metadata; empty when the field is absent, null or empty. */
    public Map<String, String> metadata() {
        return metadata;
    }

    /** Supplied list title, otherwise metadata.title; no display text is generated. */
    public Optional<String> title() {
        return Optional.ofNullable(title != null ? title : metadata.get("title"));
    }

    /** Creation time from this response snapshot, normalized to an instant. */
    public Optional<Instant> createdAt() {
        return Optional.ofNullable(createdAt);
    }

    /** Update time from this response snapshot; re-fetch after remote changes. */
    public Optional<Instant> updatedAt() {
        return Optional.ofNullable(updatedAt);
    }

    /** First-message snippet when supplied by the list route; never a latest preview. */
    public Optional<String> firstMessageSnippet() {
        return Optional.ofNullable(firstMessageSnippet);
    }

    /** Supplied message count; missing is distinct from zero. */
    public Optional<Long> messageCount() {
        return Optional.ofNullable(messageCount);
    }

    private static String normalizeUserId(String userId) {
        if (userId == null) {
            return null;
        }
        var normalized = userId.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    /**
     * Adds a message to this conversation.
     *
     * @see ShortTermMemory#addMessage(UUID, NewMessage)
     */
    public CompletableFuture<Message> addMessage(NewMessage message) {
        return client.shortTerm().addMessage(id, message);
    }

    /**
     * Adds several messages to this conversation at once.
     *
     * @see ShortTermMemory#bulkAddMessages(UUID, List)
     */
    public CompletableFuture<List<Message>> addMessages(List<NewMessage> messages) {
        return client.shortTerm().bulkAddMessages(id, messages);
    }

    /**
     * Reads the Messages of {@link ShortTermMemory#getConversation(UUID)}, newest first.
     * @see ShortTermMemory#getConversation(UUID)
     */
    public CompletableFuture<List<Message>> messages() {
        return client.shortTerm().getConversation(id).thenApply(Conversation::newestFirst);
    }

    /**
     * Reads the Messages of {@link ShortTermMemory#getConversation(UUID, int)}, newest first.
     *
     * @param limit number of messages, from 1 through 200 inclusive
     * @throws IllegalArgumentException synchronously when limit is outside 1–200
     * @see ShortTermMemory#getConversation(UUID, int)
     */
    public CompletableFuture<List<Message>> messages(int limit) {
        return client.shortTerm().getConversation(id, limit).thenApply(Conversation::newestFirst);
    }

    private static List<Message> newestFirst(ConversationHistory history) {
        var messages = new ArrayList<>(history.messages());
        Collections.reverse(messages);
        return List.copyOf(messages);
    }

    /**
     * Returns the context of this conversation.
     *
     * @see ShortTermMemory#getContext(UUID)
     */
    public CompletableFuture<ConversationContext> context() {
        return client.shortTerm().getContext(id);
    }

    /**
     * Records a reasoning step in this conversation.
     *
     * @see com.neo4jlabs.nams.reasoning.ReasoningMemory#recordStep(UUID, NewAgentStep)
     */
    public CompletableFuture<AgentStep> recordStep(NewAgentStep step) {
        return client.reasoning().recordStep(id, step);
    }

    /**
     * Returns the reasoning trace of this conversation.
     *
     * @see com.neo4jlabs.nams.reasoning.ReasoningMemory#getTraceByConversation(UUID)
     */
    public CompletableFuture<ConversationTrace> trace() {
        return client.reasoning().getTraceByConversation(id);
    }

    /**
     * Deletes this conversation.
     *
     * @see ShortTermMemory#deleteConversation(UUID)
     */
    public CompletableFuture<Void> delete() {
        return client.shortTerm().deleteConversation(id);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof Conversation that && Objects.equals(id, that.id));
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
