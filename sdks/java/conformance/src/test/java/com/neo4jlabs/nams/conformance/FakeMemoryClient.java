package com.neo4jlabs.nams.conformance;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.*;
import com.neo4jlabs.nams.entity.*;
import com.neo4jlabs.nams.reasoning.*;
import com.neo4jlabs.nams.user.UserMemoryDeletion;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Lists and deletes Conversations in memory; deletion can be made to have no effect. */
final class FakeMemoryClient implements MemoryClient {
    final List<Conversation> conversations = new ArrayList<>();
    boolean deletionsIgnored;

    @Override
    public CompletableFuture<Conversation> createConversation(CreateConversation request) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<List<Conversation>> listConversations(ListConversations request) {
        return CompletableFuture.completedFuture(conversations.stream().limit(request.limit()).toList());
    }

    @Override
    public CompletableFuture<Void> deleteConversation(UUID conversationId) {
        if (!deletionsIgnored) conversations.removeIf(c -> c.id().equals(conversationId));
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<UserMemoryDeletion> deleteUserMemory(String userId) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<Conversation> getConversation(UUID conversationId) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<List<Entity>> searchEntities(EntitySearch search) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<Message> addMessage(UUID conversationId, NewMessage message) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<List<Message>> addMessages(UUID conversationId, List<NewMessage> messages) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<List<Message>> messages(UUID conversationId) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<List<Message>> messages(UUID conversationId, int limit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<ConversationContext> context(UUID conversationId) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<ReasoningStep> recordStep(UUID conversationId, NewReasoningStep step) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<ToolCall> recordToolCall(UUID stepId, NewToolCall call) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<ReasoningTrace> trace(UUID conversationId) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<ReasoningStepExplanation> explainReasoningStep(UUID stepId) {
        throw new UnsupportedOperationException();
    }
}
