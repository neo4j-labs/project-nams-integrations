package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.auth.ApiKeyCategory;
import com.neo4jlabs.nams.auth.NewApiKey;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ConversationPurge;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageRole;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.entity.EntityLookup;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.entity.EntitySort;
import com.neo4jlabs.nams.entity.GetEntityGraph;
import com.neo4jlabs.nams.entity.GraphExpansion;
import com.neo4jlabs.nams.entity.ListEntities;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.entity.NewRelationship;
import com.neo4jlabs.nams.entity.RelatedEntityLookup;
import com.neo4jlabs.nams.entity.SortOrder;
import com.neo4jlabs.nams.exception.MemoryClientException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.exception.ResponseDecodingException;
import com.neo4jlabs.nams.ontology.ImportDocument;
import com.neo4jlabs.nams.ontology.MigrationSpec;
import com.neo4jlabs.nams.ontology.NewOntologyRevision;
import com.neo4jlabs.nams.ontology.OntologyDocument;
import com.neo4jlabs.nams.reasoning.ListTraces;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.reasoning.StepSearch;
import com.neo4jlabs.nams.reasoning.ToolCall;
import com.neo4jlabs.nams.reasoning.ToolCallStatus;
import com.neo4jlabs.nams.review.ReviewAction;
import com.neo4jlabs.nams.skill.GenerateSkill;
import com.neo4jlabs.nams.skill.SkillEditOp;
import com.neo4jlabs.nams.skill.SkillReviewDecision;
import com.neo4jlabs.nams.skill.SkillScope;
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
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class BridgeTransportTest {
    private static final ExternalDatabase EXTERNAL = new ExternalDatabase("neo4j+s://db.example.com", "nams", "secret");

    private static final UUID CONVERSATION = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");
    private static final UUID MESSAGE = UUID.fromString("3b3af5b6-2bff-41fc-bdb2-c72e63822d47");
    private static final UUID OTHER_MESSAGE = UUID.fromString("0e8b6c63-1b9a-4b55-9c1e-6a0f41d2f6aa");

    @Test
    void addMessagePostsTheBridgeMethodWithTheConversationAsSession(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_message")).willReturn(okJson("""
                {"id":"%s","role":"user","content":"hello","timestamp":"2026-11-09T10:00:00Z",
                 "embedding":null,"metadata":{"source":"bridge"}}
                """.formatted(MESSAGE))));

        var message = await(bridge(server)
                .shortTerm()
                .addMessage(CONVERSATION, new NewMessage(MessageRole.USER, "hello", Map.of("source", "test"))));

        assertThat(message)
                .usingRecursiveComparison()
                .isEqualTo(new Message(MESSAGE, MessageRole.USER, "hello", Map.of("source", "bridge")));
        verify(postRequestedFor(urlEqualTo("/add_message"))
                .withHeader("Content-Type", equalTo("application/json"))
                .withRequestBody(equalToJson("""
                        {"session_id":"%s","role":"user","content":"hello","metadata":{"source":"test"}}
                        """.formatted(CONVERSATION))));
    }

    @Test
    void theConversationHandleReadsTheBridgeConversationNewestFirst(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_conversation"))
                .willReturn(okJson("""
                {"id":"%s","session_id":"%s","title":null,"created_at":"2026-11-09T10:00:00Z",
                 "updated_at":null,"messages":[
                   {"id":"%s","role":"user","content":"first","timestamp":"2026-11-09T10:00:00Z","metadata":{}},
                   {"id":"%s","role":"assistant","content":"second","timestamp":"2026-11-09T10:00:01Z","metadata":{}}]}
                """.formatted(UUID.randomUUID(), CONVERSATION, MESSAGE, OTHER_MESSAGE))));

        var messages = await(new Conversation(bridge(server), CONVERSATION, null).messages(2));

        assertThat(messages).extracting(Message::content).containsExactly("second", "first");
        assertThat(messages).extracting(Message::id).containsExactly(OTHER_MESSAGE, MESSAGE);
        verify(postRequestedFor(urlEqualTo("/get_conversation"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\",\"limit\":2}".formatted(CONVERSATION))));
    }

    @Test
    void bridgeTimestampsWithoutAnOffsetAreUtc(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_sessions")).willReturn(okJson("""
                [{"session_id":"%s","message_count":1,"created_at":"2026-11-09T10:00:00.123456",
                  "updated_at":"2026-11-09T12:00:00+02:00"}]
                """.formatted(CONVERSATION))));

        var session = await(bridge(server).shortTerm().listSessions(1)).get(0);

        assertThat(session.createdAt()).isEqualTo(Instant.parse("2026-11-09T10:00:00.123456Z"));
        assertThat(session.updatedAt()).isEqualTo(Instant.parse("2026-11-09T10:00:00Z"));
    }

    @Test
    void recordToolCallSendsThePayloadsAsJson(WireMockRuntimeInfo server) {
        var step = UUID.randomUUID();
        var call = UUID.randomUUID();
        stubFor(post(urlEqualTo("/record_tool_call")).willReturn(okJson("""
                {"id":"%s","tool_name":"weather","arguments":{"city":"Paris"},"result":{"temp":21},
                 "status":"failure","duration_ms":150,"error":null}
                """.formatted(call))));

        var recorded = await(bridge(server)
                .reasoning()
                .recordToolCall(
                        step,
                        NewToolCall.builder("weather", "{\"city\":\"Paris\"}")
                                .output("{\"temp\":21}")
                                .status(ToolCallStatus.FAILURE)
                                .duration(Duration.ofMillis(150))
                                .build()));

        assertThat(recorded)
                .usingRecursiveComparison()
                .isEqualTo(new ToolCall(
                        call,
                        step,
                        "weather",
                        "{\"city\":\"Paris\"}",
                        "{\"temp\":21}",
                        ToolCallStatus.FAILURE,
                        Duration.ofMillis(150),
                        null));
        verify(postRequestedFor(urlEqualTo("/record_tool_call")).withRequestBody(equalToJson("""
                {"step_id":"%s","tool_name":"weather","arguments":{"city":"Paris"},"result":{"temp":21},
                 "status":"failure","duration_ms":150}
                """.formatted(step))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "[\"a\"]", "42"})
    void recordToolCallNeedsAJsonObjectInputForTheBridgeArguments(String input, WireMockRuntimeInfo server) {
        var future = bridge(server)
                .reasoning()
                .recordToolCall(
                        UUID.randomUUID(), NewToolCall.builder("weather", input).build());

        assertThatThrownBy(() -> await(future))
                .isExactlyInstanceOf(MemoryClientException.class)
                .hasMessage("recordToolCall could not encode request JSON");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 501})
    void bridgeErrorsKeepTheirStatusAndMessage(int status, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_message"))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"KeyError: 'role'\"}")));

        var future = bridge(server).shortTerm().addMessage(CONVERSATION, NewMessage.user("hello"));

        assertThatThrownBy(() -> await(future)).isInstanceOfSatisfying(MemoryServiceException.class, failure -> {
            assertThat(failure.operation()).isEqualTo("addMessage");
            assertThat(failure.statusCode()).isEqualTo(status);
            assertThat(failure.responseBodyExcerpt()).isEqualTo("{\"error\":\"KeyError: 'role'\"}");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"messages\":null}", "[]"})
    void aConversationWithoutMessagesFailsDecoding(String body, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_conversation")).willReturn(okJson(body)));

        assertThatThrownBy(() -> await(bridge(server).shortTerm().getConversation(CONVERSATION)))
                .isInstanceOf(ResponseDecodingException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[{\"session_id\":\"tck-session-alpha\",\"message_count\":1}]", "[{\"message_count\":1}]"})
    void aSessionThatIsNotAConversationIdentityFailsDecoding(String body, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_sessions")).willReturn(okJson(body)));

        assertThatThrownBy(() -> await(bridge(server).shortTerm().listSessions(10)))
                .isInstanceOf(ResponseDecodingException.class);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("hostedOnlyOperations")
    void hostedOnlyOperationsFailWithoutARequest(
            String operation, Function<MemoryClient, CompletableFuture<?>> call, WireMockRuntimeInfo server) {
        var future = call.apply(bridge(server));

        assertThatThrownBy(() -> await(future)).isInstanceOfSatisfying(NotSupportedException.class, failure -> {
            assertThat(failure.operation()).isEqualTo(operation);
            assertThat(failure).hasMessageContaining("bridge transport");
        });
        assertThat(getAllServeEvents()).isEmpty();
    }

    static Stream<Arguments> hostedOnlyOperations() {
        return Stream.of(
                operation("deleteUserMemory", client -> client.deleteUserMemory("alice")),
                operation("listApiKeys", client -> client.auth().listApiKeys()),
                operation(
                        "createApiKey",
                        client -> client.auth().createApiKey(new NewApiKey("ci", ApiKeyCategory.ADMIN))),
                operation("revokeApiKey", client -> client.auth().revokeApiKey("key-1")),
                operation("rotateApiKey", client -> client.auth().rotateApiKey("key-1")),
                operation("revealApiKey", client -> client.auth().revealApiKey("key-1")),
                operation("refreshAccessToken", client -> client.auth().refreshAccessToken("refresh-1")),
                operation(
                        "deleteConversation",
                        client -> client.shortTerm().deleteConversation(CONVERSATION, ConversationPurge.EXTRACTED)),
                operation("getExtractionStatus", client -> client.shortTerm().getExtractionStatus(CONVERSATION)),
                operation("countEntities", client -> client.longTerm().countEntities(null)),
                operation(
                        "bulkAddEntities",
                        client -> client.longTerm()
                                .bulkAddEntities(List.of(new NewEntity("Acme", "ORGANIZATION", null, null)))),
                operation(
                        "bulkAddRelationships",
                        client -> client.longTerm()
                                .bulkAddRelationships(List.of(
                                        new NewRelationship(CONVERSATION, CONVERSATION, "KNOWS", null, null, null)))),
                operation(
                        "expandGraph",
                        client -> client.longTerm()
                                .expandGraph(new GraphExpansion(CONVERSATION.toString(), null, null, null))),
                operation("listReviews", client -> client.reviews().list()),
                operation("getReviewStats", client -> client.reviews().getStats()),
                operation(
                        "decideReview",
                        client -> client.reviews().decide(CONVERSATION, CONVERSATION, ReviewAction.REJECT)),
                operation("reopenReview", client -> client.reviews().reopen(CONVERSATION, CONVERSATION)),
                operation("getSkillCapabilities", client -> client.skills().getCapabilities()),
                operation("generateSkill", client -> client.skills().generate(SkillScope.workspace())),
                operation("getSkillRun", client -> client.skills().getRun("run-1")),
                operation("listSkills", client -> client.skills().list()),
                operation("getSkill", client -> client.skills().get("sk-1")),
                operation("reviewSkill", client -> client.skills().review("sk-1", SkillReviewDecision.APPROVE)),
                operation("publishSkill", client -> client.skills().publish("sk-1")),
                operation("deleteSkill", client -> client.skills().delete("sk-1")),
                operation("listPublishedSkills", client -> client.skills().listPublished()),
                operation("downloadSkill", client -> client.skills().download("sk-1")),
                operation("verifySkill", client -> client.skills().verify("sk-1")),
                operation("explainSkillProvenance", client -> client.skills().explainProvenance("sk-1")),
                operation("getSkillDrift", client -> client.skills().getDrift("sk-1")),
                operation("getSkillGovernance", client -> client.skills().getGovernance()),
                operation(
                        "previewSkillEdit",
                        client -> client.skills().previewEdit("sk-1", List.of(SkillEditOp.remove("step-1")))),
                operation(
                        "commitSkillEdit",
                        client -> client.skills().commitEdit("sk-1", List.of(SkillEditOp.remove("step-1")))),
                operation(
                        "extractSkillSubprocedure",
                        client -> client.skills().extractSubprocedure("sk-1", List.of("step-1"))),
                operation("listOntologies", client -> client.ontology().list()),
                operation("getOntology", client -> client.ontology().get("ont-1")),
                operation("getOntologyVersion", client -> client.ontology().getVersion("ont-1", 1)),
                operation("getActiveOntology", client -> client.ontology().getActive()),
                operation("cloneOntologyTemplate", client -> client.ontology().cloneTemplate("legal")),
                operation(
                        "createOntology",
                        client -> client.ontology()
                                .create(new NewOntologyRevision(new OntologyDocument(null, null, null, null)))),
                operation(
                        "updateOntology",
                        client -> client.ontology()
                                .update(
                                        "ont-1",
                                        new NewOntologyRevision(new OntologyDocument(null, null, null, null)))),
                operation("activateOntology", client -> client.ontology().activate("ov-1")),
                operation("deleteOntology", client -> client.ontology().delete("ont-1")),
                operation(
                        "importOntologyDocument",
                        client -> client.ontology().importDocument(ImportDocument.ofContent("{}", null))),
                operation("diffOntology", client -> client.ontology().diff("ont-1", 1, 2)),
                operation(
                        "migrateOntology",
                        client -> client.ontology().migrate("ont-1", new MigrationSpec("ov-1", "ov-2", List.of()))),
                operation("getOntologyMigration", client -> client.ontology().getMigration("mig-1")),
                operation("listPendingTypes", client -> client.ontology().listPendingTypes()),
                operation("listPendingTypes", client -> client.ontology().listPendingTypes("ont-1")),
                operation("mapPendingType", client -> client.ontology().mapPendingType("ont-1", "pt-1", "Case")),
                operation("searchSteps", client -> client.reasoning().searchSteps(new StepSearch("hotels", null))),
                operation(
                        "linkTraceToMessage",
                        client -> client.reasoning().linkTraceToMessage(CONVERSATION, CONVERSATION)),
                operation("createWorkspace", client -> client.workspace().create("travel")),
                operation("listWorkspaces", client -> client.workspace().list()),
                operation("getWorkspace", client -> client.workspace().get()),
                operation("renameWorkspace", client -> client.workspace().rename("travel")),
                operation("deleteWorkspace", client -> client.workspace().delete()),
                operation("provisionWorkspace", client -> client.workspace().provision()),
                operation("reprovisionWorkspace", client -> client.workspace().reprovision()),
                operation("listWorkspaceArchives", client -> client.workspace().listArchives()),
                operation("listWorkspaceMembers", client -> client.workspace().listMembers()),
                operation(
                        "inviteWorkspaceMember",
                        client -> client.workspace()
                                .inviteMember(NewInvitation.byEmail("ivy@example.com", InviteRole.VIEWER))),
                operation("removeWorkspaceMember", client -> client.workspace().removeMember("u-1")),
                operation(
                        "listWorkspaceInvitations", client -> client.workspace().listInvitations()),
                operation(
                        "revokeWorkspaceInvitation",
                        client -> client.workspace().revokeInvitation("i-1")),
                operation("listMyInvitations", client -> client.workspace().listMyInvitations()),
                operation("acceptInvitation", client -> client.workspace().acceptInvitation("i-1")),
                operation("declineInvitation", client -> client.workspace().declineInvitation("i-1")),
                operation("leaveWorkspace", client -> client.workspace().leave("ws-1")),
                operation("getWorkspaceDatabase", client -> client.workspace().getDatabase()),
                operation(
                        "switchWorkspaceDatabase",
                        client -> client.workspace().switchDatabase(DatabaseMode.EXTERNAL, EXTERNAL)),
                operation(
                        "testWorkspaceDatabaseConnection",
                        client -> client.workspace().testDatabaseConnection(EXTERNAL)),
                operation(
                        "revealWorkspaceDatabaseCredentials",
                        client -> client.workspace().revealDatabaseCredentials()),
                operation("getResolutionConfig", client -> client.workspace().getResolutionConfig()),
                operation(
                        "setResolutionConfig",
                        client -> client.workspace()
                                .setResolutionConfig(ResolutionConfig.defaults().withTopK(10))),
                operation("getRelationsConfig", client -> client.workspace().getRelationsConfig()),
                operation(
                        "setRelationsConfig",
                        client -> client.workspace()
                                .setRelationsConfig(RelationsConfig.defaults().withAllowedTypes(List.of("WORKS_AT")))));
    }

    @Test
    void hostedOnlyOperationsKeepTheirDocumentedArgumentChecks(WireMockRuntimeInfo server) {
        var client = bridge(server);

        assertThatThrownBy(() -> client.shortTerm().bulkAddMessages(CONVERSATION, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        client.shortTerm().bulkAddMessages(CONVERSATION, Arrays.asList(NewMessage.user("hi"), null)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.deleteUserMemory(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("userId");
        assertThatThrownBy(() -> client.deleteUserMemory(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> client.skills().generate((GenerateSkill) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("request");
        assertThatThrownBy(() -> client.skills().review("sk-1", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("decision");
        assertThatThrownBy(() -> client.workspace().inviteMember(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("invitation");
        assertThatThrownBy(() -> client.workspace().switchDatabase(null, EXTERNAL))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("mode");
        assertThatThrownBy(() -> client.workspace().testDatabaseConnection(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("connection");
        assertThatThrownBy(() -> client.workspace().setResolutionConfig(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("config");
        assertThatThrownBy(() -> client.workspace().setRelationsConfig(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("config");
        assertThatThrownBy(() -> client.ontology().listPendingTypes(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("ontologyId must not be blank");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("userScopedOperations")
    void aUserFailsWithoutARequest(
            String operation, Function<MemoryClient, CompletableFuture<?>> call, WireMockRuntimeInfo server) {
        var future = call.apply(bridge(server));

        assertThatThrownBy(() -> await(future)).isInstanceOfSatisfying(NotSupportedException.class, failure -> {
            assertThat(failure.operation()).isEqualTo(operation);
            assertThat(failure).hasMessageContaining("bridge transport");
        });
        assertThat(getAllServeEvents()).isEmpty();
    }

    static Stream<Arguments> userScopedOperations() {
        return Stream.of(
                operation(
                        "listConversations",
                        client -> client.shortTerm().listConversations(new ListConversations(10, "alice"))),
                operation(
                        "searchMessages",
                        client -> client.shortTerm()
                                .searchMessages(new MessageSearch("hotels", null, 10, null, "alice"))),
                operation(
                        "addEntity",
                        client -> client.longTerm().addEntity(new NewEntity("Acme", "ORGANIZATION", null, "alice"))),
                operation(
                        "searchEntities",
                        client -> client.longTerm().searchEntities(new EntitySearch("Acme", null, 10, "alice"))),
                operation(
                        "listEntities",
                        client -> client.longTerm().listEntities(new ListEntities(null, null, "alice"))),
                operation("getEntity", client -> client.longTerm().getEntity(CONVERSATION, "alice")),
                operation("getEntityHistory", client -> client.longTerm().getEntityHistory(CONVERSATION, "alice")),
                operation("getEntityGraph", client -> client.longTerm().getEntityGraph(new GetEntityGraph("alice"))),
                operation(
                        "getEntityByName",
                        client -> client.longTerm().getEntityByName(new EntityLookup("Acme", null, "alice"))),
                operation(
                        "getRelatedEntities",
                        client -> client.longTerm()
                                .getRelatedEntities(new RelatedEntityLookup(CONVERSATION, null, 1, null, "alice"))),
                operation(
                        "addRelationship",
                        client -> client.longTerm()
                                .addRelationship(new NewRelationship(
                                        CONVERSATION, CONVERSATION, "KNOWS", null, Map.of(), "alice"))),
                operation(
                        "getSimilarTraces",
                        client -> client.reasoning().getSimilarTraces("Find a hotel", 5, true, "alice")),
                operation(
                        "listTraces",
                        client -> client.reasoning().listTraces(new ListTraces(null, null, null, "alice"))));
    }

    @Test
    void aBlankUserIsRefusedBeforeAnyRequest(WireMockRuntimeInfo server) {
        var client = bridge(server);

        assertThatThrownBy(() -> client.longTerm().getEntity(CONVERSATION, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> client.longTerm().getEntityHistory(CONVERSATION, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new GetEntityGraph(10, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new GetEntityGraph(null, " ", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> client.longTerm().countEntities(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> client.longTerm()
                        .addRelationship(new NewRelationship(CONVERSATION, CONVERSATION, "KNOWS", null, Map.of(), "")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> client.reasoning().getSimilarTraces("Find a hotel", 5, true, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @ParameterizedTest(name = "{1} with {0}")
    @MethodSource("optionsOnlyTheHostedServiceTakes")
    void anOptionOnlyTheHostedServiceTakesFailsWithoutARequest(
            String option,
            String operation,
            Function<MemoryClient, CompletableFuture<?>> call,
            WireMockRuntimeInfo server) {
        var future = call.apply(bridge(server));

        assertThatThrownBy(() -> await(future)).isInstanceOfSatisfying(NotSupportedException.class, failure -> {
            assertThat(failure.operation()).isEqualTo(operation);
            assertThat(failure)
                    .hasMessage(operation + " takes no " + option + " on the bridge transport: it is REST-only");
        });
        assertThat(getAllServeEvents()).isEmpty();
    }

    static Stream<Arguments> optionsOnlyTheHostedServiceTakes() {
        return Stream.of(
                option(
                        "cursor",
                        "listConversations",
                        client -> client.shortTerm().listConversations(new ListConversations(10, null, "cur-1"))),
                option(
                        "properties",
                        "addEntity",
                        client -> client.longTerm()
                                .addEntity(new NewEntity("Acme", "ORGANIZATION", null, Map.of("city", "Bern"), null))),
                option(
                        "type",
                        "searchEntities",
                        client -> client.longTerm().searchEntities(new EntitySearch("Acme", "ORGANIZATION", 10, null))),
                option(
                        "type",
                        "getEntityByName",
                        client -> client.longTerm().getEntityByName(new EntityLookup("Acme", "ORGANIZATION", null))),
                option(
                        "limit",
                        "getEntityGraph",
                        client -> client.longTerm().getEntityGraph(new GetEntityGraph(10, null))),
                option(
                        "type",
                        "getEntityGraph",
                        client ->
                                client.longTerm().getEntityGraph(new GetEntityGraph(null, null, "PERSON", null, null))),
                option(
                        "from",
                        "getEntityGraph",
                        client -> client.longTerm()
                                .getEntityGraph(new GetEntityGraph(null, null, null, Instant.EPOCH, null))),
                option(
                        "to",
                        "getEntityGraph",
                        client -> client.longTerm()
                                .getEntityGraph(new GetEntityGraph(null, null, null, null, Instant.EPOCH))),
                option(
                        "sort",
                        "listEntities",
                        client -> client.longTerm()
                                .listEntities(
                                        new ListEntities(null, null, null, EntitySort.NAME, null, null, null, null))),
                option(
                        "order",
                        "listEntities",
                        client -> client.longTerm()
                                .listEntities(
                                        new ListEntities(null, null, null, null, SortOrder.ASC, null, null, null))),
                option(
                        "cursor",
                        "listEntities",
                        client -> client.longTerm()
                                .listEntities(new ListEntities(null, null, null, null, null, "cur-1", null, null))),
                option(
                        "from",
                        "listEntities",
                        client -> client.longTerm()
                                .listEntities(
                                        new ListEntities(null, null, null, null, null, null, Instant.EPOCH, null))),
                option(
                        "to",
                        "listEntities",
                        client -> client.longTerm()
                                .listEntities(
                                        new ListEntities(null, null, null, null, null, null, null, Instant.EPOCH))),
                option(
                        "confidence",
                        "addRelationship",
                        client -> client.longTerm()
                                .addRelationship(
                                        new NewRelationship(CONVERSATION, CONVERSATION, "KNOWS", 0.8, Map.of(), null))),
                option(
                        "limit",
                        "getRelatedEntities",
                        client -> client.longTerm()
                                .getRelatedEntities(new RelatedEntityLookup(CONVERSATION, null, 1, 10, null))),
                option(
                        "offset",
                        "listTraces",
                        client -> client.reasoning().listTraces(new ListTraces(null, null, 0, null))),
                option("offset", "cypher", client -> client.query().cypher("RETURN 1", Map.of(), 1000)));
    }

    private static Arguments option(
            String option, String operation, Function<MemoryClient, CompletableFuture<?>> call) {
        return Arguments.of(option, operation, call);
    }

    private static Arguments operation(String name, Function<MemoryClient, CompletableFuture<?>> call) {
        return Arguments.of(name, call);
    }

    private static MemoryClient bridge(WireMockRuntimeInfo server) {
        return MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl())
                .build());
    }
}
