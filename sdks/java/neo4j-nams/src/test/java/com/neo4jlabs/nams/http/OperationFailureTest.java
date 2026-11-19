package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.auth.ApiKeyCategory;
import com.neo4jlabs.nams.auth.NewApiKey;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.entity.NewPreference;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.reasoning.NewAgentStep;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.skill.SkillReviewDecision;
import com.neo4jlabs.nams.skill.SkillScope;
import com.neo4jlabs.nams.workspace.DatabaseMode;
import com.neo4jlabs.nams.workspace.ExternalDatabase;
import com.neo4jlabs.nams.workspace.InviteRole;
import com.neo4jlabs.nams.workspace.NewInvitation;
import com.neo4jlabs.nams.workspace.RelationsConfig;
import com.neo4jlabs.nams.workspace.ResolutionConfig;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** Every operation that sends a request reports a failed response as a {@link MemoryServiceException}. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class OperationFailureTest {
    private static final ExternalDatabase EXTERNAL = new ExternalDatabase("neo4j+s://db.example.com", "nams", "secret");
    private static final UUID ID = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");

    @ParameterizedTest(name = "{0}")
    @MethodSource("bridgeOperations")
    void aBridgeErrorKeepsItsStatusAndMessage(
            String operation, Function<MemoryClient, CompletableFuture<?>> call, WireMockRuntimeInfo server) {
        stubFor(any(anyUrl())
                .willReturn(aResponse()
                        .withStatus(500)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"KeyError: 'x'\"}")));

        assertFailure(operation, call.apply(BridgeShortTermMemoryTest.bridge(server)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("restOperations")
    void aServiceErrorKeepsItsStatusAndMessage(
            String operation, Function<MemoryClient, CompletableFuture<?>> call, WireMockRuntimeInfo server) {
        stubFor(any(anyUrl())
                .willReturn(aResponse()
                        .withStatus(500)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"KeyError: 'x'\"}")));

        assertFailure(operation, call.apply(RestShortTermMemoryTest.rest(server)));
    }

    private static void assertFailure(String operation, CompletableFuture<?> future) {
        assertThatThrownBy(() -> await(future)).isInstanceOfSatisfying(MemoryServiceException.class, failure -> {
            assertThat(failure.operation()).isEqualTo(operation);
            assertThat(failure.statusCode()).isEqualTo(500);
            assertThat(failure.responseBodyExcerpt()).isEqualTo("{\"error\":\"KeyError: 'x'\"}");
        });
    }

    /** The operations that both transports send and fail on any error status. */
    static Stream<Arguments> sharedOperations() {
        return Stream.of(
                operation("searchMessages", client -> client.shortTerm().searchMessages("q")),
                operation("addMessage", client -> client.shortTerm().addMessage(ID, NewMessage.user("hi"))),
                operation("getConversation", client -> client.shortTerm().getConversation(ID)),
                operation("clearAllData", MemoryClient::clearAllData),
                operation("listSessions", client -> client.shortTerm().listSessions()),
                operation("clearSession", client -> client.shortTerm().clearSession(ID)),
                operation(
                        "createConversation",
                        client -> client.shortTerm().createConversation(new CreateConversation())),
                operation(
                        "listConversations", client -> client.shortTerm().listConversations(new ListConversations(5))),
                operation(
                        "getConversationMetadata", client -> client.shortTerm().getConversationMetadata(ID)),
                operation("deleteConversation", client -> client.shortTerm().deleteConversation(ID)),
                operation("getContext", client -> client.shortTerm().getContext(ID)),
                operation(
                        "bulkAddMessages",
                        client -> client.shortTerm().bulkAddMessages(ID, List.of(NewMessage.user("hi")))),
                operation("getObservations", client -> client.shortTerm().getObservations(ID)),
                operation("getReflections", client -> client.shortTerm().getReflections(ID)),
                operation("searchMessages", client -> client.shortTerm().searchMessages(new MessageSearch("q", ID))),
                operation("addEntity", client -> client.longTerm().addEntity(new NewEntity("Acme", "organization"))),
                operation("searchEntities", client -> client.longTerm().searchEntities("Acme")),
                operation("getEntityByName", client -> client.longTerm().getEntityByName("Acme")),
                operation("addRelationship", client -> client.longTerm().addRelationship(ID, ID, "KNOWS")),
                operation("listEntities", client -> client.longTerm().listEntities()),
                operation("getEntity", client -> client.longTerm().getEntity(ID)),
                operation("deleteEntity", client -> client.longTerm().deleteEntity(ID)),
                operation("getEntityHistory", client -> client.longTerm().getEntityHistory(ID)),
                operation("updateEntity", client -> client.longTerm().updateEntity(ID, new EntityUpdate("Acme", null))),
                operation("mergeEntities", client -> client.longTerm().mergeEntities(ID, ID)),
                operation("mergeDuplicateEntities", client -> client.longTerm().mergeDuplicateEntities(ID, ID)),
                operation("getEntityGraph", client -> client.longTerm().getEntityGraph()),
                operation("startTrace", client -> client.reasoning().startTrace(ID, "task")),
                operation("addStep", client -> client.reasoning().addStep(ID, new NewReasoningStep("t", "a", null))),
                operation("completeTrace", client -> client.reasoning().completeTrace(ID)),
                operation("getTraceWithSteps", client -> client.reasoning().getTraceWithSteps(ID)),
                operation("listTraces", client -> client.reasoning().listTraces()),
                operation("recordStep", client -> client.reasoning().recordStep(ID, new NewAgentStep("why", "act"))),
                operation("listSteps", client -> client.reasoning().listSteps(ID)),
                operation(
                        "recordToolCall",
                        client -> client.reasoning()
                                .recordToolCall(
                                        ID, NewToolCall.builder("t", "{}").build())),
                operation("explainStep", client -> client.reasoning().explainStep(ID)),
                operation("getTraceByConversation", client -> client.reasoning().getTraceByConversation(ID)),
                operation("getEntityProvenance", client -> client.reasoning().getEntityProvenance(ID)),
                operation("getToolStats", client -> client.reasoning().getToolStats()),
                operation("getSimilarTraces", client -> client.reasoning().getSimilarTraces("task")),
                operation("cypher", client -> client.query().cypher("RETURN 1")));
    }

    static Stream<Arguments> bridgeOperations() {
        return Stream.concat(
                sharedOperations(),
                Stream.of(
                        operation(
                                "setEntityFeedback", client -> client.longTerm().setEntityFeedback(ID, 0.5, true)),
                        operation("deleteMessage", client -> client.shortTerm().deleteMessage(ID)),
                        operation(
                                "addPreference",
                                client -> client.longTerm().addPreference(new NewPreference("c", "p"))),
                        operation("addFact", client -> client.longTerm().addFact("s", "p", "o")),
                        operation(
                                "searchPreferences", client -> client.longTerm().searchPreferences("q")),
                        operation(
                                "getRelatedEntities",
                                client -> client.longTerm().getRelatedEntities(ID))));
    }

    static Stream<Arguments> restOperations() {
        return Stream.concat(
                sharedOperations(),
                Stream.of(
                        operation("connect", MemoryClient::connect),
                        operation("deleteUserMemory", client -> client.deleteUserMemory("alice")),
                        operation("listApiKeys", client -> client.auth().listApiKeys()),
                        operation(
                                "createApiKey",
                                client -> client.auth().createApiKey(new NewApiKey("ci", ApiKeyCategory.ADMIN))),
                        operation("revokeApiKey", client -> client.auth().revokeApiKey("key")),
                        operation("rotateApiKey", client -> client.auth().rotateApiKey("key")),
                        operation("revealApiKey", client -> client.auth().revealApiKey("key")),
                        operation("refreshAccessToken", client -> client.auth().refreshAccessToken("token")),
                        operation(
                                "getSkillCapabilities",
                                client -> client.skills().getCapabilities()),
                        operation("generateSkill", client -> client.skills().generate(SkillScope.workspace())),
                        operation("getSkillRun", client -> client.skills().getRun("run-1")),
                        operation("listSkills", client -> client.skills().list()),
                        operation("getSkill", client -> client.skills().get("sk-1")),
                        operation("reviewSkill", client -> client.skills().review("sk-1", SkillReviewDecision.APPROVE)),
                        operation("publishSkill", client -> client.skills().publish("sk-1")),
                        operation("deleteSkill", client -> client.skills().delete("sk-1")),
                        operation(
                                "listPublishedSkills", client -> client.skills().listPublished()),
                        operation("downloadSkill", client -> client.skills().download("sk-1")),
                        operation("verifySkill", client -> client.skills().verify("sk-1")),
                        operation(
                                "explainSkillProvenance",
                                client -> client.skills().explainProvenance("sk-1")),
                        operation("getSkillDrift", client -> client.skills().getDrift("sk-1")),
                        operation(
                                "getSkillGovernance", client -> client.skills().getGovernance()),
                        operation(
                                "createWorkspace", client -> client.workspace().create("travel")),
                        operation("listWorkspaces", client -> client.workspace().list()),
                        operation("getWorkspace", client -> client.workspace().get()),
                        operation(
                                "renameWorkspace", client -> client.workspace().rename("travel")),
                        operation(
                                "deleteWorkspace", client -> client.workspace().delete()),
                        operation(
                                "provisionWorkspace",
                                client -> client.workspace().provision()),
                        operation(
                                "reprovisionWorkspace",
                                client -> client.workspace().reprovision()),
                        operation(
                                "listWorkspaceArchives",
                                client -> client.workspace().listArchives()),
                        operation(
                                "listWorkspaceMembers",
                                client -> client.workspace().listMembers()),
                        operation(
                                "inviteWorkspaceMember",
                                client -> client.workspace()
                                        .inviteMember(NewInvitation.byEmail("ivy@example.com", InviteRole.VIEWER))),
                        operation(
                                "removeWorkspaceMember",
                                client -> client.workspace().removeMember("u-1")),
                        operation(
                                "listWorkspaceInvitations",
                                client -> client.workspace().listInvitations()),
                        operation(
                                "revokeWorkspaceInvitation",
                                client -> client.workspace().revokeInvitation("i-1")),
                        operation(
                                "listMyInvitations",
                                client -> client.workspace().listMyInvitations()),
                        operation(
                                "acceptInvitation", client -> client.workspace().acceptInvitation("i-1")),
                        operation(
                                "declineInvitation",
                                client -> client.workspace().declineInvitation("i-1")),
                        operation("leaveWorkspace", client -> client.workspace().leave("ws-1")),
                        operation(
                                "getWorkspaceDatabase",
                                client -> client.workspace().getDatabase()),
                        operation(
                                "switchWorkspaceDatabase",
                                client -> client.workspace().switchDatabase(DatabaseMode.EXTERNAL, EXTERNAL)),
                        operation(
                                "testWorkspaceDatabaseConnection",
                                client -> client.workspace().testDatabaseConnection(EXTERNAL)),
                        operation(
                                "revealWorkspaceDatabaseCredentials",
                                client -> client.workspace().revealDatabaseCredentials()),
                        operation(
                                "getResolutionConfig",
                                client -> client.workspace().getResolutionConfig()),
                        operation(
                                "setResolutionConfig",
                                client -> client.workspace()
                                        .setResolutionConfig(
                                                ResolutionConfig.defaults().withTopK(10))),
                        operation(
                                "getRelationsConfig",
                                client -> client.workspace().getRelationsConfig()),
                        operation(
                                "setRelationsConfig",
                                client -> client.workspace()
                                        .setRelationsConfig(
                                                RelationsConfig.defaults().withAllowedTypes(List.of("WORKS_AT"))))));
    }

    private static Arguments operation(String name, Function<MemoryClient, CompletableFuture<?>> call) {
        return Arguments.of(name, call);
    }
}
