package com.neo4jlabs.nams.entity;

import com.neo4jlabs.nams.MemoryClient;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Long-term memory: Entities, their relationships and graph, preferences, and facts.
 * Obtained from {@link MemoryClient#longTerm()}; the operations follow the shared
 * contract that {@link MemoryClient} documents.
 */
public interface LongTermMemory {
    /**
     * Searches for Entities using the supplied query, limit, and optional
     * type and user filters. Entity types are service-provided strings.
     * Preserves service result order; no matches produce an empty list.
     * On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param search the query, limit, and optional type and user filters
     * @return a future containing an immutable list of matching Entities
     */
    CompletableFuture<List<Entity>> searchEntities(EntitySearch search);

    /**
     * Creates an Entity. The hosted service can resolve the new name to an existing
     * Entity and merge it there; REST then reads that Entity in the same user's memory, or
     * returns the request's name, lower-cased type and user ID under the merged identity
     * when the read finds nothing.
     * On the bridge, a user ID or properties fail the future with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param entity the name, type, optional description, properties, and optional user ID
     * @return a future containing the created or merged Entity
     */
    CompletableFuture<Entity> addEntity(NewEntity entity);

    /**
     * Creates Entities in one request, in order: the service resolves each one against those before it, so a duplicate
     * in the list merges. An Entity that the service does not write is reported in its outcome, with its error, and
     * the others are written; the future completes normally. The service takes at most 100 Entities per call, and
     * refuses a longer or empty list with its 400, which fails the future with
     * {@link com.neo4jlabs.nams.exception.BadRequestException}. REST only: on the bridge the future fails with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param entities the Entities to create, each with its own optional user ID
     * @return a future containing the counts and one outcome per Entity, in the order sent
     */
    CompletableFuture<BulkEntitiesResult> bulkAddEntities(List<NewEntity> entities);

    /**
     * Finds the Entity that best matches a name, optionally of one type and in one user's memory. On REST the
     * service resolves the name as its entity resolution does: case, punctuation, and corporate suffixes are
     * ignored. On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param lookup the name, and the optional type and user ID
     * @return a future containing the best match, or empty when nothing matches
     */
    CompletableFuture<Optional<Entity>> getEntityByName(EntityLookup lookup);

    /**
     * Reads one page of Entities, most recently updated first unless the sort and order say otherwise, leaving out
     * those merged into another. The service returns at most the limit (50 by default, 200 at most); pass the page's
     * {@link EntityPage#nextCursor()} as the cursor of the next request, with the same sort, order and filters, to
     * read the next page. One call is one request. On the bridge, a user ID, a sort, an order, a cursor or a creation
     * time fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param request the optional type, limit, user ID, sort, order, cursor and creation times
     * @return a future containing the page, its Entities in service order
     */
    CompletableFuture<EntityPage> listEntities(ListEntities request);

    /**
     * Fetches one Entity with its relationships, within one user's memory: an Entity outside it is not found.
     * On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param entityId the Entity to fetch
     * @param userId the user whose memory to read, or null for every user's and the shared one
     * @return a future containing the Entity
     * @throws IllegalArgumentException if userId is blank, with message {@code userId must not be blank}; thrown
     *     before this method returns a future
     */
    CompletableFuture<Entity> getEntity(UUID entityId, String userId);

    /**
     * Deletes an Entity and its relationships.
     *
     * @param entityId the Entity to delete
     * @return a future that completes with null when deletion succeeds
     */
    CompletableFuture<Void> deleteEntity(UUID entityId);

    /**
     * Changes an Entity's name or description and returns it as it is after the change. The bridge reads it again
     * when its answer is not one.
     *
     * @param entityId the Entity to change
     * @param update the new name or description
     * @return a future containing the updated Entity
     */
    CompletableFuture<Entity> updateEntity(UUID entityId, EntityUpdate update);

    /**
     * Scores an Entity from 0 to 1 and marks whether a person confirmed it.
     *
     * @param entityId the Entity to score
     * @param userScore the score, from 0 to 1
     * @param confirmed whether a person confirmed the Entity
     * @return a future containing whether the feedback was stored
     */
    CompletableFuture<EntityFeedbackResult> setEntityFeedback(UUID entityId, double userScore, boolean confirmed);

    /**
     * Reads the mentions of an Entity in one user's Conversations; an Entity outside that user's memory has none.
     * On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param entityId the Entity
     * @param userId the user whose Conversations to read, or null for every user's
     * @return a future containing the Entity's mentions
     * @throws IllegalArgumentException if userId is blank, with message {@code userId must not be blank}; thrown
     *     before this method returns a future
     */
    CompletableFuture<EntityHistory> getEntityHistory(UUID entityId, String userId);

    /**
     * Merges one Entity into another; the service links them so the merge can be traced.
     *
     * @param sourceId the Entity to merge away
     * @param targetId the Entity that remains
     * @return a future containing the merge outcome
     */
    CompletableFuture<EntityMergeResult> mergeEntities(UUID sourceId, UUID targetId);

    /**
     * Reads the Entities that match the request and the relationships among them: the most recently updated, up to
     * the limit, 250 by default. {@link EntityGraph#truncated()} is the service's own report that the graph may have
     * more. On the bridge, any part of the request fails the future with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request, so
     * {@code new GetEntityGraph(null)} is the request that the bridge sends.
     *
     * @param request the optional limit, user ID, type and creation times
     * @return a future containing the graph
     */
    CompletableFuture<EntityGraph> getEntityGraph(GetEntityGraph request);

    /**
     * Counts the Entities, leaving out those merged into another, in the workspace or in one user's memory. REST
     * only: on the bridge the future fails with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a
     * request.
     *
     * @param userId the user whose Entities to count, or null for every user's and the shared ones
     * @return a future containing the number of Entities
     * @throws IllegalArgumentException if userId is blank, with message {@code userId must not be blank}; thrown
     *     before this method returns a future
     */
    CompletableFuture<Long> countEntities(String userId);

    /**
     * Relates two Entities with a type, an optional confidence, and properties. Both transports send the properties
     * as a JSON object; an empty map sends none. The service stores the confidence, above 0 and at most 1, and takes 1
     * without one. With a user ID, both Entities belong to that user's memory; without one, both must still belong to
     * the same user, or both be shared. On the bridge, a confidence or a user ID fails the future with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param relationship the two Entities, the type, the optional confidence, the properties, and the optional user
     *     ID
     * @return a future containing the relationship
     * @throws IllegalArgumentException if the confidence is 0 or below or above 1, which the service refuses, or NaN
     *     or infinite, which JSON cannot carry, with message {@code confidence must be above 0 and at most 1}; thrown
     *     before this method returns a future, on both transports
     */
    CompletableFuture<Relationship> addRelationship(NewRelationship relationship);

    /**
     * Creates relationships in one request. A relationship that the service does not write is reported in its
     * outcome, with its error, and the others are written; the future completes normally. The service takes at most
     * 100 relationships per call, and refuses a longer or empty list with its 400, which fails the future with
     * {@link com.neo4jlabs.nams.exception.BadRequestException}. REST only: on the bridge the future fails with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param relationships the relationships to create, each with its own optional user ID
     * @return a future containing the counts and one outcome per relationship, in the order sent
     * @throws IllegalArgumentException if a relationship has a confidence that
     *     {@link #addRelationship(NewRelationship)} refuses, with the same message; thrown before this method returns
     *     a future, on both transports, and no relationship is sent
     */
    CompletableFuture<BulkRelationshipsResult> bulkAddRelationships(List<NewRelationship> relationships);

    /**
     * Reads the neighbourhood of a node of any memory label, up to the expansion's depth: the new neighbours, nearest
     * first, and the relationships among them, the node, and the loaded nodes. The service returns 200 new neighbours
     * at most, and {@link ExpandedGraph#truncated()} tells that it found more. On REST a depth outside 1 through 3
     * throws {@link IllegalArgumentException} before this method returns a future. REST only: on the bridge the future
     * fails with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param expansion the node, the loaded nodes, and the optional depth and user ID
     * @return a future containing the new neighbours and the relationships
     * @throws IllegalArgumentException on REST, if the depth is outside 1 through 3; thrown before this method returns a
     *     future
     */
    CompletableFuture<ExpandedGraph> expandGraph(GraphExpansion expansion);

    /**
     * Reads the Entities that relationships between Entities reach from an Entity, in both directions, up to the
     * lookup's depth. The hosted service returns them nearest first, each with its hop count, at most the limit of
     * them, and {@link RelatedEntityList#truncated()} tells that it reached more; an unknown Entity, or one outside the
     * user's memory, fails the future with the service's 404. On REST a depth outside 1 through 3 throws
     * {@link IllegalArgumentException} before this method returns a future. On the bridge, a limit or a user ID fails
     * the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param lookup the start Entity, and the optional relationship type, depth, limit, and user ID
     * @return a future containing the related Entities
     * @throws IllegalArgumentException on REST, if the depth is outside 1 through 3; thrown before this method returns a
     *     future
     */
    CompletableFuture<RelatedEntityList> getRelatedEntities(RelatedEntityLookup lookup);

    /**
     * Merges a duplicate Entity into another and returns the one that remains. NAMS may resolve the target to the
     * Entity it was merged into, which is then the one that remains.
     *
     * @param sourceId the duplicate to merge away
     * @param targetId the Entity that remains
     * @return a future containing the Entity that remains
     */
    default CompletableFuture<Entity> mergeDuplicateEntities(UUID sourceId, UUID targetId) {
        return mergeDuplicateEntities(sourceId, targetId, null);
    }

    /**
     * As {@link #mergeDuplicateEntities(UUID, UUID)}, naming the Entity that remains. On REST this is two requests,
     * the merge and then an update of the name; when the update fails, the merge has happened and the future fails
     * with the update's error.
     *
     * @param sourceId the duplicate to merge away
     * @param targetId the Entity that remains
     * @param canonicalName the name of the Entity that remains, or null to keep its name
     * @return a future containing the Entity that remains
     */
    CompletableFuture<Entity> mergeDuplicateEntities(UUID sourceId, UUID targetId, String canonicalName);

    /**
     * Stores a user preference. The hosted service has no preferences, so on REST
     * the future fails with {@link com.neo4jlabs.nams.exception.NotSupportedException}.
     *
     * @param preference the category, preference, and optional context
     * @return a future containing the stored preference
     */
    CompletableFuture<Preference> addPreference(NewPreference preference);

    /**
     * Searches preferences in every category with a limit of 10.
     * Delegates to {@link #searchPreferences(PreferenceSearch)}.
     *
     * @param query the search text
     * @return a future containing an immutable list of matching preferences
     */
    default CompletableFuture<List<Preference>> searchPreferences(String query) {
        return searchPreferences(new PreferenceSearch(query));
    }

    /**
     * Searches preferences by similarity. The hosted service has no preferences, so on
     * REST the future fails with {@link com.neo4jlabs.nams.exception.NotSupportedException}.
     *
     * @param search the query, optional category, and limit
     * @return a future containing an immutable list of matching preferences
     */
    CompletableFuture<List<Preference>> searchPreferences(PreferenceSearch search);

    /**
     * Stores a subject, predicate, and object triple. The hosted service has no facts,
     * so on REST the future fails with {@link com.neo4jlabs.nams.exception.NotSupportedException}.
     *
     * @param subject the fact's subject
     * @param predicate its predicate
     * @param object its object
     * @return a future containing the stored fact
     */
    CompletableFuture<Fact> addFact(String subject, String predicate, String object);
}
