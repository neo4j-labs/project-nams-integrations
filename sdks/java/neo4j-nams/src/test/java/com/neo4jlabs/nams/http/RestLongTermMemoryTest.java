package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.http.RestShortTermMemoryTest.rest;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.entity.BulkRelationshipOutcome;
import com.neo4jlabs.nams.entity.BulkRelationshipsResult;
import com.neo4jlabs.nams.entity.Entity;
import com.neo4jlabs.nams.entity.EntityGraph;
import com.neo4jlabs.nams.entity.EntityGraphEdge;
import com.neo4jlabs.nams.entity.EntityGraphNode;
import com.neo4jlabs.nams.entity.EntityHistory;
import com.neo4jlabs.nams.entity.EntityLookup;
import com.neo4jlabs.nams.entity.EntityMention;
import com.neo4jlabs.nams.entity.EntityMergeResult;
import com.neo4jlabs.nams.entity.EntityRelationship;
import com.neo4jlabs.nams.entity.EntityResolution;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.entity.ExpandedGraph;
import com.neo4jlabs.nams.entity.GetEntityGraph;
import com.neo4jlabs.nams.entity.GraphExpansion;
import com.neo4jlabs.nams.entity.ListEntities;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.entity.NewRelationship;
import com.neo4jlabs.nams.entity.RelatedEntityLookup;
import com.neo4jlabs.nams.entity.Relationship;
import com.neo4jlabs.nams.exception.ExternalDatabaseException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** Long-term memory over REST: the route, query, and body of each operation, and its response mapping. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class RestLongTermMemoryTest {
    private static final UUID ENTITY = UUID.fromString("5f1d0c3a-3c0e-4f43-9a65-8b8f2a6f4a10");
    private static final UUID OTHER = UUID.fromString("0e8b6c63-1b9a-4b55-9c1e-6a0f41d2f6aa");
    private static final String ACME = """
            {"id":"5f1d0c3a-3c0e-4f43-9a65-8b8f2a6f4a10","name":"Acme","type":"organization",
             "description":"A company","createdAt":"2026-11-09T10:00:00Z","userId":""}
            """;

    @Test
    void addEntityPostsTheNameTypeAndDescription(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/entities"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody(ACME)));

        var entity = await(rest(server).longTerm().addEntity(new NewEntity("Acme", "organization", "A company", null)));

        assertThat(entity)
                .usingRecursiveComparison()
                .isEqualTo(new Entity(
                        ENTITY, "Acme", "organization", "A company", Instant.parse("2026-11-09T10:00:00Z"), null));
        verify(postRequestedFor(urlEqualTo("/v1/entities")).withRequestBody(equalToJson("""
                {"name":"Acme","type":"organization","description":"A company"}
                """)));
    }

    @Test
    void addEntityReadsTheEntityThatTheServiceMergedTheNewOneInto(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/entities")).willReturn(okJson("""
                {"id":"%s","resolution":"merged","merged_into":"%s","confidence":0.97}
                """.formatted(OTHER, ENTITY))));
        stubFor(get(urlEqualTo("/v1/entities/" + ENTITY)).willReturn(okJson(ACME)));

        var entity = await(rest(server).longTerm().addEntity(new NewEntity("ACME Inc", "organization", null, null)));

        assertThat(entity.id()).isEqualTo(ENTITY);
        assertThat(entity.name()).isEqualTo("Acme");
        assertThat(entity.getResolution()).contains(new EntityResolution("merged", ENTITY, 0.97));
    }

    @Test
    void addEntityFallsBackToTheRequestWhenTheMergedEntityIsGone(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/entities")).willReturn(okJson("""
                {"id":"%s","resolution":"merged","merged_into":"%s"}
                """.formatted(OTHER, ENTITY))));
        stubFor(get(urlEqualTo("/v1/entities/" + ENTITY)).willReturn(notFound()));

        var entity = await(rest(server).longTerm().addEntity(new NewEntity("ACME Inc", "Organization", null, null)));

        assertThat(entity)
                .usingRecursiveComparison()
                .isEqualTo(new Entity(
                        ENTITY,
                        "ACME Inc",
                        "Organization",
                        null,
                        null,
                        null,
                        new EntityResolution("merged", ENTITY, null),
                        null,
                        null,
                        null));
    }

    @Test
    void addEntityReadsTheMergedEntityInTheSameUsersMemory(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/entities")).willReturn(okJson("""
                {"id":"%s","resolution":"merged","merged_into":"%s"}
                """.formatted(OTHER, ENTITY))));
        stubFor(get(urlEqualTo("/v1/entities/" + ENTITY + "?userId=alice")).willReturn(notFound()));

        var entity = await(rest(server).longTerm().addEntity(new NewEntity("ACME Inc", "organization", null, "alice")));

        verify(getRequestedFor(urlEqualTo("/v1/entities/" + ENTITY + "?userId=alice")));
        assertThat(entity.userId()).isEqualTo("alice");
    }

    @Test
    void addEntityReportsNoResolutionForACreatedAnswer(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/entities"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":"%s","name":"Acme","type":"organization","resolution":"review_pending","duplicate_of":"%s"}
                        """.formatted(ENTITY, OTHER))));

        var entity = await(rest(server).longTerm().addEntity(new NewEntity("Acme", "organization", null, null)));

        assertThat(entity.getResolution()).isEmpty();
        verify(0, getRequestedFor(urlEqualTo("/v1/entities/" + OTHER)));
    }

    @Test
    void searchEntitiesReadsTheCreationTime(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/entities/search")).willReturn(okJson("{\"entities\":[" + ACME + "]}")));

        assertThat(await(rest(server).longTerm().searchEntities(new EntitySearch("Acme", null, 10, null))))
                .singleElement()
                .satisfies(entity -> assertThat(entity.createdAt()).isEqualTo(Instant.parse("2026-11-09T10:00:00Z")));
    }

    @Test
    void getEntityByNameReadsTheBestMatch(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/entities/by-name?name=Acme%20Inc")).willReturn(okJson("""
                {"entities":[%s,{"id":"%s","name":"Acme Labs","type":"organization"}]}
                """.formatted(ACME, OTHER))));
        stubFor(get(urlEqualTo("/v1/entities/by-name?name=Nobody")).willReturn(okJson("{\"entities\":[]}")));

        assertThat(await(rest(server).longTerm().getEntityByName(new EntityLookup("Acme Inc", null, null))))
                .hasValueSatisfying(entity -> assertThat(entity.id()).isEqualTo(ENTITY));
        assertThat(await(rest(server).longTerm().getEntityByName(new EntityLookup("Nobody", null, null))))
                .isEmpty();
    }

    @Test
    void getEntityReadsItsRelationships(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/entities/" + ENTITY)).willReturn(okJson("""
                {"id":"%s","name":"Acme","type":"organization","relationships":[
                  {"id":"rel-1","relationshipType":"EMPLOYS","relType":"EMPLOYS","direction":"out",
                   "targetId":"%s","targetName":"Alice","targetType":"person"},
                  {"id":"rel-2","relType":"LOCATED_IN","targetId":"%s"}]}
                """.formatted(ENTITY, OTHER, OTHER))));

        var entity = await(rest(server).longTerm().getEntity(ENTITY, null));

        assertThat(entity.relationships())
                .containsExactly(
                        new EntityRelationship("rel-1", "EMPLOYS", OTHER, "Alice", "out"),
                        new EntityRelationship("rel-2", "LOCATED_IN", OTHER, null));
    }

    @Test
    void listEntitiesSendsTheTypeAndLimitWhenGiven(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/entities?type=organization&limit=5"))
                .willReturn(okJson("{\"entities\":[" + ACME + "]}")));
        stubFor(get(urlEqualTo("/v1/entities")).willReturn(okJson("{\"entities\":[]}")));

        assertThat(await(rest(server).longTerm().listEntities(new ListEntities("organization", 5, null)))
                        .entities())
                .hasSize(1);
        assertThat(await(rest(server).longTerm().listEntities(new ListEntities(null, null, null)))
                        .entities())
                .isEmpty();
    }

    @Test
    void deleteEntityDeletesTheEntity(WireMockRuntimeInfo server) {
        stubFor(delete(urlEqualTo("/v1/entities/" + ENTITY)).willReturn(okJson("{\"status\":\"deleted\"}")));

        assertThat(await(rest(server).longTerm().deleteEntity(ENTITY))).isNull();

        verify(deleteRequestedFor(urlEqualTo("/v1/entities/" + ENTITY)));
    }

    @Test
    void getEntityHistoryReadsTheMentionTimes(WireMockRuntimeInfo server) {
        var conversation = UUID.randomUUID();
        var message = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/entities/" + ENTITY + "/history"))
                .willReturn(okJson("""
                {"entityId":"%s","mentions":[{"conversationId":"%s","messageId":"%s","role":"user",
                  "content":"Acme rocks","createdAt":"2026-11-09T10:00:00Z"}]}
                """.formatted(ENTITY, conversation, message))));

        assertThat(await(rest(server).longTerm().getEntityHistory(ENTITY, null)))
                .isEqualTo(new EntityHistory(
                        ENTITY,
                        List.of(new EntityMention(
                                conversation, message, "Acme rocks", Instant.parse("2026-11-09T10:00:00Z")))));
    }

    @Test
    void mergeEntitiesPostsTheTargetToTheSource(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/entities/" + OTHER + "/merge")).willReturn(okJson("""
                {"sourceId":"%s","targetId":"%s","status":"merged"}
                """.formatted(OTHER, ENTITY))));

        assertThat(await(rest(server).longTerm().mergeEntities(OTHER, ENTITY)))
                .isEqualTo(new EntityMergeResult(OTHER, ENTITY, "merged"));
        verify(postRequestedFor(urlEqualTo("/v1/entities/" + OTHER + "/merge"))
                .withRequestBody(equalToJson("{\"targetId\":\"%s\"}".formatted(ENTITY))));
    }

    @Test
    void mergeDuplicateEntitiesFailsWithThePutsErrorAndUndoesNothing(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/entities/" + OTHER + "/merge"))
                .willReturn(okJson("""
                {"status":"merged","sourceId":"%s","targetId":"%s","entity":%s}
                """.formatted(OTHER, ENTITY, ACME))));
        stubFor(put(urlEqualTo("/v1/entities/" + ENTITY))
                .willReturn(aResponse()
                        .withStatus(424)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"external_db_error\"}")));

        var future = rest(server).longTerm().mergeDuplicateEntities(OTHER, ENTITY, "Acme Corp");

        assertThat(catchThrowable(() -> await(future)))
                .isInstanceOfSatisfying(ExternalDatabaseException.class, failure -> {
                    assertThat(failure.statusCode()).isEqualTo(424);
                    assertThat(failure.code()).contains("external_db_error");
                });
        verify(1, postRequestedFor(urlEqualTo("/v1/entities/" + OTHER + "/merge")));
        verify(1, putRequestedFor(urlEqualTo("/v1/entities/" + ENTITY)).withRequestBody(equalToJson("""
                {"name":"Acme Corp"}
                """)));
        assertThat(getAllServeEvents()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 4})
    void getRelatedEntitiesRefusesADepthThatNamsDoesNotWalkBeforeAnyRequest(int depth, WireMockRuntimeInfo server) {
        var longTerm = rest(server).longTerm();
        var lookup = new RelatedEntityLookup(ENTITY, null, depth, null, null);

        assertThat(catchThrowable(() -> longTerm.getRelatedEntities(lookup)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("getRelatedEntities needs a depth from 1 to 3 on the REST transport: NAMS requires it");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 4})
    void expandGraphRefusesADepthThatNamsDoesNotWalkBeforeAnyRequest(int depth, WireMockRuntimeInfo server) {
        var longTerm = rest(server).longTerm();
        var expansion = new GraphExpansion(ENTITY.toString(), null, depth, null);

        assertThat(catchThrowable(() -> longTerm.expandGraph(expansion)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("expandGraph needs a depth from 1 to 3 on the REST transport: NAMS requires it");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @Test
    void expandGraphSendsNoDepthWhenNoneIsGiven(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/graph/expand"))
                .willReturn(
                        okJson("{\"nodes\":[],\"edges\":[],\"truncated\":{\"nodeId\":\"%s\",\"shown\":0,\"total\":0}}"
                                .formatted(ENTITY))));

        var graph = await(rest(server).longTerm().expandGraph(new GraphExpansion(ENTITY.toString(), null, null, null)));

        assertThat(graph).isEqualTo(new ExpandedGraph(List.of(), List.of(), false, 0, 0));
        verify(postRequestedFor(urlEqualTo("/v1/graph/expand"))
                .withRequestBody(equalToJson("{\"nodeId\":\"%s\",\"loadedIds\":[]}".formatted(ENTITY))));
    }

    @Test
    void bulkAddRelationshipsReadsTheOutcomeOfAnItemSentWithoutEndpoints(WireMockRuntimeInfo server) {
        var refused = "sourceId, targetId, and relationshipType are required";
        stubFor(post(urlEqualTo("/v1/relationships/bulk")).willReturn(okJson("""
                        {"created":0,"reasserted":0,"failed":1,
                         "results":[{"index":0,"sourceId":"","targetId":"","error":"%s"}]}""".formatted(refused))));

        var result = await(rest(server)
                .longTerm()
                .bulkAddRelationships(List.of(new NewRelationship(null, null, null, null, null, null))));

        assertThat(result)
                .isEqualTo(new BulkRelationshipsResult(
                        0,
                        0,
                        1,
                        List.of(new BulkRelationshipOutcome(0, null, null, null, null, null, null, false, refused))));
    }

    @Test
    void getRelatedEntitiesFailsWithTheServicesNotFound(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/entities/" + ENTITY + "/related?depth=1&userId=alice"))
                .willReturn(aResponse()
                        .withStatus(404)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"entity not found\"}")));

        var future =
                rest(server).longTerm().getRelatedEntities(new RelatedEntityLookup(ENTITY, null, 1, null, "alice"));

        assertThat(catchThrowable(() -> await(future)))
                .isInstanceOfSatisfying(MemoryServiceException.class, failure -> {
                    assertThat(failure.statusCode()).isEqualTo(404);
                    assertThat(failure.code()).contains("entity not found");
                });
    }

    @Test
    void getEntityGraphReadsTheEdgeEndpoints(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/entities/graph"))
                .willReturn(okJson("""
                {"nodes":[{"id":"%s","name":"Acme","type":"organization","confidence":0.9}],
                 "edges":[{"id":"%s|EMPLOYS|%s","sourceId":"%s","targetId":"%s","type":"EMPLOYS"}],"truncated":false}
                """.formatted(ENTITY, ENTITY, OTHER, ENTITY, OTHER))));

        var graph = await(rest(server).longTerm().getEntityGraph(new GetEntityGraph(null)));

        assertThat(graph)
                .isEqualTo(new EntityGraph(
                        List.of(new EntityGraphNode(ENTITY, "Acme", "organization")),
                        List.of(new EntityGraphEdge(ENTITY + "|EMPLOYS|" + OTHER, ENTITY, OTHER, "EMPLOYS"))));
    }

    @Test
    void addRelationshipPostsTheEndpointsAndType(WireMockRuntimeInfo server) {
        var relationship = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/relationships"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":"%s","sourceId":"%s","targetId":"%s","relationshipType":"EMPLOYS",\
                        "predicate":"","confidence":1,"created":false}
                        """.formatted(relationship, ENTITY, OTHER))));

        assertThat(await(rest(server)
                        .longTerm()
                        .addRelationship(new NewRelationship(ENTITY, OTHER, "EMPLOYS", null, Map.of(), null))))
                .isEqualTo(new Relationship(relationship.toString(), ENTITY, OTHER, "EMPLOYS", null, 1.0, false));
        verify(postRequestedFor(urlEqualTo("/v1/relationships"))
                .withRequestBody(equalToJson("""
                {"sourceId":"%s","targetId":"%s","relationshipType":"EMPLOYS"}
                """.formatted(ENTITY, OTHER))));
    }

    @Test
    void addRelationshipPostsItsProperties(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/relationships"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":"%s","sourceId":"%s","targetId":"%s","relationshipType":"EMPLOYS","created":true}
                        """.formatted(UUID.randomUUID(), ENTITY, OTHER))));

        await(rest(server)
                .longTerm()
                .addRelationship(new NewRelationship(ENTITY, OTHER, "EMPLOYS", null, Map.of("since", 2020), null)));

        verify(postRequestedFor(urlEqualTo("/v1/relationships"))
                .withRequestBody(equalToJson("""
                {"sourceId":"%s","targetId":"%s","relationshipType":"EMPLOYS","properties":{"since":2020}}
                """.formatted(ENTITY, OTHER))));
    }

    /** The service refuses a confidence above 1, and JSON cannot carry NaN or an infinity. */
    @ParameterizedTest
    @ValueSource(doubles = {1.5, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void addRelationshipRefusesAConfidenceAbove1OrNotFiniteBeforeAnyRequest(
            double confidence, WireMockRuntimeInfo server) {
        var longTerm = rest(server).longTerm();
        var relationship = new NewRelationship(ENTITY, OTHER, "EMPLOYS", confidence, Map.of(), null);

        assertThat(catchThrowable(() -> longTerm.addRelationship(relationship)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("confidence must be a finite number of at most 1");
        assertThat(getAllServeEvents()).isEmpty();
    }

    /** The service stores 1 for a confidence of 0 or below. */
    @ParameterizedTest
    @ValueSource(doubles = {1, 0, -0.5})
    void addRelationshipSendsAConfidenceOf1Or0OrBelow(double confidence, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/relationships"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":"%s","sourceId":"%s","targetId":"%s","relationshipType":"EMPLOYS","created":true}
                        """.formatted(UUID.randomUUID(), ENTITY, OTHER))));

        await(rest(server)
                .longTerm()
                .addRelationship(new NewRelationship(ENTITY, OTHER, "EMPLOYS", confidence, Map.of(), null)));

        verify(postRequestedFor(urlEqualTo("/v1/relationships"))
                .withRequestBody(equalToJson("""
                {"sourceId":"%s","targetId":"%s","relationshipType":"EMPLOYS","confidence":%s}
                """.formatted(ENTITY, OTHER, confidence))));
    }
}
