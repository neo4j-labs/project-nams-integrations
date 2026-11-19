package com.neo4jlabs.nams.entity;

import com.neo4jlabs.nams.MemoryClient;
import java.util.List;
import java.util.Map;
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
     * Searches for Entities with a limit of 10 and no type filter.
     * Delegates to {@link #searchEntities(EntitySearch)}.
     *
     * @param query the search text
     * @return a future containing an immutable list of matching Entities
     */
    default CompletableFuture<List<Entity>> searchEntities(String query) {
        return searchEntities(new EntitySearch(query, null, 10, null));
    }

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
     * On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param entity the name, type, optional description, and optional user ID
     * @return a future containing the created or merged Entity
     */
    CompletableFuture<Entity> addEntity(NewEntity entity);

    /**
     * Finds the Entity that best matches a name, of any type and in every user's memory.
     * Delegates to {@link #getEntityByName(EntityLookup)}.
     *
     * @param name the name to look up
     * @return a future containing the best match, or empty when nothing matches
     */
    default CompletableFuture<Optional<Entity>> getEntityByName(String name) {
        return getEntityByName(new EntityLookup(name, null, null));
    }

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
     * Lists Entities of every type with the service's default limit.
     * Delegates to {@link #listEntities(ListEntities)}.
     *
     * @return a future containing the Entities in service order
     */
    default CompletableFuture<EntityList> listEntities() {
        return listEntities(new ListEntities(null, null, null));
    }

    /**
     * Lists Entities, optionally of one type. The service returns at most the limit
     * (50 by default, 200 at most) and has no cursor; {@link EntityList#truncated()}
     * tells that there may be more. On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param request the optional type, limit, and user ID
     * @return a future containing the Entities in service order
     */
    CompletableFuture<EntityList> listEntities(ListEntities request);

    /**
     * Fetches one Entity with its relationships.
     * Delegates to {@link #getEntity(UUID, String)}.
     *
     * @param entityId the Entity to fetch
     * @return a future containing the Entity
     */
    default CompletableFuture<Entity> getEntity(UUID entityId) {
        return getEntity(entityId, null);
    }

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
     * Reads every mention of an Entity across Conversations.
     * Delegates to {@link #getEntityHistory(UUID, String)}.
     *
     * @param entityId the Entity
     * @return a future containing the Entity's mentions
     */
    default CompletableFuture<EntityHistory> getEntityHistory(UUID entityId) {
        return getEntityHistory(entityId, null);
    }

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
     * Reads Entities and the relationships among them, with the service's default
     * limit of 250 nodes; {@link EntityGraph#truncated()} tells that the graph may have more.
     *
     * @return a future containing the graph
     */
    default CompletableFuture<EntityGraph> getEntityGraph() {
        return getEntityGraph((String) null);
    }

    /**
     * Reads Entities and the relationships among them, up to {@code limit} nodes.
     * The bridge transport sends no limit.
     *
     * @param limit the maximum number of nodes, from 1 through 1000
     * @return a future containing the graph
     */
    default CompletableFuture<EntityGraph> getEntityGraph(int limit) {
        return getEntityGraph(limit, null);
    }

    /**
     * Reads one user's Entities and the relationships among them, with the service's default limit of 250 nodes.
     * On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param userId the user whose Entities to read, or null for every user's and the shared ones
     * @return a future containing the graph
     * @throws IllegalArgumentException if userId is blank, with message {@code userId must not be blank}; thrown
     *     before this method returns a future
     */
    CompletableFuture<EntityGraph> getEntityGraph(String userId);

    /**
     * Reads one user's Entities and the relationships among them, up to {@code limit} nodes.
     * On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param limit the maximum number of nodes, from 1 through 1000
     * @param userId the user whose Entities to read, or null for every user's and the shared ones
     * @return a future containing the graph
     * @throws IllegalArgumentException if userId is blank, with message {@code userId must not be blank}; thrown
     *     before this method returns a future
     */
    CompletableFuture<EntityGraph> getEntityGraph(int limit, String userId);

    /**
     * Relates two Entities with a type and no properties.
     *
     * @param sourceId the Entity the relationship starts at
     * @param targetId the Entity the relationship ends at
     * @param relationshipType the relationship type
     * @return a future containing the relationship
     */
    default CompletableFuture<Relationship> addRelationship(UUID sourceId, UUID targetId, String relationshipType) {
        return addRelationship(sourceId, targetId, relationshipType, Map.of());
    }

    /**
     * Relates two Entities with a type and properties. Both transports send the
     * properties as a JSON object; an empty map sends none.
     *
     * @param sourceId the Entity the relationship starts at
     * @param targetId the Entity the relationship ends at
     * @param relationshipType the relationship type
     * @param properties the relationship's properties, as JSON values
     * @return a future containing the relationship
     * @throws NullPointerException synchronously when properties is null
     */
    default CompletableFuture<Relationship> addRelationship(
            UUID sourceId, UUID targetId, String relationshipType, Map<String, ?> properties) {
        return addRelationship(sourceId, targetId, relationshipType, properties, null);
    }

    /**
     * As {@link #addRelationship(UUID, UUID, String, Map)}, between two Entities of one user's memory. Without a
     * user ID, both Entities must still belong to the same user, or both be shared. On the bridge, a user ID fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param sourceId the Entity the relationship starts at
     * @param targetId the Entity the relationship ends at
     * @param relationshipType the relationship type
     * @param properties the relationship's properties, as JSON values
     * @param userId the user whose memory both Entities belong to, or null
     * @return a future containing the relationship
     * @throws NullPointerException synchronously when properties is null
     * @throws IllegalArgumentException if userId is blank, with message {@code userId must not be blank}; thrown
     *     before this method returns a future
     */
    CompletableFuture<Relationship> addRelationship(
            UUID sourceId, UUID targetId, String relationshipType, Map<String, ?> properties, String userId);

    /**
     * Reads the Entities one hop from an Entity, of any relationship type.
     * Delegates to {@link #getRelatedEntities(UUID, String, int)}.
     *
     * @param entityId the Entity to start at
     * @return a future containing an immutable list of related Entities
     */
    default CompletableFuture<List<Entity>> getRelatedEntities(UUID entityId) {
        return getRelatedEntities(entityId, null, 1);
    }

    /**
     * Reads the Entities up to {@code depth} hops from an Entity. The hosted REST API
     * has no route for this yet, so on REST the future fails with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException}.
     *
     * @param entityId the Entity to start at
     * @param relationshipType the relationship type to follow, or null for every type
     * @param depth the number of hops
     * @return a future containing an immutable list of related Entities
     */
    CompletableFuture<List<Entity>> getRelatedEntities(UUID entityId, String relationshipType, int depth);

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
