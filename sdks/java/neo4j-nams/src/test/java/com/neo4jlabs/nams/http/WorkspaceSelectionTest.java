package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.request;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.auth.ApiKeyCategory;
import com.neo4jlabs.nams.auth.NewApiKey;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.testsupport.OpenApiContract;
import com.neo4jlabs.nams.workspace.ResolutionConfig;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;
import org.junitpioneer.jupiter.SetEnvironmentVariable;

/** The workspace a client acts on, which the REST transport sends as {@code X-Workspace-Id}. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
@ClearEnvironmentVariable(key = "MEMORY_WORKSPACE_ID")
class WorkspaceSelectionTest {
    private static final String WORKSPACE = "6f1c2a7e-0d4b-4c8e-9a51-3b7d2e8f4c10";
    private static final String HEADER = "X-Workspace-Id";

    @Test
    void connectSendsTheWorkspace(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=1")).willReturn(okJson("{\"conversations\":[]}")));

        await(rest(server, WORKSPACE).connect());

        verify(getRequestedFor(urlEqualTo("/v1/conversations?limit=1")).withHeader(HEADER, equalTo(WORKSPACE)));
    }

    static Stream<Arguments> workspaceOperations() {
        var id = UUID.randomUUID();
        return Stream.of(
                operation(
                        "GET /v1/conversations/{id}",
                        client -> client.shortTerm().getConversationMetadata(id)),
                operation(
                        "GET /v1/reasoning/traces/{traceId}",
                        client -> client.reasoning().getTraceWithSteps(id)),
                operation(
                        "GET /v1/skills/{id}/download",
                        client -> client.skills().download("sk-1")),
                operation(
                        "POST /v1/conversations",
                        client -> client.shortTerm().createConversation(new CreateConversation(null))),
                operation(
                        "PUT /v1/entities/{id}",
                        client -> client.longTerm().updateEntity(id, new EntityUpdate("Alice", null))),
                operation(
                        "DELETE /v1/entities/{id}", client -> client.longTerm().deleteEntity(id)),
                operation("GET /v1/workspace", client -> client.workspace().get()),
                operation(
                        "POST /v1/workspace/provision",
                        client -> client.workspace().provision()),
                operation(
                        "PUT /v1/workspace/resolution",
                        client -> client.workspace().setResolutionConfig(ResolutionConfig.defaults())));
    }

    @ParameterizedTest
    @MethodSource("workspaceOperations")
    void sendsTheWorkspaceOnTheWorkspaceOperations(
            String operation, Function<MemoryClient, CompletableFuture<?>> call, WireMockRuntimeInfo server) {
        serve(operation);

        await(call.apply(rest(server, WORKSPACE)));

        verify(anyRequestedFor(anyUrl()).withHeader(HEADER, equalTo(WORKSPACE)));
        verify(0, anyRequestedFor(anyUrl()).withoutHeader(HEADER));
    }

    @Test
    @SetEnvironmentVariable(key = "MEMORY_WORKSPACE_ID", value = WORKSPACE)
    void readsTheWorkspaceFromMemoryWorkspaceIdWhenNoneIsSet(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=1")).willReturn(okJson("{\"conversations\":[]}")));
        var client = MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl() + "/v1")
                .apiKey("nams_unit-test-key")
                .build());

        await(client.connect());

        verify(getRequestedFor(urlEqualTo("/v1/conversations?limit=1")).withHeader(HEADER, equalTo(WORKSPACE)));
    }

    @Test
    void sendsNoWorkspaceWithoutOne(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=1")).willReturn(okJson("{\"conversations\":[]}")));
        var client = MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl() + "/v1")
                .apiKey("nams_unit-test-key")
                .build());

        await(client.connect());

        verify(getRequestedFor(urlEqualTo("/v1/conversations?limit=1")).withoutHeader(HEADER));
    }

    static Stream<Arguments> accountLevelOperations() {
        return Stream.of(
                operation("GET /v1/auth/api-keys", client -> client.auth().listApiKeys()),
                operation(
                        "POST /v1/auth/api-keys",
                        client -> client.auth().createApiKey(new NewApiKey("ci", ApiKeyCategory.ADMIN))),
                operation(
                        "DELETE /v1/auth/api-keys/{id}", client -> client.auth().revokeApiKey("k1")),
                operation(
                        "GET /v1/auth/api-keys/{id}/reveal",
                        client -> client.auth().revealApiKey("k1")),
                operation(
                        "POST /v1/auth/api-keys/{id}/rotate",
                        client -> client.auth().rotateApiKey("k1")),
                operation("POST /v1/auth/refresh", client -> client.auth().refreshAccessToken("r1")),
                operation("POST /v1/workspaces", client -> client.workspace().create("travel")),
                operation(
                        "GET /v1/users/me/workspaces",
                        client -> client.workspace().list()),
                operation(
                        "GET /v1/users/me/invitations",
                        client -> client.workspace().listMyInvitations()),
                operation(
                        "POST /v1/users/me/invitations/{invitationId}/accept",
                        client -> client.workspace().acceptInvitation("i1")),
                operation(
                        "POST /v1/users/me/invitations/{invitationId}/decline",
                        client -> client.workspace().declineInvitation("i1")),
                operation(
                        "DELETE /v1/users/me/workspaces/{workspaceId}",
                        client -> client.workspace().leave("w2")));
    }

    private static Arguments operation(String operation, Function<MemoryClient, CompletableFuture<?>> call) {
        return Arguments.of(operation, call);
    }

    @ParameterizedTest
    @MethodSource("accountLevelOperations")
    void sendsNoWorkspaceOnTheAccountLevelOperations(
            String operation, Function<MemoryClient, CompletableFuture<?>> call, WireMockRuntimeInfo server) {
        serve(operation);

        await(call.apply(rest(server, WORKSPACE)));

        verify(anyRequestedFor(anyUrl()).withoutHeader(HEADER));
    }

    @Test
    void theBridgeTransportSendsNoWorkspace(WireMockRuntimeInfo server) {
        stubFor(request("POST", urlEqualTo("/list_sessions")).willReturn(okJson("[]")));
        var client = MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl())
                .workspaceId(WORKSPACE)
                .build());

        await(client.shortTerm().listSessions());

        verify(anyRequestedFor(anyUrl()).withoutHeader(HEADER));
    }

    @Test
    void anExplicitBlankWorkspaceFailsTheBuild() {
        var builder =
                MemoryClientConfiguration.builder().apiKey("nams_unit-test-key").workspaceId(" ");

        assertThatThrownBy(builder::build)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("workspaceId must not be blank");
    }

    private static MemoryClient rest(WireMockRuntimeInfo server, String workspaceId) {
        return MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl() + "/v1")
                .apiKey("nams_unit-test-key")
                .workspaceId(workspaceId)
                .build());
    }

    /** Answers {@code operation} with its shared fixture. */
    private static void serve(String operation) {
        var fixture = OpenApiContract.fixture(operation);
        var parts = operation.split(" ", 2);
        var response = aResponse().withStatus(fixture.status());
        if (fixture.body() != null) {
            response.withHeader("Content-Type", "application/json").withBody(fixture.body());
        }
        stubFor(request(parts[0], urlPathMatching(parts[1].replaceAll("\\{[^}]+}", "[^/]+")))
                .willReturn(response));
    }
}
