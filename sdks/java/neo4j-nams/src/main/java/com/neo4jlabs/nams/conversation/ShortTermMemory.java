package com.neo4jlabs.nams.conversation;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.exception.ResponseDecodingException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Short-term memory: Conversations and their Messages, observations, and reflections.
 * Obtained from {@link MemoryClient#shortTerm()}; the operations follow the shared
 * contract that {@link MemoryClient} documents.
 */
public interface ShortTermMemory {
    /**
     * Creates a Conversation with a service-generated identity.
     * The request can contain an optional user ID and string metadata.
     * The returned handle retains the response snapshot and the client.
     *
     * @param request the initial user association and metadata
     * @return a future containing the new live Conversation
     */
    CompletableFuture<Conversation> createConversation(CreateConversation request);

    /**
     * Reads one page of Conversations using the supplied limit, from 1 through 200,
     * after the supplied cursor. Preserves service order and performs no local sorting;
     * pass the page's {@link ConversationPage#nextCursor()} as the next request's cursor
     * to read the next page. The bridge transport returns no next one, and a cursor there fails the future with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     * Each returned handle retains its available response details and is bound to the client.
     *
     * <p>An explicit empty result succeeds. A missing or null required
     * conversations array in an HTTP response fails the future with
     * {@link ResponseDecodingException}.
     *
     * <p>A present user ID restricts results to Conversations created for that
     * user; matching is exact and case-sensitive. An absent user ID lists
     * Conversations without a user filter.
     *
     * @param request the requested list limit, optional user ID and optional cursor
     * @return a future containing one page of live Conversations
     */
    CompletableFuture<ConversationPage> listConversations(ListConversations request);

    /**
     * Lists up to 100 Sessions. Delegates to {@link #listSessions(int)}.
     *
     * @return a future containing an immutable list of Sessions in service order
     */
    default CompletableFuture<List<SessionInfo>> listSessions() {
        return listSessions(100);
    }

    /**
     * Lists up to {@code limit} Sessions: the Conversations with their message counts.
     * REST reads them with one Conversation list request. A session ID that is
     * not a UUID fails the future with {@link ResponseDecodingException}.
     *
     * @param limit the maximum number of Sessions
     * @return a future containing an immutable list of Sessions in service order
     */
    CompletableFuture<List<SessionInfo>> listSessions(int limit);

    /**
     * Fetches a Conversation and its currently available details, without its Messages.
     * Fetch again to observe later changes to its metadata or display fields.
     * The returned handle is bound to the client.
     *
     * @param conversationId the identity of the Conversation to fetch
     * @return a future containing the live Conversation
     */
    CompletableFuture<Conversation> getConversationMetadata(UUID conversationId);

    /**
     * Deletes the identified Conversation.
     * Over REST, the client sends the delete again after a refusal the service
     * made before acting, or after its exchange failed.
     *
     * @param conversationId the Conversation to delete
     * @return a future that completes with null when deletion succeeds
     */
    CompletableFuture<Void> deleteConversation(UUID conversationId);

    /**
     * Deletes the identified Conversation, and in the same request what {@code purge} names. Only the delete that
     * removes the Conversation can purge: a later one finds nothing to purge and reports zero. Over REST, the client
     * sends the delete again after a refusal the service made before acting, or after its exchange failed. The
     * bridge transport cannot purge, so there the future fails with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException} before any request. A response without the counts
     * fails the future with {@link ResponseDecodingException}.
     *
     * @param conversationId the Conversation to delete
     * @param purge what to remove with it
     * @return a future containing what the purge removed
     * @throws NullPointerException if purge is null; thrown before this method returns a future
     */
    CompletableFuture<PurgeCounts> deleteConversation(UUID conversationId, ConversationPurge purge);

    /**
     * Deletes the Messages of a Session. On REST this deletes the Conversation.
     *
     * @param sessionId the Session to clear
     * @return a future that completes with null when the Session is cleared
     */
    CompletableFuture<Void> clearSession(UUID sessionId);

    /**
     * Searches Messages by similarity, in one Session or in every Session. Preserves
     * service result order. The bridge receives the threshold; the hosted service
     * takes none. On both transports the client drops each result whose score is
     * below the threshold. With a user ID, REST searches through the route that
     * takes both a Conversation and a user, since the Conversation's own route
     * takes no user. On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param search the query, optional session ID, limit, optional threshold, and optional user ID
     * @return a future containing an immutable list of matching Messages
     */
    CompletableFuture<List<Message>> searchMessages(MessageSearch search);

    /**
     * Deletes one Message. The hosted service cannot delete a Message, so on REST
     * the future fails with {@link com.neo4jlabs.nams.exception.NotSupportedException}.
     *
     * @param messageId the Message to delete
     * @return a future containing whether a Message was deleted
     */
    CompletableFuture<Boolean> deleteMessage(UUID messageId);

    /**
     * Persists one Message in the identified Conversation.
     * Over REST, the client sends the write again only after a refusal the
     * service made before acting, never after a failed exchange.
     *
     * @param sessionId the Conversation that receives the Message
     * @param message the role and content to persist
     * @return a future containing the persisted Message
     */
    CompletableFuture<Message> addMessage(UUID sessionId, NewMessage message);

    /**
     * Submits an ordered batch of Messages to the identified Conversation.
     * Copies the input list before asynchronous work so later caller changes
     * to the list do not change the submitted batch. Preserves service result
     * order. Over REST, the client sends the write again only after a refusal
     * the service made before acting, never after a failed exchange.
     *
     * @param conversationId the Conversation that receives the Messages
     * @param messages the ordered Message inputs, at most 100
     * @return a future containing an immutable list of returned Messages
     * @throws NullPointerException if messages is null or contains null;
     *         thrown before this method returns a future
     * @throws IllegalArgumentException if there are more than 100 messages;
     *         thrown before this method returns a future
     */
    CompletableFuture<List<Message>> bulkAddMessages(UUID conversationId, List<NewMessage> messages);

    /**
     * Reads the observations of a Conversation: summaries of its message windows.
     *
     * @param conversationId the Conversation to read
     * @return a future containing an immutable list of Observations in service order
     */
    CompletableFuture<List<Observation>> getObservations(UUID conversationId);

    /**
     * Reads up to {@code limit} observations of a Conversation.
     *
     * @param conversationId the Conversation to read
     * @param limit the maximum number of Observations
     * @return a future containing an immutable list of Observations in service order
     */
    CompletableFuture<List<Observation>> getObservations(UUID conversationId, int limit);

    /**
     * Reads the reflections of a Conversation: insights derived from its observations.
     *
     * @param conversationId the Conversation to read
     * @return a future containing an immutable list of Reflections in service order
     */
    CompletableFuture<List<Reflection>> getReflections(UUID conversationId);

    /**
     * Reads a Conversation with its Messages, oldest first. Neither transport
     * sends a limit, so the service or the bridge chooses how many of the newest
     * Messages to return: the service returns 50, and
     * {@link ConversationHistory#truncated()} tells that older ones may exist.
     *
     * <p>An explicit empty result succeeds; a missing or null required messages
     * array fails the future with {@link ResponseDecodingException}. Preserves
     * repeated Messages and performs no deduplication, pagination, or remote trimming.
     *
     * @param sessionId the Conversation to read
     * @return a future containing the Conversation and its Messages
     */
    CompletableFuture<ConversationHistory> getConversation(UUID sessionId);

    /**
     * Reads a Conversation with up to {@code limit} of its Messages, oldest first.
     * The service keeps the newest Messages, and has no cursor to read older ones;
     * {@link ConversationHistory#truncated()} tells that they may exist. The bridge
     * chooses which Messages the limit keeps, and the TCK reference bridge keeps the oldest.
     *
     * @param sessionId the Conversation to read
     * @param limit the requested maximum number of Messages, from 1 through 200
     * @return a future containing the Conversation and its Messages
     * @throws IllegalArgumentException if limit is outside 1–200;
     *         thrown before this method returns a future or sends a request
     */
    CompletableFuture<ConversationHistory> getConversation(UUID sessionId, int limit);

    /**
     * Reads where entity extraction stands for each Message of a Conversation. A Conversation that does not exist
     * has no Messages. The bridge transport has no such read, so there the future fails with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException} before any request. A missing or null required
     * messages array fails the future with {@link ResponseDecodingException}.
     *
     * @param conversationId the Conversation to read
     * @return a future containing the extraction status of its Messages
     */
    CompletableFuture<ExtractionStatus> getExtractionStatus(UUID conversationId);

    /**
     * Fetches Conversation Context containing reflections, observations,
     * and recent Messages. All three collections are immutable and present;
     * absent optional collections become empty lists.
     *
     * @param conversationId the Conversation whose context is required
     * @return a future containing a fresh Conversation Context snapshot
     */
    CompletableFuture<ConversationContext> getContext(UUID conversationId);
}
