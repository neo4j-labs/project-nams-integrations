package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.noContent;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static com.neo4jlabs.nams.http.BridgeShortTermMemoryTest.bridge;
import static com.neo4jlabs.nams.http.RestShortTermMemoryTest.rest;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.exception.BadRequestException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** connect, close, and clearAllData, which act on the client rather than on one kind of memory. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class ClientLifecycleTest {
    @Test
    void clearAllDataPostsTheBridgeMethod(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/clear_all_data")).willReturn(noContent()));

        assertThat(await(bridge(server).clearAllData())).isNull();

        verify(postRequestedFor(urlEqualTo("/clear_all_data")).withRequestBody(equalToJson("{}")));
    }

    @Test
    void clearAllDataOverRestDeletesAgainWhileTheServiceAnswersIncomplete(WireMockRuntimeInfo server) {
        stubFor(delete(urlEqualTo("/v1/memory/all"))
                .inScenario("clear")
                .whenScenarioStateIs(STARTED)
                .willReturn(okJson("{\"status\":\"incomplete\",\"deleted\":{\"conversations\":1}}"))
                .willSetStateTo("second"));
        stubFor(delete(urlEqualTo("/v1/memory/all"))
                .inScenario("clear")
                .whenScenarioStateIs("second")
                .willReturn(okJson("{\"status\":\"incomplete\",\"deleted\":{\"conversations\":1}}"))
                .willSetStateTo("third"));
        stubFor(delete(urlEqualTo("/v1/memory/all"))
                .inScenario("clear")
                .whenScenarioStateIs("third")
                .willReturn(okJson("{\"status\":\"deleted\",\"deleted\":{\"conversations\":0}}")));

        assertThat(await(rest(server).clearAllData())).isNull();

        verify(3, deleteRequestedFor(urlEqualTo("/v1/memory/all")));
        assertThat(getAllServeEvents()).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 404})
    void connectOverRestPassesUnlessTheServiceRefusesTheKeyOrFails(int status, WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=1"))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"conversations\":[]}")));

        assertThat(await(rest(server).connect())).isNull();

        verify(getRequestedFor(urlEqualTo("/v1/conversations?limit=1")));
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 500, 503})
    void connectOverRestFailsWhenTheServiceRefusesTheKeyOrFails(int status, WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=1"))
                .willReturn(aResponse().withStatus(status)));

        assertThatThrownBy(() -> await(rest(server).connect()))
                .isInstanceOfSatisfying(MemoryServiceException.class, failure -> {
                    assertThat(failure.operation()).isEqualTo("connect");
                    assertThat(failure.statusCode()).isEqualTo(status);
                });
    }

    @Test
    void connectOverRestFailsWithBadRequestAsTheServiceAnswersAnAdminKeyThatNamesNoWorkspace(
            WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=1"))
                .willReturn(aResponse()
                        .withStatus(400)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"workspace_id required\"}")));

        assertThatThrownBy(() -> await(rest(server).connect()))
                .isInstanceOfSatisfying(BadRequestException.class, failure -> {
                    assertThat(failure.operation()).isEqualTo("connect");
                    assertThat(failure.code()).contains("workspace_id required");
                    assertThat(failure).hasMessage("connect failed: HTTP 400: workspace_id required");
                });
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 404, 500})
    void connectOverTheBridgePostsSetupAndFailsOnlyWhenTheKeyIsRefused(int status, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/setup"))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"ok\":true}")));

        assertThat(await(bridge(server).connect())).isNull();

        verify(postRequestedFor(urlEqualTo("/setup")).withRequestBody(equalToJson("{}")));
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void connectOverTheBridgeFailsWhenTheKeyIsRefused(int status, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/setup")).willReturn(aResponse().withStatus(status)));

        assertThatThrownBy(() -> await(bridge(server).connect())).isInstanceOf(MemoryServiceException.class);
    }

    @Test
    void closeSendsNothing(WireMockRuntimeInfo server) {
        assertThat(await(rest(server).close())).isNull();
        assertThat(await(bridge(server).close())).isNull();

        assertThat(getAllServeEvents()).isEmpty();
    }
}
