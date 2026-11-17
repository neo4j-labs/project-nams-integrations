package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.entity.*;
import com.neo4jlabs.nams.http.EntityWire.BridgeEntity;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Long-term memory over the TCK bridge protocol. */
final class BridgeLongTermMemory implements LongTermMemory {
    private final MemoryClient client;
    private final BridgeCalls bridge;

    BridgeLongTermMemory(MemoryClient client, BridgeCalls bridge) {
        this.client = client;
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<List<Entity>> searchEntities(EntitySearch search) {
        return bridge.call(
                "searchEntities",
                "search_entities",
                () -> new SearchEntities(search.query(), search.type(), search.limit()),
                BridgeEntity[].class,
                EntityWire::entities);
    }

    /** The TCK adapter reads {@code entity_type} and the hosted service {@code type}, so both are sent. */
    @Override
    public CompletableFuture<Entity> addEntity(NewEntity entity) {
        return bridge.call(
                "addEntity",
                "add_entity",
                () -> new AddEntity(entity.name(), entity.type(), entity.type(), entity.description()),
                BridgeEntity.class,
                BridgeEntity::entity);
    }

    @Override
    public CompletableFuture<Optional<Entity>> getEntityByName(String name) {
        return bridge.call(
                "getEntityByName",
                "get_entity_by_name",
                () -> new EntityName(name),
                BridgeEntity.class,
                entity -> Optional.ofNullable(entity).map(BridgeEntity::entity));
    }

    @Override
    public CompletableFuture<List<Entity>> listEntities(ListEntities request) {
        return bridge.call(
                "listEntities",
                "list_entities",
                () -> new ListEntitiesRequest(request.type(), request.limit()),
                BridgeEntity[].class,
                EntityWire::entities);
    }

    @Override
    public CompletableFuture<Entity> getEntity(UUID entityId) {
        return bridge.call(
                "getEntity", "get_entity", () -> new EntityRequest(entityId), BridgeEntity.class, BridgeEntity::entity);
    }

    @Override
    public CompletableFuture<Void> deleteEntity(UUID entityId) {
        return bridge.call("deleteEntity", "delete_entity", () -> new EntityRequest(entityId), null, ignored -> null);
    }

    /** A bridge that answers with a status rather than the Entity has the Entity read afterwards. */
    @Override
    public CompletableFuture<Entity> updateEntity(UUID entityId, EntityUpdate update) {
        return bridge.call(
                        "updateEntity",
                        "update_entity",
                        () -> new UpdateEntity(entityId, update.name(), update.description()),
                        BridgeEntity.class,
                        entity -> entity)
                .thenCompose(entity -> entity != null && entity.id() != null
                        ? CompletableFuture.completedFuture(entity.entity())
                        : getEntity(entityId));
    }

    @Override
    public CompletableFuture<EntityFeedbackResult> setEntityFeedback(
            UUID entityId, double userScore, boolean confirmed) {
        return bridge.call(
                "setEntityFeedback",
                "set_entity_feedback",
                () -> new EntityFeedback(entityId, userScore, confirmed),
                FeedbackResponse.class,
                response -> new EntityFeedbackResult(
                        response.id(), Objects.requireNonNull(response.updated(), "updated is required")));
    }

    @Override
    public CompletableFuture<EntityHistory> getEntityHistory(UUID entityId) {
        return bridge.call(
                "getEntityHistory",
                "get_entity_history",
                () -> new EntityRequest(entityId),
                HistoryResponse.class,
                response -> new EntityHistory(
                        response.entity_id(),
                        response.mentions() == null
                                ? null
                                : response.mentions().stream()
                                        .map(mention -> new EntityMention(
                                                mention.conversation_id(),
                                                mention.message_id(),
                                                mention.content(),
                                                BridgeCalls.instant(mention.timestamp())))
                                        .toList()));
    }

    @Override
    public CompletableFuture<EntityMergeResult> mergeEntities(UUID sourceId, UUID targetId) {
        return bridge.call(
                "mergeEntities",
                "merge_entities",
                () -> new SourceAndTarget(sourceId, targetId),
                MergeResponse.class,
                response -> new EntityMergeResult(response.source_id(), response.target_id(), response.status()));
    }

    @Override
    public CompletableFuture<EntityGraph> getEntityGraph() {
        return bridge.call("getEntityGraph", "get_entity_graph", Empty::new, EntityGraph.class, graph -> graph);
    }

    @Override
    public CompletableFuture<Relationship> addRelationship(
            UUID sourceId, UUID targetId, String relationshipType, Map<String, ?> properties) {
        Objects.requireNonNull(properties, "properties");
        return bridge.call(
                "addRelationship",
                "add_relationship",
                () -> new AddRelationship(sourceId, targetId, relationshipType, nullIfEmpty(properties)),
                RelationshipResponse.class,
                response -> new Relationship(
                        response.id(), response.source_id(), response.target_id(), response.relationship_type()));
    }

    @Override
    public CompletableFuture<List<Entity>> getRelatedEntities(UUID entityId, String relationshipType, int depth) {
        return bridge.call(
                "getRelatedEntities",
                "get_related_entities",
                () -> new RelatedEntities(entityId, relationshipType, depth),
                BridgeEntity[].class,
                EntityWire::entities);
    }

    @Override
    public CompletableFuture<Entity> mergeDuplicateEntities(UUID sourceId, UUID targetId, String canonicalName) {
        return bridge.call(
                "mergeDuplicateEntities",
                "merge_duplicate_entities",
                () -> new MergeDuplicates(sourceId, targetId, canonicalName),
                BridgeEntity.class,
                BridgeEntity::entity);
    }

    @Override
    public CompletableFuture<Preference> addPreference(NewPreference preference) {
        return bridge.call(
                "addPreference",
                "add_preference",
                () -> new AddPreference(preference.category(), preference.preference(), preference.context()),
                Preference.class,
                stored -> Objects.requireNonNull(stored, "preference"));
    }

    @Override
    public CompletableFuture<List<Preference>> searchPreferences(PreferenceSearch search) {
        return bridge.call(
                "searchPreferences",
                "search_preferences",
                () -> new SearchPreferences(search.query(), search.category(), search.limit()),
                Preference[].class,
                List::of);
    }

    /** The TCK adapter names the object {@code obj}. */
    @Override
    public CompletableFuture<Fact> addFact(String subject, String predicate, String object) {
        return bridge.call(
                "addFact",
                "add_fact",
                () -> new AddFact(subject, predicate, object),
                Fact.class,
                stored -> Objects.requireNonNull(stored, "fact"));
    }

    private record SearchEntities(String query, String type, int limit) {}

    private record AddEntity(String name, String entity_type, String type, String description) {}

    private record EntityName(String name) {}

    private record ListEntitiesRequest(String type, Integer limit) {}

    private record EntityRequest(UUID entity_id) {}

    private record UpdateEntity(UUID entity_id, String name, String description) {}

    private record EntityFeedback(UUID entity_id, double user_score, boolean confirmed) {}

    private record FeedbackResponse(UUID id, Boolean updated) {}

    private record MentionResponse(UUID conversation_id, UUID message_id, String content, String timestamp) {}

    private record HistoryResponse(UUID entity_id, List<MentionResponse> mentions) {}

    private record SourceAndTarget(UUID source_id, UUID target_id) {}

    private record MergeResponse(UUID source_id, UUID target_id, String status) {}

    private record Empty() {}

    private record AddRelationship(
            UUID source_id, UUID target_id, String relationship_type, Map<String, ?> properties) {}

    private record MergeDuplicates(UUID source_id, UUID target_id, String canonical_name) {}

    private static Map<String, ?> nullIfEmpty(Map<String, ?> properties) {
        return properties.isEmpty() ? null : properties;
    }

    private record RelationshipResponse(String id, UUID source_id, UUID target_id, String relationship_type) {}

    private record RelatedEntities(UUID entity_id, String relationship_type, int depth) {}

    private record AddPreference(String category, String preference, String context) {}

    private record SearchPreferences(String query, String category, int limit) {}

    private record AddFact(String subject, String predicate, String obj) {}
}
