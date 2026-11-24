package com.neo4jlabs.nams.http;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.entity.BulkEntitiesResult;
import com.neo4jlabs.nams.entity.BulkRelationshipsResult;
import com.neo4jlabs.nams.entity.Entity;
import com.neo4jlabs.nams.entity.EntityFeedbackResult;
import com.neo4jlabs.nams.entity.EntityGraph;
import com.neo4jlabs.nams.entity.EntityGraphEdge;
import com.neo4jlabs.nams.entity.EntityGraphNode;
import com.neo4jlabs.nams.entity.EntityHistory;
import com.neo4jlabs.nams.entity.EntityLookup;
import com.neo4jlabs.nams.entity.EntityMention;
import com.neo4jlabs.nams.entity.EntityMergeResult;
import com.neo4jlabs.nams.entity.EntityPage;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.entity.ExpandedGraph;
import com.neo4jlabs.nams.entity.Fact;
import com.neo4jlabs.nams.entity.GetEntityGraph;
import com.neo4jlabs.nams.entity.GraphExpansion;
import com.neo4jlabs.nams.entity.ListEntities;
import com.neo4jlabs.nams.entity.LongTermMemory;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.entity.NewPreference;
import com.neo4jlabs.nams.entity.NewRelationship;
import com.neo4jlabs.nams.entity.Preference;
import com.neo4jlabs.nams.entity.PreferenceSearch;
import com.neo4jlabs.nams.entity.RelatedEntity;
import com.neo4jlabs.nams.entity.RelatedEntityList;
import com.neo4jlabs.nams.entity.RelatedEntityLookup;
import com.neo4jlabs.nams.entity.Relationship;
import com.neo4jlabs.nams.http.EntityWire.BridgeEntity;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Long-term memory over the TCK bridge protocol. */
final class BridgeLongTermMemory implements LongTermMemory {
    private final BridgeCalls bridge;

    BridgeLongTermMemory(BridgeCalls bridge) {
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<List<Entity>> searchEntities(EntitySearch search) {
        if (search.userId() != null) {
            return userNotSupported("searchEntities");
        }
        if (search.type() != null) {
            return bridge.restOnlyPart("searchEntities", "type");
        }
        return bridge.call(
                "searchEntities",
                "search_entities",
                () -> new SearchEntities(search.query(), search.limit()),
                BridgeEntity[].class,
                EntityWire::entities);
    }

    /** The TCK adapter reads {@code entity_type} and the hosted service {@code type}, so both are sent. */
    @Override
    public CompletableFuture<Entity> addEntity(NewEntity entity) {
        if (entity.userId() != null) {
            return userNotSupported("addEntity");
        }
        if (!entity.properties().isEmpty()) {
            return bridge.restOnlyPart("addEntity", "properties");
        }
        return bridge.call(
                "addEntity",
                "add_entity",
                () -> new AddEntity(entity.name(), entity.type(), entity.type(), entity.description()),
                BridgeEntity.class,
                BridgeEntity::entity);
    }

    @Override
    public CompletableFuture<BulkEntitiesResult> bulkAddEntities(List<NewEntity> entities) {
        return bridge.notSupported("bulkAddEntities");
    }

    @Override
    public CompletableFuture<BulkRelationshipsResult> bulkAddRelationships(List<NewRelationship> relationships) {
        Objects.requireNonNull(relationships, "relationships");
        RelationshipConfidence.requireEachAccepted(relationships);
        return bridge.notSupported("bulkAddRelationships");
    }

    @Override
    public CompletableFuture<ExpandedGraph> expandGraph(GraphExpansion expansion) {
        return bridge.notSupported("expandGraph");
    }

    @Override
    public CompletableFuture<Optional<Entity>> getEntityByName(EntityLookup lookup) {
        if (lookup.userId() != null) {
            return userNotSupported("getEntityByName");
        }
        if (lookup.type() != null) {
            return bridge.restOnlyPart("getEntityByName", "type");
        }
        return bridge.call(
                "getEntityByName",
                "get_entity_by_name",
                () -> new EntityName(lookup.name()),
                BridgeEntity.class,
                entity -> Optional.ofNullable(entity).map(BridgeEntity::entity));
    }

    /** The bridge protocol's list_entities takes only a type and a limit. */
    @Override
    public CompletableFuture<EntityPage> listEntities(ListEntities request) {
        if (request.userId() != null) {
            return userNotSupported("listEntities");
        }
        if (request.sort() != null) {
            return bridge.restOnlyPart("listEntities", "sort");
        }
        if (request.order() != null) {
            return bridge.restOnlyPart("listEntities", "order");
        }
        if (request.cursor() != null) {
            return bridge.restOnlyPart("listEntities", "cursor");
        }
        if (request.from() != null) {
            return bridge.restOnlyPart("listEntities", "from");
        }
        if (request.to() != null) {
            return bridge.restOnlyPart("listEntities", "to");
        }
        return bridge.call(
                "listEntities",
                "list_entities",
                () -> new ListEntitiesRequest(request.type(), request.limit()),
                BridgeEntity[].class,
                entities -> new EntityPage(EntityWire.entities(entities), null));
    }

    @Override
    public CompletableFuture<Entity> getEntity(UUID entityId, String userId) {
        if (UserScope.requireNotBlank(userId) != null) {
            return userNotSupported("getEntity");
        }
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
                        : getEntity(entityId, null));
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
    public CompletableFuture<EntityHistory> getEntityHistory(UUID entityId, String userId) {
        if (UserScope.requireNotBlank(userId) != null) {
            return userNotSupported("getEntityHistory");
        }
        return bridge.call(
                "getEntityHistory",
                "get_entity_history",
                () -> new EntityRequest(entityId),
                HistoryResponse.class,
                response -> new EntityHistory(
                        response.entityId(),
                        response.mentions() == null
                                ? null
                                : response.mentions().stream()
                                        .map(mention -> new EntityMention(
                                                mention.conversationId(),
                                                mention.messageId(),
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
                response -> new EntityMergeResult(response.sourceId(), response.targetId(), response.status()));
    }

    /** The bridge protocol's get_entity_graph takes no parameters. */
    @Override
    public CompletableFuture<EntityGraph> getEntityGraph(GetEntityGraph request) {
        if (request.userId() != null) {
            return userNotSupported("getEntityGraph");
        }
        if (request.limit() != null) {
            return bridge.restOnlyPart("getEntityGraph", "limit");
        }
        if (request.type() != null) {
            return bridge.restOnlyPart("getEntityGraph", "type");
        }
        if (request.from() != null) {
            return bridge.restOnlyPart("getEntityGraph", "from");
        }
        if (request.to() != null) {
            return bridge.restOnlyPart("getEntityGraph", "to");
        }
        return bridge.call(
                "getEntityGraph",
                "get_entity_graph",
                Empty::new,
                GraphResponse.class,
                graph -> new EntityGraph(graph.nodes(), graph.edges()));
    }

    @Override
    public CompletableFuture<Long> countEntities(String userId) {
        UserScope.requireNotBlank(userId);
        return bridge.notSupported("countEntities");
    }

    @Override
    public CompletableFuture<Relationship> addRelationship(NewRelationship relationship) {
        RelationshipConfidence.requireAccepted(relationship.confidence());
        if (relationship.userId() != null) {
            return userNotSupported("addRelationship");
        }
        if (relationship.confidence() != null) {
            return bridge.restOnlyPart("addRelationship", "confidence");
        }
        return bridge.call(
                "addRelationship",
                "add_relationship",
                () -> new AddRelationship(
                        relationship.sourceId(),
                        relationship.targetId(),
                        relationship.relationshipType(),
                        nullIfEmpty(relationship.properties())),
                RelationshipResponse.class,
                response -> new Relationship(
                        response.id(), response.sourceId(), response.targetId(), response.relationshipType()));
    }

    /** The bridge protocol's get_related_entities takes no limit or user, and answers with the Entities alone. */
    @Override
    public CompletableFuture<RelatedEntityList> getRelatedEntities(RelatedEntityLookup lookup) {
        if (lookup.userId() != null) {
            return userNotSupported("getRelatedEntities");
        }
        if (lookup.limit() != null) {
            return bridge.restOnlyPart("getRelatedEntities", "limit");
        }
        return bridge.call(
                "getRelatedEntities",
                "get_related_entities",
                () -> new RelatedEntities(lookup.entityId(), lookup.relationshipType(), lookup.depth()),
                BridgeEntity[].class,
                entities -> new RelatedEntityList(
                        EntityWire.entities(entities).stream()
                                .map(entity -> new RelatedEntity(entity, null))
                                .toList(),
                        false));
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

    private <T> CompletableFuture<T> userNotSupported(String operation) {
        return bridge.notSupported(operation, UserScope.notSupportedOnTheBridge(operation));
    }

    private record SearchEntities(String query, int limit) {}

    private record AddEntity(
            String name, @JsonProperty("entity_type") String entityType, String type, String description) {}

    private record EntityName(String name) {}

    private record ListEntitiesRequest(String type, Integer limit) {}

    private record EntityRequest(@JsonProperty("entity_id") UUID entityId) {}

    private record UpdateEntity(@JsonProperty("entity_id") UUID entityId, String name, String description) {}

    private record EntityFeedback(
            @JsonProperty("entity_id") UUID entityId,
            @JsonProperty("user_score") double userScore,
            boolean confirmed) {}

    private record FeedbackResponse(UUID id, Boolean updated) {}

    private record MentionResponse(
            @JsonProperty("conversation_id") UUID conversationId,
            @JsonProperty("message_id") UUID messageId,
            String content,
            String timestamp) {}

    private record HistoryResponse(
            @JsonProperty("entity_id") UUID entityId, List<MentionResponse> mentions) {}

    private record SourceAndTarget(
            @JsonProperty("source_id") UUID sourceId,
            @JsonProperty("target_id") UUID targetId) {}

    private record MergeResponse(
            @JsonProperty("source_id") UUID sourceId,
            @JsonProperty("target_id") UUID targetId,
            String status) {}

    private record Empty() {}

    private record GraphResponse(List<EntityGraphNode> nodes, List<EntityGraphEdge> edges) {}

    private record AddRelationship(
            @JsonProperty("source_id") UUID sourceId,
            @JsonProperty("target_id") UUID targetId,
            @JsonProperty("relationship_type") String relationshipType,
            Map<String, ?> properties) {}

    private record MergeDuplicates(
            @JsonProperty("source_id") UUID sourceId,
            @JsonProperty("target_id") UUID targetId,
            @JsonProperty("canonical_name") String canonicalName) {}

    private static Map<String, ?> nullIfEmpty(Map<String, ?> properties) {
        return properties.isEmpty() ? null : properties;
    }

    private record RelationshipResponse(
            String id,
            @JsonProperty("source_id") UUID sourceId,
            @JsonProperty("target_id") UUID targetId,
            @JsonProperty("relationship_type") String relationshipType) {}

    private record RelatedEntities(
            @JsonProperty("entity_id") UUID entityId,
            @JsonProperty("relationship_type") String relationshipType,
            int depth) {}

    private record AddPreference(String category, String preference, String context) {}

    private record SearchPreferences(String query, String category, int limit) {}

    private record AddFact(String subject, String predicate, String obj) {}
}
