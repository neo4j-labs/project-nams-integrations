package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.noContent;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.http.BridgeShortTermMemoryTest.bridge;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.entity.Entity;
import com.neo4jlabs.nams.entity.EntityFeedbackResult;
import com.neo4jlabs.nams.entity.EntityGraph;
import com.neo4jlabs.nams.entity.EntityGraphEdge;
import com.neo4jlabs.nams.entity.EntityGraphNode;
import com.neo4jlabs.nams.entity.EntityHistory;
import com.neo4jlabs.nams.entity.EntityLookup;
import com.neo4jlabs.nams.entity.EntityMention;
import com.neo4jlabs.nams.entity.EntityMergeResult;
import com.neo4jlabs.nams.entity.EntityRelationship;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.entity.Fact;
import com.neo4jlabs.nams.entity.GetEntityGraph;
import com.neo4jlabs.nams.entity.ListEntities;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.entity.NewPreference;
import com.neo4jlabs.nams.entity.NewRelationship;
import com.neo4jlabs.nams.entity.Preference;
import com.neo4jlabs.nams.entity.PreferenceSearch;
import com.neo4jlabs.nams.entity.RelatedEntityLookup;
import com.neo4jlabs.nams.entity.Relationship;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** Long-term memory over the bridge: one Bridge Method per operation, with its snake_case body. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class BridgeLongTermMemoryTest {
    private static final UUID ENTITY = UUID.fromString("5f1d0c3a-3c0e-4f43-9a65-8b8f2a6f4a10");
    private static final UUID OTHER = UUID.fromString("0e8b6c63-1b9a-4b55-9c1e-6a0f41d2f6aa");
    private static final String ACME = """
            {"id":"5f1d0c3a-3c0e-4f43-9a65-8b8f2a6f4a10","name":"Acme","type":"ORGANIZATION","subtype":null,
             "description":"A company","embedding":null,"canonical_name":null,"created_at":"2026-11-09T10:00:00Z"}
            """;

    @Test
    void addEntitySendsTheTypeUnderBothNames(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_entity")).willReturn(okJson(ACME)));

        var entity =
                await(bridge(server).longTerm().addEntity(new NewEntity("Acme", "ORGANIZATION", "A company", null)));

        assertThat(entity)
                .usingRecursiveComparison()
                .isEqualTo(new Entity(
                        ENTITY, "Acme", "ORGANIZATION", "A company", Instant.parse("2026-11-09T10:00:00Z"), null));
        verify(postRequestedFor(urlEqualTo("/add_entity")).withRequestBody(equalToJson("""
                {"name":"Acme","entity_type":"ORGANIZATION","type":"ORGANIZATION","description":"A company"}
                """)));
    }

    @Test
    void searchEntitiesPostsTheQueryAndLimit(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/search_entities")).willReturn(okJson("[" + ACME + "]")));

        var entities = await(bridge(server).longTerm().searchEntities(new EntitySearch("Acme", null, 5, null)));

        assertThat(entities).singleElement().satisfies(entity -> {
            assertThat(entity.id()).isEqualTo(ENTITY);
            assertThat(entity.createdAt()).isEqualTo(Instant.parse("2026-11-09T10:00:00Z"));
        });
        verify(postRequestedFor(urlEqualTo("/search_entities"))
                .withRequestBody(equalToJson("{\"query\":\"Acme\",\"limit\":5}")));
    }

    @Test
    void getEntityByNamePostsTheNameAndReadsNullAsNoMatch(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_entity_by_name"))
                .withRequestBody(equalToJson("{\"name\":\"Acme\"}"))
                .willReturn(okJson(ACME)));
        stubFor(post(urlEqualTo("/get_entity_by_name"))
                .withRequestBody(equalToJson("{\"name\":\"Nobody\"}"))
                .willReturn(okJson("null")));

        assertThat(await(bridge(server).longTerm().getEntityByName(new EntityLookup("Acme", null, null))))
                .hasValueSatisfying(entity -> assertThat(entity.name()).isEqualTo("Acme"));
        assertThat(await(bridge(server).longTerm().getEntityByName(new EntityLookup("Nobody", null, null))))
                .isEmpty();
    }

    @Test
    void getEntityPostsTheEntityAndReadsItsRelationships(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_entity")).willReturn(okJson("""
                {"id":"%s","name":"Acme","type":"ORGANIZATION","created_at":"2026-11-09T10:00:00Z",
                 "relationships":[{"id":"rel-1","type":"EMPLOYS","target_id":"%s","target_name":"Alice"}]}
                """.formatted(ENTITY, OTHER))));

        var entity = await(bridge(server).longTerm().getEntity(ENTITY, null));

        assertThat(entity.relationships()).containsExactly(new EntityRelationship("rel-1", "EMPLOYS", OTHER, "Alice"));
        verify(postRequestedFor(urlEqualTo("/get_entity"))
                .withRequestBody(equalToJson("{\"entity_id\":\"%s\"}".formatted(ENTITY))));
    }

    @Test
    void listEntitiesPostsTheTypeAndLimitWhenGiven(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_entities")).willReturn(okJson("[" + ACME + "]")));

        assertThat(await(bridge(server).longTerm().listEntities(new ListEntities("ORGANIZATION", 5, null)))
                        .entities())
                .hasSize(1);
        assertThat(await(bridge(server).longTerm().listEntities(new ListEntities(null, null, null)))
                        .entities())
                .hasSize(1);

        verify(postRequestedFor(urlEqualTo("/list_entities"))
                .withRequestBody(equalToJson("{\"type\":\"ORGANIZATION\",\"limit\":5}")));
        verify(postRequestedFor(urlEqualTo("/list_entities")).withRequestBody(equalToJson("{}")));
    }

    @Test
    void deleteEntityPostsTheEntity(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/delete_entity")).willReturn(noContent()));

        assertThat(await(bridge(server).longTerm().deleteEntity(ENTITY))).isNull();

        verify(postRequestedFor(urlEqualTo("/delete_entity"))
                .withRequestBody(equalToJson("{\"entity_id\":\"%s\"}".formatted(ENTITY))));
    }

    @Test
    void updateEntityPostsTheChangesAndReadsTheEntity(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/update_entity")).willReturn(okJson(ACME)));

        var entity = await(bridge(server).longTerm().updateEntity(ENTITY, new EntityUpdate(null, "A company")));

        assertThat(entity.description()).isEqualTo("A company");
        verify(postRequestedFor(urlEqualTo("/update_entity")).withRequestBody(equalToJson("""
                {"entity_id":"%s","description":"A company"}
                """.formatted(ENTITY))));
    }

    @Test
    void updateEntityReadsTheEntityWhenTheBridgeReturnsOnlyAStatus(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/update_entity")).willReturn(okJson("{\"status\":\"updated\"}")));
        stubFor(post(urlEqualTo("/get_entity")).willReturn(okJson(ACME)));

        assertThat(await(bridge(server).longTerm().updateEntity(ENTITY, new EntityUpdate("Acme", null)))
                        .name())
                .isEqualTo("Acme");
        verify(postRequestedFor(urlEqualTo("/get_entity"))
                .withRequestBody(equalToJson("{\"entity_id\":\"%s\"}".formatted(ENTITY))));
    }

    @Test
    void setEntityFeedbackPostsTheScoreAndConfirmation(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/set_entity_feedback"))
                .willReturn(okJson("{\"id\":\"%s\",\"updated\":true}".formatted(ENTITY))));

        assertThat(await(bridge(server).longTerm().setEntityFeedback(ENTITY, 0.8, true)))
                .isEqualTo(new EntityFeedbackResult(ENTITY, true));
        verify(postRequestedFor(urlEqualTo("/set_entity_feedback"))
                .withRequestBody(equalToJson("""
                {"entity_id":"%s","user_score":0.8,"confirmed":true}
                """.formatted(ENTITY))));
    }

    @Test
    void getEntityHistoryReadsTheMentions(WireMockRuntimeInfo server) {
        var conversation = UUID.randomUUID();
        var message = UUID.randomUUID();
        stubFor(post(urlEqualTo("/get_entity_history"))
                .willReturn(okJson("""
                {"entity_id":"%s","mentions":[{"conversation_id":"%s","message_id":"%s","content":"Acme rocks",
                  "timestamp":"2026-11-09T10:00:00Z"},{"conversation_id":"%s","content":"Acme again"}]}
                """.formatted(ENTITY, conversation, message, conversation))));

        var history = await(bridge(server).longTerm().getEntityHistory(ENTITY, null));

        assertThat(history)
                .isEqualTo(new EntityHistory(
                        ENTITY,
                        List.of(
                                new EntityMention(
                                        conversation, message, "Acme rocks", Instant.parse("2026-11-09T10:00:00Z")),
                                new EntityMention(conversation, null, "Acme again", null))));
        verify(postRequestedFor(urlEqualTo("/get_entity_history"))
                .withRequestBody(equalToJson("{\"entity_id\":\"%s\"}".formatted(ENTITY))));
    }

    @Test
    void mergeEntitiesPostsTheSourceAndTarget(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/merge_entities")).willReturn(okJson("""
                {"source_id":"%s","target_id":"%s","status":"merged"}
                """.formatted(OTHER, ENTITY))));

        assertThat(await(bridge(server).longTerm().mergeEntities(OTHER, ENTITY)))
                .isEqualTo(new EntityMergeResult(OTHER, ENTITY, "merged"));
        verify(postRequestedFor(urlEqualTo("/merge_entities"))
                .withRequestBody(equalToJson("""
                {"source_id":"%s","target_id":"%s"}
                """.formatted(OTHER, ENTITY))));
    }

    @Test
    void getEntityGraphPostsAnEmptyBody(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_entity_graph")).willReturn(okJson("""
                {"nodes":[{"id":"%s","name":"Acme","type":"ORGANIZATION"}],
                 "edges":[{"id":"edge-1","source":"%s","target":"%s","type":"EMPLOYS"}]}
                """.formatted(ENTITY, ENTITY, OTHER))));

        var graph = await(bridge(server).longTerm().getEntityGraph(new GetEntityGraph(null)));

        assertThat(graph)
                .isEqualTo(new EntityGraph(
                        List.of(new EntityGraphNode(ENTITY, "Acme", "ORGANIZATION")),
                        List.of(new EntityGraphEdge("edge-1", ENTITY, OTHER, "EMPLOYS"))));
        verify(postRequestedFor(urlEqualTo("/get_entity_graph")).withRequestBody(equalToJson("{}")));
    }

    @Test
    void addRelationshipPostsTheEndpointsAndType(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_relationship")).willReturn(okJson("""
                {"id":"rel-1","source_id":"%s","target_id":"%s","relationship_type":"EMPLOYS","properties":{}}
                """.formatted(ENTITY, OTHER))));

        assertThat(await(bridge(server)
                        .longTerm()
                        .addRelationship(new NewRelationship(ENTITY, OTHER, "EMPLOYS", null, Map.of(), null))))
                .isEqualTo(new Relationship("rel-1", ENTITY, OTHER, "EMPLOYS", null, null, null));
        verify(postRequestedFor(urlEqualTo("/add_relationship"))
                .withRequestBody(equalToJson("""
                {"source_id":"%s","target_id":"%s","relationship_type":"EMPLOYS"}
                """.formatted(ENTITY, OTHER))));
    }

    @Test
    void addRelationshipPostsItsProperties(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_relationship")).willReturn(okJson("""
                {"id":"rel-1","source_id":"%s","target_id":"%s","relationship_type":"EMPLOYS","properties":{}}
                """.formatted(ENTITY, OTHER))));

        await(bridge(server)
                .longTerm()
                .addRelationship(new NewRelationship(ENTITY, OTHER, "EMPLOYS", null, Map.of("since", 2020), null)));

        verify(postRequestedFor(urlEqualTo("/add_relationship"))
                .withRequestBody(equalToJson("""
                {"source_id":"%s","target_id":"%s","relationship_type":"EMPLOYS","properties":{"since":2020}}
                """.formatted(ENTITY, OTHER))));
    }

    /** A confidence that the service would refuse is refused before the bridge refuses any confidence. */
    @Test
    void addRelationshipRefusesAConfidenceOf0BeforeAnyRequest(WireMockRuntimeInfo server) {
        var longTerm = bridge(server).longTerm();
        var relationship = new NewRelationship(ENTITY, OTHER, "EMPLOYS", 0.0, Map.of(), null);

        assertThat(catchThrowable(() -> longTerm.addRelationship(relationship)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("confidence must be above 0 and at most 1");
        assertThat(getAllServeEvents()).isEmpty();
    }

    /** A confidence that the service would refuse is refused before the bridge refuses the call. */
    @Test
    void bulkAddRelationshipsRefusesAConfidenceOf0BeforeAnyRequest(WireMockRuntimeInfo server) {
        var longTerm = bridge(server).longTerm();
        var relationships = List.of(new NewRelationship(ENTITY, OTHER, "EMPLOYS", 0.0, Map.of(), null));

        assertThat(catchThrowable(() -> longTerm.bulkAddRelationships(relationships)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("confidence must be above 0 and at most 1");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @Test
    void getRelatedEntitiesPostsTheEntityTypeAndDepth(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_related_entities")).willReturn(okJson("[" + ACME + "]")));

        var related = await(
                bridge(server).longTerm().getRelatedEntities(new RelatedEntityLookup(OTHER, "EMPLOYS", 2, null, null)));

        assertThat(related.entities())
                .singleElement()
                .satisfies(entity -> assertThat(List.of(entity.entity().id(), entity.getHops()))
                        .containsExactly(ENTITY, Optional.empty()));
        assertThat(related.truncated()).isFalse();
        assertThat(await(bridge(server)
                                .longTerm()
                                .getRelatedEntities(new RelatedEntityLookup(OTHER, null, 1, null, null)))
                        .entities())
                .hasSize(1);
        verify(postRequestedFor(urlEqualTo("/get_related_entities"))
                .withRequestBody(equalToJson("""
                {"entity_id":"%s","relationship_type":"EMPLOYS","depth":2}
                """.formatted(OTHER))));
        verify(postRequestedFor(urlEqualTo("/get_related_entities"))
                .withRequestBody(equalToJson("{\"entity_id\":\"%s\",\"depth\":1}".formatted(OTHER))));
    }

    @Test
    void mergeDuplicateEntitiesPostsTheCanonicalName(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/merge_duplicate_entities")).willReturn(okJson(ACME)));

        await(bridge(server).longTerm().mergeDuplicateEntities(OTHER, ENTITY, "Acme"));

        verify(postRequestedFor(urlEqualTo("/merge_duplicate_entities"))
                .withRequestBody(equalToJson("""
                {"source_id":"%s","target_id":"%s","canonical_name":"Acme"}
                """.formatted(OTHER, ENTITY))));
    }

    @Test
    void mergeDuplicateEntitiesPostsTheSourceAndTarget(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/merge_duplicate_entities")).willReturn(okJson(ACME)));

        assertThat(await(bridge(server).longTerm().mergeDuplicateEntities(OTHER, ENTITY))
                        .id())
                .isEqualTo(ENTITY);
        verify(postRequestedFor(urlEqualTo("/merge_duplicate_entities"))
                .withRequestBody(equalToJson("""
                {"source_id":"%s","target_id":"%s"}
                """.formatted(OTHER, ENTITY))));
    }

    @Test
    void addPreferencePostsTheCategoryPreferenceAndContext(WireMockRuntimeInfo server) {
        var preference = UUID.randomUUID();
        stubFor(post(urlEqualTo("/add_preference")).willReturn(okJson("""
                {"id":"%s","category":"food","preference":"Likes pizza","context":"Fridays","embedding":null}
                """.formatted(preference))));

        assertThat(await(bridge(server).longTerm().addPreference(new NewPreference("food", "Likes pizza", "Fridays"))))
                .usingRecursiveComparison()
                .isEqualTo(new Preference(preference, "food", "Likes pizza", "Fridays"));
        verify(postRequestedFor(urlEqualTo("/add_preference")).withRequestBody(equalToJson("""
                {"category":"food","preference":"Likes pizza","context":"Fridays"}
                """)));
    }

    @Test
    void addFactPostsTheTripleWithTheObjectAsObj(WireMockRuntimeInfo server) {
        var fact = UUID.randomUUID();
        stubFor(post(urlEqualTo("/add_fact")).willReturn(okJson("""
                {"id":"%s","subject":"Alice","predicate":"WORKS_AT","object":"Acme","embedding":null}
                """.formatted(fact))));

        assertThat(await(bridge(server).longTerm().addFact("Alice", "WORKS_AT", "Acme")))
                .usingRecursiveComparison()
                .isEqualTo(new Fact(fact, "Alice", "WORKS_AT", "Acme"));
        verify(postRequestedFor(urlEqualTo("/add_fact")).withRequestBody(equalToJson("""
                {"subject":"Alice","predicate":"WORKS_AT","obj":"Acme"}
                """)));
    }

    @Test
    void searchPreferencesPostsTheQueryCategoryAndLimit(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/search_preferences")).willReturn(okJson("""
                [{"id":"%s","category":"food","preference":"Likes pizza"}]
                """.formatted(ENTITY))));

        assertThat(await(bridge(server).longTerm().searchPreferences(new PreferenceSearch("pizza", "food", 3))))
                .extracting(Preference::preference)
                .containsExactly("Likes pizza");
        assertThat(await(bridge(server).longTerm().searchPreferences("pizza"))).hasSize(1);
        verify(postRequestedFor(urlEqualTo("/search_preferences"))
                .withRequestBody(equalToJson("{\"query\":\"pizza\",\"category\":\"food\",\"limit\":3}")));
        verify(postRequestedFor(urlEqualTo("/search_preferences"))
                .withRequestBody(equalToJson("{\"query\":\"pizza\",\"limit\":10}")));
    }
}
