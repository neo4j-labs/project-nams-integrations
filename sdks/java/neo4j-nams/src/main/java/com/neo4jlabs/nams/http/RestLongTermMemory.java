package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.RestCalls.instant;
import static com.neo4jlabs.nams.http.RestCalls.nullToEmpty;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.entity.BulkEntitiesResult;
import com.neo4jlabs.nams.entity.BulkEntityOutcome;
import com.neo4jlabs.nams.entity.BulkRelationshipOutcome;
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
import com.neo4jlabs.nams.entity.EntityResolution;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.entity.ExpandedEdge;
import com.neo4jlabs.nams.entity.ExpandedGraph;
import com.neo4jlabs.nams.entity.ExpandedNode;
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
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.http.EntityWire.RestEntity;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Long-term memory over the hosted REST API. */
final class RestLongTermMemory implements LongTermMemory {
    /** The most hops the service walks from an Entity or another node. */
    private static final int MAX_DEPTH = 3;

    private final RestCalls rest;

    RestLongTermMemory(RestCalls rest) {
        this.rest = rest;
    }

    @Override
    public CompletableFuture<List<Entity>> searchEntities(EntitySearch search) {
        var body = new SearchEntitiesRequest(search.query(), search.limit(), search.type(), search.userId());
        return rest.post(
                "searchEntities",
                "/entities/search",
                Map.of(),
                body,
                EntitiesResponse.class,
                response -> EntityWire.entities(response.entities()));
    }

    /**
     * A merge returns the canonical Entity's identity without its name or type, so that Entity is read,
     * with its resolution.
     */
    @Override
    public CompletableFuture<Entity> addEntity(NewEntity entity) {
        var calls = new CancelForwarding();
        return calls.of(calls.track(rest.post(
                        "addEntity",
                        "/entities",
                        Map.of(),
                        AddEntityRequest.of(entity),
                        CreatedEntity.class,
                        created -> created))
                .thenCompose(created -> {
                    if (!"merged".equals(created.resolution())) {
                        return CompletableFuture.completedFuture(new RestEntity(
                                        created.id(),
                                        created.name(),
                                        created.type(),
                                        created.description(),
                                        created.createdAt(),
                                        null,
                                        created.userId(),
                                        null,
                                        null)
                                .entity());
                    }
                    var merged = created.mergedInto() != null ? created.mergedInto() : created.id();
                    var resolution = new EntityResolution(created.resolution(), merged, created.confidence());
                    return calls.track(getEntity(merged, entity.userId()))
                            .exceptionally(failure -> {
                                var cause = failure instanceof CompletionException && failure.getCause() != null
                                        ? failure.getCause()
                                        : failure;
                                if (cause instanceof MemoryServiceException service && service.statusCode() == 404) {
                                    return new Entity(
                                            merged,
                                            entity.name(),
                                            entity.type(),
                                            null,
                                            null,
                                            null,
                                            null,
                                            entity.userId(),
                                            null,
                                            null);
                                }
                                throw failure instanceof CompletionException completion
                                        ? completion
                                        : new CompletionException(failure);
                            })
                            .thenApply(found -> withResolution(found, resolution));
                }));
    }

    @Override
    public CompletableFuture<BulkEntitiesResult> bulkAddEntities(List<NewEntity> entities) {
        Objects.requireNonNull(entities, "entities");
        return rest.post(
                "bulkAddEntities",
                "/entities/bulk",
                Map.of(),
                new BulkEntitiesRequest(
                        entities.stream().map(AddEntityRequest::of).toList()),
                BulkEntitiesResponse.class,
                BulkEntitiesResponse::read);
    }

    @Override
    public CompletableFuture<Optional<Entity>> getEntityByName(EntityLookup lookup) {
        var path = new StringBuilder("/entities/by-name?name={name}");
        var variables = new HashMap<String, Object>();
        variables.put("name", lookup.name());
        if (lookup.type() != null) {
            path.append("&type={type}");
            variables.put("type", lookup.type());
        }
        return rest.get(
                "getEntityByName",
                UserScope.path(path.toString(), lookup.userId()),
                UserScope.variables(variables, lookup.userId()),
                EntitiesResponse.class,
                response -> EntityWire.entities(response.entities()).stream().findFirst());
    }

    @Override
    public CompletableFuture<EntityPage> listEntities(ListEntities request) {
        var query = new Query();
        query.add("type", request.type());
        query.add("limit", request.limit());
        query.add("userId", request.userId());
        query.add("sort", request.sort() == null ? null : request.sort().wireValue());
        query.add("order", request.order() == null ? null : request.order().wireValue());
        query.add("cursor", request.cursor() == null || request.cursor().isEmpty() ? null : request.cursor());
        query.add("from", request.from());
        query.add("to", request.to());
        return rest.get(
                "listEntities",
                query.path("/entities"),
                query.variables(),
                EntitiesResponse.class,
                response -> new EntityPage(EntityWire.entities(response.entities()), response.nextCursor()));
    }

    @Override
    public CompletableFuture<Entity> getEntity(UUID entityId, String userId) {
        UserScope.requireNotBlank(userId);
        return rest.get(
                "getEntity",
                UserScope.path("/entities/{entityId}", userId),
                UserScope.variables(Map.of("entityId", entityId), userId),
                RestEntity.class,
                RestEntity::entity);
    }

    @Override
    public CompletableFuture<Void> deleteEntity(UUID entityId) {
        return rest.delete("deleteEntity", "/entities/{entityId}", Map.of("entityId", entityId), null, ignored -> null);
    }

    @Override
    public CompletableFuture<Entity> updateEntity(UUID entityId, EntityUpdate update) {
        return rest.put(
                "updateEntity",
                "/entities/{entityId}",
                Map.of("entityId", entityId),
                new UpdateEntityRequest(update.name(), update.description()),
                EntityEnvelope.class,
                EntityEnvelope::read);
    }

    @Override
    public CompletableFuture<EntityFeedbackResult> setEntityFeedback(
            UUID entityId, double userScore, boolean confirmed) {
        return rest.put(
                "setEntityFeedback",
                "/entities/{entityId}/feedback",
                Map.of("entityId", entityId),
                new FeedbackRequest(userScore, confirmed),
                FeedbackResponse.class,
                response -> new EntityFeedbackResult(
                        response.id(), Objects.requireNonNull(response.updated(), "updated is required")));
    }

    /** The service sends each mention's time as {@code createdAt}. */
    @Override
    public CompletableFuture<EntityHistory> getEntityHistory(UUID entityId, String userId) {
        UserScope.requireNotBlank(userId);
        return rest.get(
                "getEntityHistory",
                UserScope.path("/entities/{entityId}/history", userId),
                UserScope.variables(Map.of("entityId", entityId), userId),
                HistoryResponse.class,
                response -> new EntityHistory(
                        response.entityId(),
                        nullToEmpty(response.mentions()).stream()
                                .map(mention -> new EntityMention(
                                        mention.conversationId(),
                                        mention.messageId(),
                                        mention.content(),
                                        instant(
                                                mention.createdAt() != null
                                                        ? mention.createdAt()
                                                        : mention.timestamp())))
                                .toList()));
    }

    @Override
    public CompletableFuture<EntityMergeResult> mergeEntities(UUID sourceId, UUID targetId) {
        return rest.post(
                "mergeEntities",
                "/entities/{sourceId}/merge",
                Map.of("sourceId", sourceId),
                new MergeRequest(targetId),
                MergeResponse.class,
                response -> new EntityMergeResult(response.sourceId(), response.targetId(), response.status()));
    }

    /** The service names an edge's endpoints {@code sourceId} and {@code targetId}. */
    @Override
    public CompletableFuture<EntityGraph> getEntityGraph(GetEntityGraph request) {
        var query = new Query();
        query.add("limit", request.limit());
        query.add("userId", request.userId());
        query.add("type", request.type());
        query.add("from", request.from());
        query.add("to", request.to());
        return rest.get(
                "getEntityGraph", query.path("/entities/graph"), query.variables(), GraphResponse.class, response -> {
                    var nodes = nullToEmpty(response.nodes()).stream()
                            .map(node -> new EntityGraphNode(node.id(), node.name(), node.type()))
                            .toList();
                    var edges = nullToEmpty(response.edges()).stream()
                            .map(edge -> new EntityGraphEdge(
                                    edge.id(),
                                    edge.sourceId() != null ? edge.sourceId() : edge.source(),
                                    edge.targetId() != null ? edge.targetId() : edge.target(),
                                    edge.type()))
                            .toList();
                    return new EntityGraph(nodes, edges, Boolean.TRUE.equals(response.truncated()));
                });
    }

    @Override
    public CompletableFuture<Long> countEntities(String userId) {
        UserScope.requireNotBlank(userId);
        return rest.get(
                "countEntities",
                UserScope.path("/entities/count", userId),
                UserScope.variables(Map.of(), userId),
                CountResponse.class,
                response -> Objects.requireNonNull(response.count(), "count is required"));
    }

    /** Query parameters in the order they are added; a null value is not sent. */
    private static final class Query {
        private final StringBuilder query = new StringBuilder();
        private final Map<String, Object> variables = new HashMap<>();

        void add(String name, Object value) {
            if (value != null) {
                query.append('&').append(name).append("={").append(name).append('}');
                variables.put(name, value instanceof Instant instant ? instant.toString() : value);
            }
        }

        String path(String base) {
            return query.isEmpty() ? base : base + "?" + query.substring(1);
        }

        Map<String, Object> variables() {
            return variables;
        }
    }

    @Override
    public CompletableFuture<Relationship> addRelationship(NewRelationship relationship) {
        RelationshipConfidence.requireAccepted(relationship.confidence());
        return rest.post(
                "addRelationship",
                "/relationships",
                Map.of(),
                new AddRelationshipRequest(
                        relationship.sourceId(),
                        relationship.targetId(),
                        relationship.relationshipType(),
                        relationship.confidence(),
                        relationship.properties().isEmpty() ? null : relationship.properties(),
                        relationship.userId()),
                RelationshipResponse.class,
                response -> new Relationship(
                        response.id(),
                        response.sourceId(),
                        response.targetId(),
                        response.relationshipType(),
                        response.predicate() == null || response.predicate().isEmpty() ? null : response.predicate(),
                        response.confidence(),
                        response.created()));
    }

    @Override
    public CompletableFuture<BulkRelationshipsResult> bulkAddRelationships(List<NewRelationship> relationships) {
        Objects.requireNonNull(relationships, "relationships");
        RelationshipConfidence.requireEachAccepted(relationships);
        return rest.post(
                "bulkAddRelationships",
                "/relationships/bulk",
                Map.of(),
                new BulkRelationshipsRequest(relationships.stream()
                        .map(relationship -> new AddRelationshipRequest(
                                relationship.sourceId(),
                                relationship.targetId(),
                                relationship.relationshipType(),
                                relationship.confidence(),
                                relationship.properties().isEmpty() ? null : relationship.properties(),
                                relationship.userId()))
                        .toList()),
                BulkRelationshipsResponse.class,
                BulkRelationshipsResponse::read);
    }

    @Override
    public CompletableFuture<ExpandedGraph> expandGraph(GraphExpansion expansion) {
        if (expansion.depth() != null && (expansion.depth() < 1 || expansion.depth() > MAX_DEPTH)) {
            throw new IllegalArgumentException(
                    "expandGraph needs a depth from 1 to 3 on the REST transport: NAMS requires it");
        }
        return rest.post(
                "expandGraph",
                "/graph/expand",
                Map.of(),
                new ExpandRequest(expansion.nodeId(), expansion.loadedIds(), expansion.depth(), expansion.userId()),
                ExpandResponse.class,
                ExpandResponse::read);
    }

    @Override
    public CompletableFuture<RelatedEntityList> getRelatedEntities(RelatedEntityLookup lookup) {
        if (lookup.depth() < 1 || lookup.depth() > MAX_DEPTH) {
            throw new IllegalArgumentException(
                    "getRelatedEntities needs a depth from 1 to 3 on the REST transport: NAMS requires it");
        }
        var path = new StringBuilder("/entities/{entityId}/related?depth={depth}");
        var variables = new HashMap<String, Object>();
        variables.put("entityId", lookup.entityId());
        variables.put("depth", lookup.depth());
        if (lookup.relationshipType() != null) {
            path.append("&relationshipType={relationshipType}");
            variables.put("relationshipType", lookup.relationshipType());
        }
        if (lookup.limit() != null) {
            path.append("&limit={limit}");
            variables.put("limit", lookup.limit());
        }
        return rest.get(
                "getRelatedEntities",
                UserScope.path(path.toString(), lookup.userId()),
                UserScope.variables(variables, lookup.userId()),
                RelatedEntitiesResponse.class,
                RelatedEntitiesResponse::read);
    }

    /**
     * NAMS has no name in a merge, so the name is set with a PUT on the Entity that the merge returns: the one that
     * remains, which may not be the target.
     */
    @Override
    public CompletableFuture<Entity> mergeDuplicateEntities(UUID sourceId, UUID targetId, String canonicalName) {
        var calls = new CancelForwarding();
        var merged = calls.track(rest.post(
                "mergeDuplicateEntities",
                "/entities/{sourceId}/merge",
                Map.of("sourceId", sourceId),
                new MergeRequest(targetId),
                EntityEnvelope.class,
                EntityEnvelope::read));
        if (canonicalName == null) {
            return merged;
        }
        return calls.of(merged.thenCompose(
                remaining -> calls.track(updateEntity(remaining.id(), new EntityUpdate(canonicalName, null)))));
    }

    @Override
    public CompletableFuture<Preference> addPreference(NewPreference preference) {
        return rest.notSupported("addPreference");
    }

    @Override
    public CompletableFuture<List<Preference>> searchPreferences(PreferenceSearch search) {
        return rest.notSupported("searchPreferences");
    }

    @Override
    public CompletableFuture<Fact> addFact(String subject, String predicate, String object) {
        return rest.notSupported("addFact");
    }

    private record SearchEntitiesRequest(String query, int limit, String type, String userId) {}

    private record EntitiesResponse(
            List<RestEntity> entities,
            @JsonProperty("next_cursor") String nextCursor) {}

    private record CountResponse(Long count) {}

    private record RestRelatedEntity(
            UUID id,
            String name,
            String type,
            String description,
            String createdAt,
            String userId,
            Double confidence,
            String sourceStage,
            Integer hops) {
        RelatedEntity related() {
            return new RelatedEntity(
                    new Entity(
                            id,
                            name,
                            type,
                            description,
                            instant(createdAt),
                            null,
                            null,
                            userId == null || userId.isEmpty() ? null : userId,
                            confidence,
                            sourceStage),
                    hops);
        }
    }

    private record RelatedEntitiesResponse(List<RestRelatedEntity> entities, boolean truncated) {
        RelatedEntityList read() {
            return new RelatedEntityList(
                    nullToEmpty(entities).stream()
                            .map(entity ->
                                    Objects.requireNonNull(entity, "entity").related())
                            .toList(),
                    truncated);
        }
    }

    private record AddEntityRequest(
            String name, String type, String description, Map<String, String> properties, String userId) {
        static AddEntityRequest of(NewEntity entity) {
            return new AddEntityRequest(
                    entity.name(),
                    entity.type(),
                    entity.description(),
                    entity.properties().isEmpty() ? null : entity.properties(),
                    entity.userId());
        }
    }

    private record BulkEntitiesRequest(List<AddEntityRequest> entities) {}

    private record BulkEntityResponse(
            int index,
            String name,
            String type,
            UUID id,
            String resolution,
            @JsonProperty("merged_into") UUID mergedInto,
            @JsonProperty("duplicate_of") UUID duplicateOf,
            String userId,
            String error) {
        BulkEntityOutcome outcome() {
            return new BulkEntityOutcome(
                    index,
                    name,
                    type,
                    id,
                    resolution,
                    mergedInto,
                    duplicateOf,
                    userId == null || userId.isEmpty() ? null : userId,
                    error);
        }
    }

    private record BulkEntitiesResponse(
            int created,
            int merged,
            @JsonProperty("review_pending") int reviewPending,
            int failed,
            List<BulkEntityResponse> results) {
        BulkEntitiesResult read() {
            return new BulkEntitiesResult(
                    created,
                    merged,
                    reviewPending,
                    failed,
                    nullToEmpty(results).stream()
                            .map(result ->
                                    Objects.requireNonNull(result, "result").outcome())
                            .toList());
        }
    }

    private record BulkRelationshipsRequest(List<AddRelationshipRequest> relationships) {}

    private record BulkRelationshipResponse(
            int index,
            String id,
            UUID sourceId,
            UUID targetId,
            String relationshipType,
            String predicate,
            Double confidence,
            Boolean created,
            String error) {
        /** The service leaves out {@code created} for a relationship that it did not create. */
        BulkRelationshipOutcome outcome() {
            return new BulkRelationshipOutcome(
                    index,
                    id,
                    sourceId,
                    targetId,
                    relationshipType,
                    predicate == null || predicate.isEmpty() ? null : predicate,
                    confidence,
                    Boolean.TRUE.equals(created),
                    error);
        }
    }

    private record BulkRelationshipsResponse(
            int created, int reasserted, int failed, List<BulkRelationshipResponse> results) {
        BulkRelationshipsResult read() {
            return new BulkRelationshipsResult(
                    created,
                    reasserted,
                    failed,
                    nullToEmpty(results).stream()
                            .map(result ->
                                    Objects.requireNonNull(result, "result").outcome())
                            .toList());
        }
    }

    private record ExpandRequest(String nodeId, List<String> loadedIds, Integer depth, String userId) {}

    private record ExpandNodeResponse(String id, List<String> labels, Map<String, Object> properties) {
        ExpandedNode node() {
            return new ExpandedNode(id, labels, properties == null ? Map.of() : JsonValues.object(properties));
        }
    }

    private record ExpandEdgeResponse(
            String id,
            String sourceId,
            String targetId,
            String type,
            String legacyType,
            double confidence,
            String method,
            String predicate,
            int sourceMessageCount) {
        ExpandedEdge edge() {
            return new ExpandedEdge(
                    id, sourceId, targetId, type, legacyType, confidence, method, predicate, sourceMessageCount);
        }
    }

    private record ExpandTruncation(int shown, int total) {}

    private record ExpandResponse(
            List<ExpandNodeResponse> nodes, List<ExpandEdgeResponse> edges, ExpandTruncation truncated) {
        ExpandedGraph read() {
            int shown = truncated == null ? 0 : truncated.shown();
            int total = truncated == null ? 0 : truncated.total();
            return new ExpandedGraph(
                    nullToEmpty(nodes).stream()
                            .map(node -> Objects.requireNonNull(node, "node").node())
                            .toList(),
                    nullToEmpty(edges).stream()
                            .map(edge -> Objects.requireNonNull(edge, "edge").edge())
                            .toList(),
                    total > shown,
                    total,
                    shown);
        }
    }

    private record UpdateEntityRequest(String name, String description) {}

    private record FeedbackRequest(double userScore, boolean confirmed) {}

    private record FeedbackResponse(UUID id, Boolean updated) {}

    private record MentionResponse(
            UUID conversationId, UUID messageId, String content, String createdAt, String timestamp) {}

    private record HistoryResponse(UUID entityId, List<MentionResponse> mentions) {}

    private record MergeRequest(UUID targetId) {}

    /** A merge or an update answers with the Entity under {@code entity}. */
    private record EntityEnvelope(RestEntity entity) {
        Entity read() {
            return Objects.requireNonNull(entity, "entity is required").entity();
        }
    }

    private record MergeResponse(UUID sourceId, UUID targetId, String status) {}

    private record NodeResponse(UUID id, String name, String type) {}

    private record EdgeResponse(String id, UUID sourceId, UUID targetId, UUID source, UUID target, String type) {}

    private record GraphResponse(List<NodeResponse> nodes, List<EdgeResponse> edges, Boolean truncated) {}

    private record AddRelationshipRequest(
            UUID sourceId,
            UUID targetId,
            String relationshipType,
            Double confidence,
            Map<String, ?> properties,
            String userId) {}

    private record RelationshipResponse(
            String id,
            UUID sourceId,
            UUID targetId,
            String relationshipType,
            String predicate,
            Double confidence,
            Boolean created) {}

    private static Entity withResolution(Entity found, EntityResolution resolution) {
        return new Entity(
                found.id(),
                found.name(),
                found.type(),
                found.description(),
                found.createdAt(),
                found.relationships(),
                resolution,
                found.userId(),
                found.confidence(),
                found.sourceStage());
    }

    private record CreatedEntity(
            UUID id,
            String name,
            String type,
            String description,
            String createdAt,
            String resolution,
            @JsonProperty("merged_into") UUID mergedInto,
            Double confidence,
            String userId) {}
}
