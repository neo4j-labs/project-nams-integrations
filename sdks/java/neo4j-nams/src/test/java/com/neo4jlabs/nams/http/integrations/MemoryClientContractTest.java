package com.neo4jlabs.nams.http.integrations;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.auth.ApiKeyCategory;
import com.neo4jlabs.nams.auth.NewApiKey;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ConversationPurge;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ExtractionState;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.conversation.PurgeCounts;
import com.neo4jlabs.nams.entity.EntityLookup;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.entity.EntitySort;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.entity.GetEntityGraph;
import com.neo4jlabs.nams.entity.GraphExpansion;
import com.neo4jlabs.nams.entity.ListEntities;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.entity.NewRelationship;
import com.neo4jlabs.nams.entity.RelatedEntityLookup;
import com.neo4jlabs.nams.entity.SortOrder;
import com.neo4jlabs.nams.http.JsonCodecUnderTest;
import com.neo4jlabs.nams.ontology.DomainInfo;
import com.neo4jlabs.nams.ontology.EntityTypeDef;
import com.neo4jlabs.nams.ontology.ImportDocument;
import com.neo4jlabs.nams.ontology.MigrationSpec;
import com.neo4jlabs.nams.ontology.NewOntologyRevision;
import com.neo4jlabs.nams.ontology.OntologyDocument;
import com.neo4jlabs.nams.ontology.TypeMapping;
import com.neo4jlabs.nams.reasoning.ListTraces;
import com.neo4jlabs.nams.reasoning.NewAgentStep;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import com.neo4jlabs.nams.reasoning.NewReasoningTrace;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.reasoning.StepSearch;
import com.neo4jlabs.nams.reasoning.ToolCallStatus;
import com.neo4jlabs.nams.reasoning.TraceCompletion;
import com.neo4jlabs.nams.reasoning.TraceSearch;
import com.neo4jlabs.nams.review.DecideReview;
import com.neo4jlabs.nams.review.ListReviews;
import com.neo4jlabs.nams.review.ReviewAction;
import com.neo4jlabs.nams.review.ReviewListStatus;
import com.neo4jlabs.nams.skill.GenerateSkill;
import com.neo4jlabs.nams.skill.SkillEditOp;
import com.neo4jlabs.nams.skill.SkillProcedureFormat;
import com.neo4jlabs.nams.skill.SkillReviewDecision;
import com.neo4jlabs.nams.skill.SkillScope;
import com.neo4jlabs.nams.testsupport.OpenApiContract;
import com.neo4jlabs.nams.workspace.DatabaseMode;
import com.neo4jlabs.nams.workspace.ExternalDatabase;
import com.neo4jlabs.nams.workspace.InviteRole;
import com.neo4jlabs.nams.workspace.NewInvitation;
import com.neo4jlabs.nams.workspace.RelationsConfig;
import com.neo4jlabs.nams.workspace.ResolutionConfig;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@ParameterizedClass
@MethodSource("clients")
class MemoryClientContractTest {
    private final HttpClientUnderTest httpClient;
    private final JsonCodecUnderTest codec;

    MemoryClientContractTest(HttpClientUnderTest httpClient, JsonCodecUnderTest codec) {
        this.httpClient = httpClient;
        this.codec = codec;
    }

    static Stream<Arguments> clients() {
        return Stream.concat(
                Arrays.stream(HttpClientUnderTest.values()).map(http -> arguments(http, JsonCodecUnderTest.JACKSON_3)),
                Stream.of(arguments(HttpClientUnderTest.JDK_DEFAULT, JsonCodecUnderTest.JACKSON_2)));
    }

    @RegisterExtension
    static final WireMockExtension WIRE_MOCK = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .configureStaticDsl(true)
            .build();

    private MemoryClient client;

    @BeforeEach
    void startFromACleanContract() {
        var configuration = httpClient
                .configure(MemoryClientConfiguration.builder()
                        .baseUrl(WIRE_MOCK.baseUrl() + "/v1")
                        .apiKey("nams_contract-test-key"))
                .build();
        client = codec == JsonCodecUnderTest.JACKSON_3
                ? MemoryClient.create(configuration)
                : codec.client(configuration);
    }

    @AfterEach
    void everyExchangeHonouredTheContract() {
        OpenApiContract.assertOnlyDeclaredRequestProperties();
        OpenApiContract.assertEveryExchangeMatchesTheContract();
    }

    @Test
    void connect() {
        stubFor(get(urlEqualTo("/v1/conversations?limit=1"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations")));

        assertThatNoException().isThrownBy(() -> await(client.connect()));
    }

    @Test
    void createConversation() {
        stubFor(post(urlEqualTo("/v1/conversations"))
                .willReturn(OpenApiContract.response("post", "/v1/conversations")));

        var conversation = await(client.shortTerm().createConversation(new CreateConversation("alice")));

        assertThat(conversation.id()).isNotNull();
    }

    @Test
    void listConversations() {
        stubFor(get(urlPathEqualTo("/v1/conversations"))
                .withQueryParam("userId", absent())
                .willReturn(OpenApiContract.response("get", "/v1/conversations", "next_cursor", "")));

        var page = await(client.shortTerm().listConversations(new ListConversations(25, null)));

        assertThat(page.conversations()).isNotEmpty();
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void listConversationsAfterACursor() {
        stubFor(get(urlPathEqualTo("/v1/conversations"))
                .withQueryParam("cursor", equalTo("page-1"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations", "next_cursor", "page-2")));

        var page = await(client.shortTerm().listConversations(new ListConversations(25, null, "page-1")));

        assertThat(page.conversations()).isNotEmpty();
        assertThat(page.getNextCursor()).contains("page-2");
    }

    @Test
    void listSessions() {
        stubFor(get(urlPathEqualTo("/v1/conversations"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations", "next_cursor", "")));

        assertThat(await(client.shortTerm().listSessions(25))).isNotEmpty();
    }

    @Test
    void listConversationsForOneUser() {
        stubFor(get(urlPathEqualTo("/v1/conversations"))
                .withQueryParam("userId", equalTo("alice"))
                .withQueryParam("limit", equalTo("25"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations", "next_cursor", "")));

        var page = await(client.shortTerm().listConversations(new ListConversations(25, "alice")));

        assertThat(page.conversations()).isNotEmpty();
    }

    @Test
    void getConversationMetadata() {
        var conversationId = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/conversations/" + conversationId))
                .willReturn(OpenApiContract.response("get", "/v1/conversations/{id}")));

        var conversation = await(client.shortTerm().getConversationMetadata(conversationId));

        assertThat(conversation.id()).isNotNull();
    }

    @Test
    void deleteUserMemory() throws Exception {
        var response = OpenApiContract.response("delete", "/v1/memory");
        // The published schema has no status enum; the generic fixture supplies "success".
        var body = (ObjectNode)
                JsonMapper.builder().build().readTree(response.build().getBody());
        body.put("status", "deleted");
        stubFor(delete(urlPathEqualTo("/v1/memory"))
                .withQueryParam("userId", equalTo("alice"))
                .willReturn(response.withBody(body.toString())));

        var result = await(client.deleteUserMemory("alice"));

        assertThat(result.userId()).isEqualTo(body.get("userId").asText());
        assertThat(result.deleted().entities())
                .isEqualTo(body.get("deleted").get("entities").asLong());
        verify(1, deleteRequestedFor(urlPathEqualTo("/v1/memory")).withQueryParam("userId", equalTo("alice")));
    }

    @Test
    void clearAllData() {
        stubFor(delete(urlEqualTo("/v1/memory/all"))
                .willReturn(OpenApiContract.response("delete", "/v1/memory/all", "status", "deleted")));

        assertThat(await(client.clearAllData())).isNull();

        verify(1, deleteRequestedFor(urlEqualTo("/v1/memory/all")));
    }

    @Test
    void deleteConversation() {
        var conversation = conversation();
        stubFor(delete(urlEqualTo("/v1/conversations/" + conversation.id()))
                .willReturn(OpenApiContract.response("delete", "/v1/conversations/{id}")));

        assertThatNoException().isThrownBy(() -> await(conversation.delete()));
    }

    @Test
    void getExtractionStatus() {
        var conversationId = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/conversations/" + conversationId + "/extraction-status"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations/{id}/extraction-status")));

        var status = await(client.shortTerm().getExtractionStatus(conversationId));

        assertThat(status.messages()).singleElement().satisfies(message -> {
            assertThat(message.status()).isEqualTo(ExtractionState.PENDING);
            assertThat(message.attempts()).isEqualTo(1);
        });
    }

    @Test
    void deleteConversationWithPurge() {
        var conversationId = UUID.randomUUID();
        stubFor(delete(urlEqualTo("/v1/conversations/" + conversationId + "?purge=extracted"))
                .willReturn(OpenApiContract.response("delete", "/v1/conversations/{id}")));

        assertThat(await(client.shortTerm().deleteConversation(conversationId, ConversationPurge.EXTRACTED)))
                .isEqualTo(new PurgeCounts(1, 1, 1));
    }

    @Test
    void searchMessages() {
        var conversationId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/conversations/" + conversationId + "/search"))
                .willReturn(OpenApiContract.response("post", "/v1/conversations/{id}/search")));

        assertThat(await(client.shortTerm().searchMessages(new MessageSearch("trip", conversationId, 10, null, null))))
                .isNotEmpty();
    }

    @Test
    void searchMessagesAcrossConversations() {
        stubFor(post(urlEqualTo("/v1/messages/search"))
                .withRequestBody(equalToJson("{\"query\":\"trip\",\"limit\":10}"))
                .willReturn(OpenApiContract.response("post", "/v1/messages/search")));

        assertThat(await(client.shortTerm().searchMessages(new MessageSearch("trip", null, 10, null, null))))
                .isNotEmpty();
    }

    @Test
    void clearSession() {
        var conversationId = UUID.randomUUID();
        stubFor(delete(urlEqualTo("/v1/conversations/" + conversationId))
                .willReturn(OpenApiContract.response("delete", "/v1/conversations/{id}")));

        assertThatNoException().isThrownBy(() -> await(client.shortTerm().clearSession(conversationId)));
    }

    @Test
    void addMessage() {
        var conversation = conversation();
        stubFor(post(urlEqualTo("/v1/conversations/" + conversation.id() + "/messages"))
                .willReturn(OpenApiContract.response("post", "/v1/conversations/{id}/messages")));

        var message = await(conversation.addMessage(NewMessage.user("hello")));

        assertThat(message.id()).isNotNull();
    }

    @Test
    void bulkAddMessages() {
        var conversation = conversation();
        stubFor(post(urlEqualTo("/v1/conversations/" + conversation.id() + "/messages/bulk"))
                .willReturn(OpenApiContract.response("post", "/v1/conversations/{id}/messages/bulk")));

        var messages = await(conversation.addMessages(List.of(NewMessage.user("hello"), NewMessage.assistant("hi"))));

        assertThat(messages).isNotEmpty();
    }

    @Test
    void getConversation() {
        var conversationId = UUID.randomUUID();
        stubFor(get(urlPathEqualTo("/v1/conversations/" + conversationId + "/messages"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations/{id}/messages")));

        assertThat(await(client.shortTerm().getConversation(conversationId, 20)).messages())
                .isNotEmpty();
    }

    @Test
    void getContext() {
        var conversation = conversation();
        stubFor(get(urlEqualTo("/v1/conversations/" + conversation.id() + "/context"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations/{id}/context")));

        var context = await(conversation.context());

        assertThat(context.recentMessages()).isNotEmpty();
    }

    @Test
    void getObservations() {
        var conversationId = UUID.randomUUID();
        stubFor(get(urlPathEqualTo("/v1/conversations/" + conversationId + "/observations"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations/{id}/observations")));

        assertThat(await(client.shortTerm().getObservations(conversationId, 5))).isNotEmpty();
    }

    @Test
    void getReflections() {
        var conversationId = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/conversations/" + conversationId + "/reflections"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations/{id}/reflections")));

        assertThat(await(client.shortTerm().getReflections(conversationId))).isNotEmpty();
    }

    @Test
    void searchEntities() {
        stubFor(post(urlEqualTo("/v1/entities/search"))
                .willReturn(OpenApiContract.response("post", "/v1/entities/search")));

        assertThat(await(client.longTerm().searchEntities(new EntitySearch("neo4j", "person", 5, null))))
                .isNotEmpty();
    }

    @Test
    void addEntity() {
        stubFor(post(urlEqualTo("/v1/entities")).willReturn(OpenApiContract.response("post", "/v1/entities", 201)));

        assertThat(await(client.longTerm().addEntity(new NewEntity("Acme", "organization", "A company", null)))
                        .id())
                .isNotNull();
    }

    @Test
    void bulkAddEntities() {
        stubFor(post(urlEqualTo("/v1/entities/bulk"))
                .withRequestBody(matchingJsonPath("$.entities[0].properties.city", equalTo("Bern")))
                .willReturn(OpenApiContract.response("post", "/v1/entities/bulk")));

        assertThat(await(client.longTerm()
                                .bulkAddEntities(List.of(new NewEntity(
                                        "Acme", "organization", "A company", Map.of("city", "Bern"), null))))
                        .results())
                .isNotEmpty();
    }

    @Test
    void getEntityByName() {
        stubFor(get(urlPathEqualTo("/v1/entities/by-name"))
                .withQueryParam("name", equalTo("Acme"))
                .willReturn(OpenApiContract.response("get", "/v1/entities/by-name")));

        assertThat(await(client.longTerm().getEntityByName(new EntityLookup("Acme", null, null))))
                .isPresent();
    }

    @Test
    void getEntity() {
        var entityId = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/entities/" + entityId))
                .willReturn(OpenApiContract.response("get", "/v1/entities/{id}")));

        assertThat(await(client.longTerm().getEntity(entityId, null)).relationships())
                .isNotEmpty();
    }

    @Test
    void getRelatedEntities() {
        var entityId = UUID.randomUUID();
        stubFor(get(urlPathEqualTo("/v1/entities/" + entityId + "/related"))
                .withQueryParam("depth", equalTo("2"))
                .withQueryParam("relationshipType", equalTo("KNOWS"))
                .willReturn(OpenApiContract.response("get", "/v1/entities/{id}/related")));

        assertThat(await(client.longTerm()
                                .getRelatedEntities(new RelatedEntityLookup(entityId, "KNOWS", 2, null, null)))
                        .entities())
                .isNotEmpty();
    }

    @Test
    void listEntities() {
        stubFor(get(urlPathEqualTo("/v1/entities")).willReturn(OpenApiContract.response("get", "/v1/entities")));

        assertThat(await(client.longTerm().listEntities(new ListEntities("organization", 5, null)))
                        .entities())
                .isNotEmpty();
    }

    @Test
    void listEntitiesFromACursorWithinCreationTimes() {
        stubFor(get(urlPathEqualTo("/v1/entities"))
                .withQueryParam("sort", equalTo("confidence"))
                .withQueryParam("order", equalTo("desc"))
                .withQueryParam("cursor", equalTo("cur-1"))
                .withQueryParam("from", equalTo("2026-08-01T00:00:00Z"))
                .withQueryParam("to", equalTo("2026-08-31T23:59:59Z"))
                .willReturn(OpenApiContract.response("get", "/v1/entities")));

        assertThat(await(client.longTerm()
                                .listEntities(new ListEntities(
                                        null,
                                        null,
                                        null,
                                        EntitySort.CONFIDENCE,
                                        SortOrder.DESC,
                                        "cur-1",
                                        Instant.parse("2026-08-01T00:00:00Z"),
                                        Instant.parse("2026-08-31T23:59:59Z"))))
                        .entities())
                .isNotEmpty();
    }

    @Test
    void countEntities() {
        stubFor(get(urlEqualTo("/v1/entities/count?userId=alice"))
                .willReturn(OpenApiContract.response("get", "/v1/entities/count")));

        assertThat(await(client.longTerm().countEntities("alice"))).isNotNegative();
    }

    @Test
    void deleteEntity() {
        var entityId = UUID.randomUUID();
        stubFor(delete(urlEqualTo("/v1/entities/" + entityId))
                .willReturn(OpenApiContract.response("delete", "/v1/entities/{id}")));

        assertThatNoException().isThrownBy(() -> await(client.longTerm().deleteEntity(entityId)));
    }

    @Test
    void updateEntity() {
        var entityId = UUID.randomUUID();
        stubFor(put(urlEqualTo("/v1/entities/" + entityId))
                .withRequestBody(equalToJson("{\"name\":\"Acme\"}"))
                .willReturn(OpenApiContract.response("put", "/v1/entities/{id}")));

        assertThat(await(client.longTerm().updateEntity(entityId, new EntityUpdate("Acme", null)))
                        .id())
                .isNotNull();
        verify(1, putRequestedFor(urlEqualTo("/v1/entities/" + entityId)));
        verify(0, getRequestedFor(urlEqualTo("/v1/entities/" + entityId)));
    }

    @Test
    void setEntityFeedback() {
        var entityId = UUID.randomUUID();
        stubFor(put(urlEqualTo("/v1/entities/" + entityId + "/feedback"))
                .willReturn(OpenApiContract.response("put", "/v1/entities/{id}/feedback")));

        assertThat(await(client.longTerm().setEntityFeedback(entityId, 0.75, true))
                        .updated())
                .isTrue();
    }

    @Test
    void getEntityHistory() {
        var entityId = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/entities/" + entityId + "/history"))
                .willReturn(OpenApiContract.response("get", "/v1/entities/{id}/history")));

        assertThat(await(client.longTerm().getEntityHistory(entityId, null)).entityId())
                .isNotNull();
    }

    @Test
    void mergeEntities() {
        var sourceId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/entities/" + sourceId + "/merge"))
                .willReturn(OpenApiContract.response("post", "/v1/entities/{id}/merge")));

        assertThat(await(client.longTerm().mergeEntities(sourceId, UUID.randomUUID()))
                        .status())
                .isNotNull();
    }

    @Test
    void mergeDuplicateEntities() {
        var sourceId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/entities/" + sourceId + "/merge"))
                .willReturn(OpenApiContract.response("post", "/v1/entities/{id}/merge")));
        stubFor(put(urlPathMatching("/v1/entities/[^/]+"))
                .withRequestBody(equalToJson("{\"name\":\"Acme\"}"))
                .willReturn(OpenApiContract.response("put", "/v1/entities/{id}")));

        assertThat(await(client.longTerm().mergeDuplicateEntities(sourceId, UUID.randomUUID(), "Acme"))
                        .id())
                .isNotNull();
        verify(1, postRequestedFor(urlEqualTo("/v1/entities/" + sourceId + "/merge")));
        verify(1, putRequestedFor(urlPathMatching("/v1/entities/[^/]+")));
    }

    @Test
    void getEntityGraph() {
        stubFor(get(urlEqualTo("/v1/entities/graph"))
                .willReturn(OpenApiContract.response("get", "/v1/entities/graph")));

        assertThat(await(client.longTerm().getEntityGraph(new GetEntityGraph(null)))
                        .edges())
                .isNotEmpty();
    }

    @Test
    void getEntityGraphWithALimit() {
        stubFor(get(urlEqualTo("/v1/entities/graph?limit=1"))
                .willReturn(OpenApiContract.response("get", "/v1/entities/graph")));

        assertThat(await(client.longTerm().getEntityGraph(new GetEntityGraph(1, null)))
                        .nodes())
                .isNotEmpty();
    }

    @Test
    void getEntityGraphOfOneTypeWithinCreationTimes() {
        stubFor(get(urlPathEqualTo("/v1/entities/graph"))
                .withQueryParam("type", equalTo("__other__"))
                .withQueryParam("from", equalTo("2026-08-01T00:00:00Z"))
                .withQueryParam("to", equalTo("2026-08-31T23:59:59Z"))
                .willReturn(OpenApiContract.response("get", "/v1/entities/graph")));

        assertThat(await(client.longTerm()
                                .getEntityGraph(new GetEntityGraph(
                                        null,
                                        null,
                                        "__other__",
                                        Instant.parse("2026-08-01T00:00:00Z"),
                                        Instant.parse("2026-08-31T23:59:59Z"))))
                        .nodes())
                .isNotEmpty();
    }

    @Test
    void addRelationship() {
        stubFor(post(urlEqualTo("/v1/relationships"))
                .willReturn(OpenApiContract.response("post", "/v1/relationships")));

        assertThat(await(client.longTerm()
                                .addRelationship(new NewRelationship(
                                        UUID.randomUUID(), UUID.randomUUID(), "EMPLOYS", null, Map.of(), null)))
                        .id())
                .isNotNull();
    }

    @Test
    void addRelationshipWithProperties() {
        stubFor(post(urlEqualTo("/v1/relationships"))
                .withRequestBody(matchingJsonPath("$.properties.since", equalTo("2020")))
                .willReturn(OpenApiContract.response("post", "/v1/relationships")));

        assertThat(await(client.longTerm()
                                .addRelationship(new NewRelationship(
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        "EMPLOYS",
                                        null,
                                        Map.of("since", 2020),
                                        null)))
                        .id())
                .isNotNull();
    }

    @Test
    void bulkAddRelationships() {
        stubFor(post(urlEqualTo("/v1/relationships/bulk"))
                .withRequestBody(matchingJsonPath("$.relationships[0].properties.since", equalTo("2020")))
                .willReturn(OpenApiContract.response("post", "/v1/relationships/bulk")));

        assertThat(await(client.longTerm()
                                .bulkAddRelationships(List.of(new NewRelationship(
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        "EMPLOYS",
                                        null,
                                        Map.of("since", 2020),
                                        null))))
                        .results())
                .isNotEmpty();
    }

    @Test
    void expandGraph() {
        stubFor(post(urlEqualTo("/v1/graph/expand")).willReturn(OpenApiContract.response("post", "/v1/graph/expand")));

        assertThat(await(client.longTerm()
                                .expandGraph(
                                        new GraphExpansion(UUID.randomUUID().toString(), null, 2, null)))
                        .nodes())
                .isNotEmpty();
    }

    @Test
    void listReviews() {
        stubFor(get(urlPathEqualTo("/v1/reviews"))
                .withQueryParam("status", equalTo("decided"))
                .willReturn(OpenApiContract.response("get", "/v1/reviews")));

        assertThat(await(client.reviews().list(new ListReviews(ReviewListStatus.DECIDED, null, null, null)))
                        .pairs())
                .isNotEmpty();
    }

    @Test
    void getReviewStats() {
        stubFor(get(urlEqualTo("/v1/reviews/stats")).willReturn(OpenApiContract.response("get", "/v1/reviews/stats")));

        assertThat(await(client.reviews().getStats()).topTypeConflicts()).isNotEmpty();
    }

    @Test
    void decideReview() {
        stubFor(post(urlPathMatching("/v1/reviews/[0-9a-f]{16}/decision"))
                .withRequestBody(matchingJsonPath("$.action", equalTo("skip")))
                .willReturn(OpenApiContract.response("post", "/v1/reviews/{pairId}/decision")));

        assertThat(await(client.reviews()
                                .decide(new DecideReview(
                                        UUID.randomUUID(), UUID.randomUUID(), ReviewAction.SKIP, null, null, "unsure")))
                        .getMergedInto())
                .isPresent();
    }

    @Test
    void reopenReview() {
        stubFor(post(urlPathMatching("/v1/reviews/[0-9a-f]{16}/reopen"))
                .willReturn(OpenApiContract.response("post", "/v1/reviews/{pairId}/reopen")));

        assertThat(await(client.reviews().reopen(UUID.randomUUID(), UUID.randomUUID()))
                        .reversedMerge())
                .isTrue();
    }

    @Test
    void startTrace() {
        var sessionId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/reasoning/traces"))
                .withRequestBody(equalToJson("{\"conversationId\":\"" + sessionId + "\",\"task\":\"plan a trip\"}"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/traces")));

        assertThat(await(client.reasoning().startTrace(sessionId, "plan a trip"))
                        .id())
                .isNotNull();
    }

    @Test
    void startTraceWithItsMetadataAndTheMessageThatStartedIt() {
        var sessionId = UUID.randomUUID();
        var messageId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/reasoning/traces"))
                .withRequestBody(equalToJson("{\"conversationId\":\"" + sessionId
                        + "\",\"task\":\"plan a trip\",\"metadata\":{\"channel\":\"web\"},\"triggeredByMessageId\":\""
                        + messageId + "\"}"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/traces")));

        assertThat(await(client.reasoning()
                                .startTrace(
                                        sessionId,
                                        new NewReasoningTrace("plan a trip", Map.of("channel", "web"), messageId)))
                        .id())
                .isNotNull();
    }

    @Test
    void linkTraceToMessage() {
        var traceId = UUID.randomUUID();
        var messageId = UUID.randomUUID();
        stubFor(put(urlEqualTo("/v1/reasoning/traces/" + traceId + "/message"))
                .withRequestBody(equalToJson("{\"messageId\":\"" + messageId + "\"}"))
                .willReturn(OpenApiContract.response("put", "/v1/reasoning/traces/{traceId}/message")));

        assertThatNoException().isThrownBy(() -> await(client.reasoning().linkTraceToMessage(traceId, messageId)));
    }

    @Test
    void completeTraceWithAnErrorKindMetricsAndRelatedEntities() {
        var traceId = UUID.randomUUID();
        var entityId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/reasoning/traces/" + traceId + "/complete"))
                .withRequestBody(equalToJson("{\"success\":false,\"errorKind\":\"no_results\","
                        + "\"metrics\":{\"tokens\":1200.0},\"relatedEntityIds\":[\"" + entityId + "\"]}"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/traces/{traceId}/complete")));

        var completion = new TraceCompletion(null, false, "no_results", Map.of("tokens", 1200.0), List.of(entityId));

        assertThat(await(client.reasoning().completeTrace(traceId, completion)).getCompletedAt())
                .isPresent();
    }

    @Test
    void completeTrace() {
        var traceId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/reasoning/traces/" + traceId + "/complete"))
                .withRequestBody(equalToJson("{\"outcome\":\"booked\",\"success\":true}"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/traces/{traceId}/complete")));

        assertThat(await(client.reasoning().completeTrace(traceId, new TraceCompletion("booked", true)))
                        .getCompletedAt())
                .isPresent();
    }

    @Test
    void addStep() {
        var traceId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/reasoning/steps"))
                .withRequestBody(equalToJson("{\"traceId\":\"" + traceId
                        + "\",\"reasoning\":\"why\",\"actionTaken\":\"what\",\"result\":\"done\"}"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/steps")));

        assertThat(await(client.reasoning().addStep(traceId, new NewReasoningStep("why", "what", "done")))
                        .id())
                .isNotNull();
    }

    @Test
    void getTraceWithSteps() {
        var traceId = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/reasoning/traces/" + traceId))
                .willReturn(OpenApiContract.response("get", "/v1/reasoning/traces/{traceId}")));

        var trace = await(client.reasoning().getTraceWithSteps(traceId)).orElseThrow();

        assertThat(trace.steps().get(0).toolCalls().get(0).getOutput()).contains("output");
    }

    @Test
    void getTraceWithStepsOfATraceTheServiceDoesNotFindIsEmpty() {
        var traceId = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/reasoning/traces/" + traceId))
                .willReturn(OpenApiContract.response("get", "/v1/reasoning/traces/{traceId}", 404)));

        assertThat(await(client.reasoning().getTraceWithSteps(traceId))).isEmpty();
    }

    @Test
    void listTraces() {
        var sessionId = UUID.randomUUID();
        stubFor(get(urlPathEqualTo("/v1/reasoning/traces"))
                .withQueryParam("conversationId", equalTo(sessionId.toString()))
                .withQueryParam("limit", equalTo("5"))
                .withQueryParam("offset", equalTo("10"))
                .willReturn(OpenApiContract.response("get", "/v1/reasoning/traces")));

        var page = await(client.reasoning().listTraces(new ListTraces(sessionId, 5, 10, null)));

        assertThat(page.traces())
                .singleElement()
                .satisfies(trace -> assertThat(trace.steps()).isNotEmpty());
    }

    @Test
    void recordStep() {
        stubFor(post(urlEqualTo("/v1/reasoning/steps"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/steps")));

        var step = await(conversation().recordStep(new NewAgentStep("why", "what", "done")));

        assertThat(step.id()).isNotNull();
    }

    @Test
    void recordStepUnderATraceWithItsMetadata() {
        var traceId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/reasoning/steps"))
                .withRequestBody(matchingJsonPath("$.traceId", equalTo(traceId.toString())))
                .withRequestBody(matchingJsonPath("$.metadata.model", equalTo("gpt-4o")))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/steps")));

        var step = await(
                conversation().recordStep(new NewAgentStep("why", "what", null, traceId, Map.of("model", "gpt-4o"))));

        assertThat(step.traceId()).isPresent();
        assertThat(step.stepNumber()).isPresent();
    }

    @Test
    void recordToolCallWithItsMessageAndTheEntitiesItTouched() {
        var messageId = UUID.randomUUID();
        var entityId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/reasoning/tool-calls"))
                .withRequestBody(matchingJsonPath("$.messageId", equalTo(messageId.toString())))
                .withRequestBody(matchingJsonPath("$.touchedEntityIds[0]", equalTo(entityId.toString())))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/tool-calls")));

        var call = await(client.reasoning()
                .recordToolCall(
                        UUID.randomUUID(),
                        NewToolCall.builder("search", "{}")
                                .messageId(messageId)
                                .touchedEntityIds(List.of(entityId))
                                .build()));

        assertThat(call.id()).isNotNull();
    }

    @Test
    void recordToolCall() {
        stubFor(post(urlEqualTo("/v1/reasoning/steps"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/steps")));
        stubFor(post(urlEqualTo("/v1/reasoning/tool-calls"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/tool-calls")));

        var step = await(conversation().recordStep(new NewAgentStep("why", "what")));
        var call = await(step.recordToolCall(NewToolCall.builder("search", "{}")
                .output("{}")
                .duration(Duration.ofMillis(150))
                .status(ToolCallStatus.SUCCESS)
                .build()));

        assertThat(call.id()).isNotNull();
    }

    @Test
    void recordToolCallWithAnError() {
        stubFor(post(urlEqualTo("/v1/reasoning/tool-calls"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/tool-calls")));

        var call = await(client.reasoning()
                .recordToolCall(
                        UUID.randomUUID(),
                        NewToolCall.builder("search", "{}")
                                .status(ToolCallStatus.ERROR)
                                .error("timeout")
                                .build()));

        assertThat(call.error()).isEqualTo("timeout");
    }

    @Test
    void listSteps() {
        var conversationId = UUID.randomUUID();
        stubFor(get(urlPathEqualTo("/v1/reasoning/steps"))
                .withQueryParam("conversation_id", equalTo(conversationId.toString()))
                .willReturn(OpenApiContract.response("get", "/v1/reasoning/steps")));

        assertThat(await(client.reasoning().listSteps(conversationId))).isNotEmpty();
    }

    @Test
    void getToolStats() {
        stubFor(get(urlPathEqualTo("/v1/reasoning/tools/stats"))
                .withQueryParam("toolName", equalTo("search_hotels"))
                .willReturn(OpenApiContract.response("get", "/v1/reasoning/tools/stats")));

        var stats = await(client.reasoning().getToolStats("search_hotels"));

        assertThat(stats)
                .singleElement()
                .satisfies(tool -> assertThat(tool.getLastUsedAt()).isPresent());
    }

    @Test
    void getToolStatsOfEveryTool() {
        stubFor(get(urlPathEqualTo("/v1/reasoning/tools/stats"))
                .withQueryParam("toolName", absent())
                .willReturn(OpenApiContract.response("get", "/v1/reasoning/tools/stats")));

        assertThat(await(client.reasoning().getToolStats())).hasSize(1);
    }

    @Test
    void getSimilarTraces() {
        stubFor(post(urlEqualTo("/v1/reasoning/traces/similar"))
                .withRequestBody(equalToJson("{\"query\":\"plan a trip\",\"limit\":5,\"successOnly\":true}"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/traces/similar")));

        var traces = await(client.reasoning().getSimilarTraces("plan a trip", 5, true, null));

        assertThat(traces)
                .singleElement()
                .satisfies(trace -> assertThat(trace.steps())
                        .singleElement()
                        .satisfies(step -> assertThat(step.toolCalls()).hasSize(1)));
    }

    @Test
    void getSimilarTracesOfOneSessionAboveAScore() {
        var sessionId = UUID.randomUUID();
        stubFor(post(urlEqualTo("/v1/reasoning/traces/similar"))
                .withRequestBody(equalToJson("{\"query\":\"plan a trip\",\"limit\":3,\"successOnly\":false,"
                        + "\"minScore\":0.5,\"conversationId\":\"" + sessionId + "\"}"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/traces/similar")));

        assertThat(await(client.reasoning()
                        .getSimilarTraces(new TraceSearch("plan a trip", 3, false, 0.5, sessionId, null))))
                .hasSize(1);
    }

    @Test
    void searchSteps() {
        stubFor(post(urlEqualTo("/v1/reasoning/steps/search"))
                .withRequestBody(equalToJson("{\"query\":\"plan a trip\",\"limit\":5,\"minScore\":0.5}"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/steps/search")));

        var matches = await(client.reasoning().searchSteps(new StepSearch("plan a trip", 5, null, 0.5, null)));

        assertThat(matches).singleElement().satisfies(match -> {
            assertThat(match.step().id()).isNotNull();
            assertThat(match.step().toolCalls()).hasSize(1);
            assertThat(match.getTask()).isPresent();
        });
    }

    @Test
    void getEntityProvenance() {
        var entityId = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/reasoning/provenance/" + entityId))
                .willReturn(OpenApiContract.response("get", "/v1/reasoning/provenance/{entityId}")));

        assertThat(await(client.reasoning().getEntityProvenance(entityId)).entityId())
                .isNotNull();
    }

    @Test
    void getTraceByConversation() {
        var conversation = conversation();
        stubFor(get(urlEqualTo("/v1/reasoning/trace/" + conversation.id()))
                .willReturn(OpenApiContract.response("get", "/v1/reasoning/trace/{conversationId}")));

        assertThat(await(conversation.trace()).steps()).isNotEmpty();
    }

    @Test
    void explainStep() {
        stubFor(post(urlEqualTo("/v1/reasoning/steps"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/steps")));
        var step = await(conversation().recordStep(new NewAgentStep("why", "what")));
        stubFor(get(urlEqualTo("/v1/reasoning/explain/" + step.id()))
                .willReturn(OpenApiContract.response("get", "/v1/reasoning/explain/{stepId}")));

        assertThat(await(step.explanation()).toolCalls()).isNotEmpty();
    }

    @Test
    void cypher() {
        stubFor(post(urlEqualTo("/v1/query")).willReturn(OpenApiContract.response("post", "/v1/query")));

        assertThat(await(client.query().cypher("RETURN 1 AS n", Map.of("user_id", "alice")))
                        .columns())
                .isNotEmpty();
    }

    @Test
    void listApiKeys() {
        stubFor(get(urlEqualTo("/v1/auth/api-keys")).willReturn(OpenApiContract.response("get", "/v1/auth/api-keys")));

        assertThat(await(client.auth().listApiKeys())).isNotEmpty();
    }

    @Test
    void createApiKey() {
        stubFor(post(urlEqualTo("/v1/auth/api-keys"))
                .willReturn(OpenApiContract.response("post", "/v1/auth/api-keys")));

        assertThat(await(client.auth().createApiKey(new NewApiKey("ci", ApiKeyCategory.WORKSPACE, "ws-1")))
                        .id())
                .isNotNull();
    }

    @Test
    void revokeApiKey() {
        stubFor(delete(urlEqualTo("/v1/auth/api-keys/key-1"))
                .willReturn(OpenApiContract.response("delete", "/v1/auth/api-keys/{id}")));

        assertThatNoException().isThrownBy(() -> await(client.auth().revokeApiKey("key-1")));
    }

    @Test
    void revealApiKey() {
        stubFor(get(urlEqualTo("/v1/auth/api-keys/key-1/reveal"))
                .willReturn(OpenApiContract.response("get", "/v1/auth/api-keys/{id}/reveal")));

        assertThat(await(client.auth().revealApiKey("key-1")).key()).isNotNull();
    }

    @Test
    void rotateApiKey() {
        stubFor(post(urlEqualTo("/v1/auth/api-keys/key-1/rotate"))
                .willReturn(OpenApiContract.response("post", "/v1/auth/api-keys/{id}/rotate")));

        assertThat(await(client.auth().rotateApiKey("key-1")).key()).isNotNull();
    }

    @Test
    void refreshAccessToken() {
        stubFor(post(urlEqualTo("/v1/auth/refresh")).willReturn(OpenApiContract.response("post", "/v1/auth/refresh")));

        assertThat(await(client.auth().refreshAccessToken("refresh-fixture")).accessToken())
                .isNotNull();
    }

    private static final OntologyDocument SCHEMA = new OntologyDocument(
            new DomainInfo("travel", "Travel"), List.of(new EntityTypeDef("Hotel", "LOCATION")), List.of(), Map.of());

    @Test
    void listOntologies() {
        stubFor(get(urlEqualTo("/v1/ontologies")).willReturn(OpenApiContract.response("get", "/v1/ontologies")));

        assertThat(await(client.ontology().list())).isNotEmpty();
    }

    @Test
    void getOntology() {
        stubFor(get(urlEqualTo("/v1/ontologies/ont-1"))
                .willReturn(OpenApiContract.response("get", "/v1/ontologies/{id}")));

        assertThat(await(client.ontology().get("ont-1")).versions()).isNotEmpty();
    }

    @Test
    void getOntologyVersion() {
        stubFor(get(urlEqualTo("/v1/ontologies/ont-1/versions/2"))
                .willReturn(OpenApiContract.response("get", "/v1/ontologies/{id}/versions/{revision}")));

        assertThat(await(client.ontology().getVersion("ont-1", 2)).getDocument())
                .isPresent();
    }

    @Test
    void getActiveOntology() {
        stubFor(get(urlEqualTo("/v1/ontologies/active"))
                .willReturn(OpenApiContract.response("get", "/v1/ontologies/active")));

        assertThat(await(client.ontology().getActive()).versionId()).isNotNull();
    }

    @Test
    void cloneOntologyTemplate() {
        stubFor(post(urlEqualTo("/v1/ontologies/conservation/clone"))
                .willReturn(OpenApiContract.response("post", "/v1/ontologies/{id}/clone")));

        assertThat(await(client.ontology().cloneTemplate("conservation")).id()).isNotNull();
    }

    @Test
    void createOntology() {
        stubFor(post(urlEqualTo("/v1/ontologies")).willReturn(OpenApiContract.response("post", "/v1/ontologies")));

        assertThat(await(client.ontology().create(new NewOntologyRevision(SCHEMA, "strict", "first")))
                        .id())
                .isNotNull();
        verify(postRequestedFor(urlEqualTo("/v1/ontologies"))
                .withRequestBody(matchingJsonPath("$.ontology.entity_types[0].pole_type", equalTo("LOCATION"))));
    }

    @Test
    void updateOntology() {
        stubFor(put(urlEqualTo("/v1/ontologies/ont-1"))
                .willReturn(OpenApiContract.response("put", "/v1/ontologies/{id}")));

        assertThat(await(client.ontology().update("ont-1", new NewOntologyRevision(SCHEMA)))
                        .id())
                .isNotNull();
    }

    @Test
    void activateOntology() {
        stubFor(post(urlEqualTo("/v1/ontologies/active"))
                .willReturn(OpenApiContract.response("post", "/v1/ontologies/active")));

        assertThat(await(client.ontology().activate("ov-1")).id()).isNotNull();
    }

    @Test
    void deleteOntology() {
        stubFor(delete(urlEqualTo("/v1/ontologies/ont-1"))
                .willReturn(OpenApiContract.response("delete", "/v1/ontologies/{id}")));

        assertThatNoException().isThrownBy(() -> await(client.ontology().delete("ont-1")));
    }

    @Test
    void importOntologyDocument() {
        stubFor(post(urlEqualTo("/v1/ontologies/import"))
                .willReturn(OpenApiContract.response("post", "/v1/ontologies/import")));

        assertThat(await(client.ontology().importDocument(ImportDocument.ofContent("{}", "native")))
                        .warnings())
                .isNotEmpty();
    }

    @Test
    void diffOntology() {
        stubFor(get(urlEqualTo("/v1/ontologies/ont-1/diff?from=1&to=2"))
                .willReturn(OpenApiContract.response("get", "/v1/ontologies/{id}/diff")));

        assertThat(await(client.ontology().diff("ont-1", 1, 2)).entityTypes().added())
                .isNotEmpty();
    }

    @Test
    void migrateOntology() {
        stubFor(post(urlEqualTo("/v1/ontologies/ont-1/migrate"))
                .willReturn(OpenApiContract.response("post", "/v1/ontologies/{id}/migrate")));

        var spec = new MigrationSpec("ov-1", "ov-2", List.of(new TypeMapping("Lodging", "Hotel")));
        assertThat(await(client.ontology().migrate("ont-1", spec)).id()).isNotNull();
    }

    @Test
    void getOntologyMigration() {
        stubFor(get(urlEqualTo("/v1/ontologies/migrations/mig-1"))
                .willReturn(OpenApiContract.response("get", "/v1/ontologies/migrations/{job_id}")));

        assertThat(await(client.ontology().getMigration("mig-1")).id()).isNotNull();
    }

    @Test
    void listPendingTypes() {
        stubFor(get(urlEqualTo("/v1/ontologies/pending-types"))
                .willReturn(OpenApiContract.response("get", "/v1/ontologies/pending-types")));

        assertThat(await(client.ontology().listPendingTypes())).isNotEmpty();
    }

    @Test
    void listOntologyPendingTypes() {
        stubFor(get(urlEqualTo("/v1/ontologies/ont-1/pending-types"))
                .willReturn(OpenApiContract.response("get", "/v1/ontologies/{id}/pending-types")));

        assertThat(await(client.ontology().listPendingTypes("ont-1"))).isNotEmpty();
    }

    @Test
    void listPendingTypesRefusesABlankOntologyIdBeforeAnyRequest() {
        for (var blank : List.of("", "  ", "\t\n")) {
            assertThatThrownBy(() -> client.ontology().listPendingTypes(blank))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("ontologyId must not be blank");
        }
        verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void mapPendingType() {
        stubFor(post(urlEqualTo("/v1/ontologies/ont-1/pending-types/pt-1/map"))
                .willReturn(OpenApiContract.response("post", "/v1/ontologies/{id}/pending-types/{ptId}/map")));

        assertThat(await(client.ontology().mapPendingType("ont-1", "pt-1", "Hotel"))
                        .id())
                .isNotNull();
        verify(postRequestedFor(urlEqualTo("/v1/ontologies/ont-1/pending-types/pt-1/map"))
                .withRequestBody(matchingJsonPath("$.target", equalTo("Hotel"))));
    }

    @Test
    void getSkillCapabilities() {
        stubFor(get(urlEqualTo("/v1/skills/capabilities"))
                .willReturn(OpenApiContract.response("get", "/v1/skills/capabilities")));

        assertThat(await(client.skills().getCapabilities())).isNotNull();
    }

    @Test
    void readsASkillThatTheServiceSendsWithNullsAndNoListsAsNullsAndEmptyLists() {
        stubFor(get(urlEqualTo("/v1/skills/sk-1"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"skill\":{\"id\":\"sk-1\",\"leadingWord\":null,\"qualityReport\":null,"
                                + "\"coherenceScore\":null,\"coherenceCommunities\":0,\"attested\":false},"
                                + "\"versions\":[{\"version\":\"1.0.0\",\"groundingScore\":0.9,"
                                + "\"coverageScore\":0.7,\"piiFindings\":0,\"attested\":false,"
                                + "\"publishedAt\":null}]}")));

        var answer = await(client.skills().get("sk-1"));

        assertThat(answer.skill().id()).isEqualTo("sk-1");
        assertThat(answer.skill().leadingWord()).isNull();
        assertThat(answer.skill().coherenceScore()).isNull();
        assertThat(answer.skill().qualityReport()).isEmpty();
        assertThat(answer.versions()).singleElement().satisfies(version -> {
            assertThat(version.version()).isEqualTo("1.0.0");
            assertThat(version.publishedAt()).isNull();
        });
        assertThat(answer.steps()).isEmpty();
        assertThatThrownBy(() -> answer.versions().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void generateSkill() {
        stubFor(post(urlEqualTo("/v1/skills/generate"))
                .willReturn(OpenApiContract.response("post", "/v1/skills/generate")));

        await(client.skills()
                .generate(new GenerateSkill(
                        SkillScope.time(Instant.parse("2026-08-01T00:00:00Z"), Instant.parse("2026-09-01T00:00:00Z"))
                                .withUserId("alice"),
                        "book-a-hotel",
                        null,
                        SkillProcedureFormat.PROSE)));

        verify(postRequestedFor(urlEqualTo("/v1/skills/generate"))
                .withRequestBody(equalToJson("{\"scope\":{\"type\":\"time\",\"userId\":\"alice\","
                        + "\"from\":\"2026-08-01T00:00:00Z\",\"to\":\"2026-09-01T00:00:00Z\"},"
                        + "\"nameHint\":\"book-a-hotel\",\"procedureFormat\":\"prose\"}")));
    }

    @Test
    void getSkillRun() {
        stubFor(get(urlEqualTo("/v1/skills/runs/run-1"))
                .willReturn(OpenApiContract.response("get", "/v1/skills/runs/{id}")));

        assertThat(await(client.skills().getRun("run-1"))).isNotNull();
    }

    @Test
    void listSkills() {
        stubFor(get(urlEqualTo("/v1/skills")).willReturn(OpenApiContract.response("get", "/v1/skills")));

        assertThat(await(client.skills().list())).isNotNull();
    }

    @Test
    void getSkill() {
        stubFor(get(urlEqualTo("/v1/skills/sk-1")).willReturn(OpenApiContract.response("get", "/v1/skills/{id}")));

        assertThat(await(client.skills().get("sk-1"))).isNotNull();
    }

    @Test
    void reviewSkill() {
        stubFor(post(urlEqualTo("/v1/skills/sk-1/review"))
                .willReturn(OpenApiContract.response("post", "/v1/skills/{id}/review")));

        await(client.skills().review("sk-1", SkillReviewDecision.REJECT));

        verify(postRequestedFor(urlEqualTo("/v1/skills/sk-1/review"))
                .withRequestBody(equalToJson("{\"decision\":\"reject\"}")));
    }

    @Test
    void publishSkill() {
        stubFor(post(urlEqualTo("/v1/skills/sk-1/publish"))
                .willReturn(OpenApiContract.response("post", "/v1/skills/{id}/publish")));

        assertThat(await(client.skills().publish("sk-1"))).isNotNull();
    }

    @Test
    void deleteSkill() {
        stubFor(delete(urlEqualTo("/v1/skills/sk-1"))
                .willReturn(OpenApiContract.response("delete", "/v1/skills/{id}")));

        assertThat(await(client.skills().delete("sk-1"))).isNotNull();
    }

    @Test
    void listPublishedSkills() {
        stubFor(get(urlEqualTo("/v1/skills/published"))
                .willReturn(OpenApiContract.response("get", "/v1/skills/published")));

        assertThat(await(client.skills().listPublished())).isNotNull();
    }

    @Test
    void downloadSkill() {
        var zip =
                new byte[] {0x50, 0x4b, 0x05, 0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xff};
        stubFor(get(urlEqualTo("/v1/skills/sk-1/download"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/zip")
                        .withBody(zip)));

        assertThat(await(client.skills().download("sk-1"))).isEqualTo(zip);
    }

    @Test
    void verifySkill() {
        stubFor(get(urlEqualTo("/v1/skills/sk-1/verify?version=sv-1"))
                .willReturn(OpenApiContract.response("get", "/v1/skills/{id}/verify")));

        assertThat(await(client.skills().verify("sk-1", "sv-1"))).isNotNull();
    }

    @Test
    void explainSkillProvenance() {
        stubFor(get(urlEqualTo("/v1/skills/sk-1/explain-provenance"))
                .willReturn(OpenApiContract.response("get", "/v1/skills/{id}/explain-provenance")));

        assertThat(await(client.skills().explainProvenance("sk-1"))).isNotNull();
    }

    @Test
    void getSkillDrift() {
        stubFor(get(urlEqualTo("/v1/skills/sk-1/drift"))
                .willReturn(OpenApiContract.response("get", "/v1/skills/{id}/drift")));

        assertThat(await(client.skills().getDrift("sk-1"))).isNotNull();
    }

    @Test
    void getSkillGovernance() {
        stubFor(get(urlEqualTo("/v1/skills/governance"))
                .willReturn(OpenApiContract.response("get", "/v1/skills/governance")));

        assertThat(await(client.skills().getGovernance())).isNotNull();
    }

    @Test
    void previewSkillEdit() {
        stubFor(post(urlEqualTo("/v1/skills/sk-1/edit"))
                .willReturn(OpenApiContract.response("post", "/v1/skills/{id}/edit")));

        assertThat(await(client.skills().previewEdit("sk-1", List.of(SkillEditOp.reorder("step-2", 1)))))
                .isNotNull();

        verify(postRequestedFor(urlEqualTo("/v1/skills/sk-1/edit"))
                .withRequestBody(equalToJson("{\"ops\":[{\"op\":\"reorder\",\"stepId\":\"step-2\",\"position\":1}]}")));
    }

    @Test
    void commitSkillEdit() {
        stubFor(post(urlEqualTo("/v1/skills/sk-1/edit/commit"))
                .willReturn(OpenApiContract.response("post", "/v1/skills/{id}/edit/commit")));

        assertThat(await(client.skills().commitEdit("sk-1", List.of(SkillEditOp.retype("step-2", "script")), "sv-1")))
                .isNotNull();

        verify(postRequestedFor(urlEqualTo("/v1/skills/sk-1/edit/commit"))
                .withRequestBody(equalToJson("{\"ops\":[{\"op\":\"retype\",\"stepId\":\"step-2\","
                        + "\"kind\":\"script\"}],\"version\":\"sv-1\"}")));
    }

    @Test
    void extractSkillSubprocedure() {
        stubFor(post(urlEqualTo("/v1/skills/sk-1/extract-subprocedure"))
                .willReturn(OpenApiContract.response("post", "/v1/skills/{id}/extract-subprocedure")));

        assertThat(await(client.skills().extractSubprocedure("sk-1", List.of("step-1"))))
                .isNotNull();

        verify(postRequestedFor(urlEqualTo("/v1/skills/sk-1/extract-subprocedure"))
                .withRequestBody(equalToJson("{\"stepIds\":[\"step-1\"]}")));
    }

    private Conversation conversation() {
        stubFor(post(urlEqualTo("/v1/conversations"))
                .willReturn(OpenApiContract.response("post", "/v1/conversations")));
        return await(client.shortTerm().createConversation(new CreateConversation(null)));
    }

    @Test
    void createWorkspace() {
        stubFor(post(urlEqualTo("/v1/workspaces")).willReturn(OpenApiContract.response("post", "/v1/workspaces")));

        assertThat(await(client.workspace().create("travel")).id()).isNotNull();

        verify(postRequestedFor(urlEqualTo("/v1/workspaces")).withRequestBody(equalToJson("{\"name\":\"travel\"}")));
    }

    @Test
    void listWorkspaces() {
        stubFor(get(urlEqualTo("/v1/users/me/workspaces"))
                .willReturn(OpenApiContract.response("get", "/v1/users/me/workspaces")));

        assertThat(await(client.workspace().list())).isNotEmpty();
    }

    @Test
    void getWorkspace() {
        stubFor(get(urlEqualTo("/v1/workspace")).willReturn(OpenApiContract.response("get", "/v1/workspace")));

        assertThat(await(client.workspace().get()).createdAt()).isNotNull();
    }

    @Test
    void renameWorkspace() {
        stubFor(put(urlEqualTo("/v1/workspace")).willReturn(OpenApiContract.response("put", "/v1/workspace")));

        await(client.workspace().rename("travel"));

        verify(putRequestedFor(urlEqualTo("/v1/workspace")).withRequestBody(equalToJson("{\"name\":\"travel\"}")));
    }

    @Test
    void deleteWorkspace() {
        stubFor(delete(urlEqualTo("/v1/workspace")).willReturn(OpenApiContract.response("delete", "/v1/workspace")));

        assertThatNoException().isThrownBy(() -> await(client.workspace().delete()));
    }

    @Test
    void provisionWorkspace() {
        stubFor(post(urlEqualTo("/v1/workspace/provision"))
                .willReturn(OpenApiContract.response("post", "/v1/workspace/provision")));

        assertThat(await(client.workspace().provision("Jm9xk2Lr0a8Q")).status()).isNotNull();

        verify(postRequestedFor(urlEqualTo("/v1/workspace/provision"))
                .withRequestBody(equalToJson("{\"restoreFromArchive\":\"Jm9xk2Lr0a8Q\"}")));
    }

    @Test
    void reprovisionWorkspace() {
        stubFor(post(urlEqualTo("/v1/workspace/reprovision"))
                .willReturn(OpenApiContract.response("post", "/v1/workspace/reprovision")));

        assertThat(await(client.workspace().reprovision()).status()).isNotNull();
    }

    @Test
    void reprovisionWorkspaceFromASnapshot() {
        stubFor(post(urlEqualTo("/v1/workspace/reprovision"))
                .willReturn(OpenApiContract.response("post", "/v1/workspace/reprovision")));

        await(client.workspace().reprovision("Jm9xk2Lr0a8Q"));

        verify(postRequestedFor(urlEqualTo("/v1/workspace/reprovision"))
                .withRequestBody(equalToJson("{\"restoreFromArchive\":\"Jm9xk2Lr0a8Q\"}")));
    }

    @Test
    void listWorkspaceArchives() {
        stubFor(get(urlEqualTo("/v1/workspace/archives"))
                .willReturn(OpenApiContract.response("get", "/v1/workspace/archives")));

        assertThat(await(client.workspace().listArchives())).isNotEmpty();
    }

    @Test
    void listWorkspaceMembers() {
        stubFor(get(urlEqualTo("/v1/workspace/members"))
                .willReturn(OpenApiContract.response("get", "/v1/workspace/members")));

        assertThat(await(client.workspace().listMembers())).isNotEmpty();
    }

    @Test
    void inviteWorkspaceMember() {
        stubFor(post(urlEqualTo("/v1/workspace/members"))
                .willReturn(OpenApiContract.response("post", "/v1/workspace/members", 201)));

        var invite = await(client.workspace().inviteMember(NewInvitation.byEmail("ivy@example.com", InviteRole.ADMIN)));

        assertThat(invite.invitation()).isNotNull();
        verify(postRequestedFor(urlEqualTo("/v1/workspace/members"))
                .withRequestBody(equalToJson("{\"email\":\"ivy@example.com\",\"role\":\"admin\"}")));
    }

    @Test
    void removeWorkspaceMember() {
        stubFor(delete(urlEqualTo("/v1/workspace/members/u-1"))
                .willReturn(OpenApiContract.response("delete", "/v1/workspace/members/{userId}")));

        assertThatNoException().isThrownBy(() -> await(client.workspace().removeMember("u-1")));
    }

    @Test
    void listWorkspaceInvitations() {
        stubFor(get(urlEqualTo("/v1/workspace/invitations"))
                .willReturn(OpenApiContract.response("get", "/v1/workspace/invitations")));

        assertThat(await(client.workspace().listInvitations())).isNotEmpty();
    }

    @Test
    void revokeWorkspaceInvitation() {
        stubFor(delete(urlEqualTo("/v1/workspace/invitations/i-1"))
                .willReturn(OpenApiContract.response("delete", "/v1/workspace/invitations/{invitationId}")));

        assertThatNoException().isThrownBy(() -> await(client.workspace().revokeInvitation("i-1")));
    }

    @Test
    void listMyInvitations() {
        stubFor(get(urlEqualTo("/v1/users/me/invitations"))
                .willReturn(OpenApiContract.response("get", "/v1/users/me/invitations")));

        assertThat(await(client.workspace().listMyInvitations())).isNotEmpty();
    }

    @Test
    void acceptInvitation() {
        stubFor(post(urlEqualTo("/v1/users/me/invitations/i-1/accept"))
                .willReturn(OpenApiContract.response("post", "/v1/users/me/invitations/{invitationId}/accept")));

        assertThat(await(client.workspace().acceptInvitation("i-1")).id()).isNotNull();
    }

    @Test
    void declineInvitation() {
        stubFor(post(urlEqualTo("/v1/users/me/invitations/i-1/decline"))
                .willReturn(OpenApiContract.response("post", "/v1/users/me/invitations/{invitationId}/decline")));

        assertThatNoException().isThrownBy(() -> await(client.workspace().declineInvitation("i-1")));
    }

    @Test
    void leaveWorkspace() {
        stubFor(delete(urlEqualTo("/v1/users/me/workspaces/w-2"))
                .willReturn(OpenApiContract.response("delete", "/v1/users/me/workspaces/{workspaceId}")));

        assertThatNoException().isThrownBy(() -> await(client.workspace().leave("w-2")));
    }

    @Test
    void getWorkspaceDatabase() {
        stubFor(get(urlEqualTo("/v1/workspace/database"))
                .willReturn(OpenApiContract.response("get", "/v1/workspace/database")));

        assertThat(await(client.workspace().getDatabase()).connections()).isNotNull();
    }

    @Test
    void switchWorkspaceDatabase() {
        stubFor(put(urlEqualTo("/v1/workspace/database"))
                .willReturn(OpenApiContract.response("put", "/v1/workspace/database")));

        await(client.workspace()
                .switchDatabase(
                        DatabaseMode.EXTERNAL, new ExternalDatabase("neo4j+s://db.example.com", "nams", "secret")));

        verify(putRequestedFor(urlEqualTo("/v1/workspace/database"))
                .withRequestBody(equalToJson("{\"mode\":\"external\",\"connection\":{\"uri\":"
                        + "\"neo4j+s://db.example.com\",\"username\":\"nams\",\"password\":\"secret\"}}")));
    }

    @Test
    void readsTheAcceptedSwitchToAManagedDatabaseThatIsStillStarting() {
        stubFor(put(urlEqualTo("/v1/workspace/database"))
                .willReturn(OpenApiContract.response("put", "/v1/workspace/database", 202)));

        var accepted = await(client.workspace().switchDatabase(DatabaseMode.MANAGED, null));

        assertThat(accepted.retry()).isTrue();
        assertThat(accepted.message()).isNotNull();
    }

    @Test
    void testWorkspaceDatabaseConnection() {
        stubFor(post(urlEqualTo("/v1/workspace/database/test"))
                .willReturn(OpenApiContract.response("post", "/v1/workspace/database/test")));

        assertThat(await(client.workspace()
                                .testDatabaseConnection(
                                        new ExternalDatabase("neo4j+s://db.example.com", "nams", "secret", "memory")))
                        .success())
                .isTrue();
    }

    @Test
    void revealWorkspaceDatabaseCredentials() {
        stubFor(get(urlEqualTo("/v1/workspace/database/credentials"))
                .willReturn(OpenApiContract.response("get", "/v1/workspace/database/credentials")));

        assertThat(await(client.workspace().revealDatabaseCredentials())
                        .connection()
                        .password())
                .isNotNull();
    }

    @Test
    void getResolutionConfig() {
        stubFor(get(urlEqualTo("/v1/workspace/resolution"))
                .willReturn(OpenApiContract.response("get", "/v1/workspace/resolution")));

        assertThat(await(client.workspace().getResolutionConfig()).topK()).isNotNull();
    }

    @Test
    void setResolutionConfig() {
        stubFor(put(urlEqualTo("/v1/workspace/resolution"))
                .willReturn(OpenApiContract.response("put", "/v1/workspace/resolution")));

        await(client.workspace().setResolutionConfig(ResolutionConfig.defaults().withTypeStrict(false)));

        verify(putRequestedFor(urlEqualTo("/v1/workspace/resolution"))
                .withRequestBody(equalToJson("{\"type_strict\":false}")));
    }

    @Test
    void getRelationsConfig() {
        stubFor(get(urlEqualTo("/v1/workspace/relations"))
                .willReturn(OpenApiContract.response("get", "/v1/workspace/relations")));

        assertThat(await(client.workspace().getRelationsConfig()).effectiveAllowedTypes())
                .isNotEmpty();
    }

    @Test
    void setRelationsConfig() {
        stubFor(put(urlEqualTo("/v1/workspace/relations"))
                .willReturn(OpenApiContract.response("put", "/v1/workspace/relations")));

        await(client.workspace()
                .setRelationsConfig(RelationsConfig.defaults()
                        .withAllowedTypes(List.of("WORKS_AT"))
                        .withCustomDescriptions(Map.of("WORKS_AT", "Employment"))));

        verify(putRequestedFor(urlEqualTo("/v1/workspace/relations"))
                .withRequestBody(equalToJson(
                        "{\"allowed_types\":[\"WORKS_AT\"],\"custom_descriptions\":{\"WORKS_AT\":\"Employment\"}}")));
    }
}
