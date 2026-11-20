package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.TokenProvider;
import com.neo4jlabs.nams.exception.MemoryClientException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** The REST transport's bearer token from a {@link TokenProvider}, in place of the API key. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
@ClearEnvironmentVariable(key = "MEMORY_WORKSPACE_ID")
class TokenProviderTest {
    private static final String RESOLUTION = "/v1/workspace/resolution";

    @Test
    void sendsTheProvidersTokenOnEachRequestInPlaceOfTheApiKey(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(RESOLUTION)).willReturn(okJson("{}")));
        var client = rest(server, tokens("user-token-1", "user-token-2"));

        await(client.workspace().getResolutionConfig());
        await(client.workspace().getResolutionConfig());

        assertThat(getAllServeEvents().stream()
                        .map(event -> event.getRequest().getHeader("Authorization"))
                        .sorted()
                        .toList())
                .containsExactly("Bearer user-token-1", "Bearer user-token-2");
    }

    @Test
    void asksForATokenAgainBeforeARetry(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(RESOLUTION))
                .inScenario("refused once")
                .whenScenarioStateIs(STARTED)
                .willReturn(aResponse()
                        .withStatus(429)
                        .withHeader("Retry-After", "0")
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"rate_limited\"}"))
                .willSetStateTo("answered"));
        stubFor(get(urlEqualTo(RESOLUTION))
                .inScenario("refused once")
                .whenScenarioStateIs("answered")
                .willReturn(okJson("{}")));

        await(rest(server, tokens("user-token-1", "user-token-2")).workspace().getResolutionConfig());

        verify(getRequestedFor(urlEqualTo(RESOLUTION)).withHeader("Authorization", equalTo("Bearer user-token-1")));
        verify(getRequestedFor(urlEqualTo(RESOLUTION)).withHeader("Authorization", equalTo("Bearer user-token-2")));
    }

    @Test
    void aProviderThatFailsFailsTheOperationWithoutARequest(WireMockRuntimeInfo server) {
        var expired = new IllegalStateException("the refresh token expired");
        var client = rest(server, () -> CompletableFuture.failedFuture(expired));

        assertThatThrownBy(() -> await(client.workspace().getResolutionConfig()))
                .isInstanceOf(MemoryClientException.class)
                .hasMessage("the token provider failed")
                .cause()
                .isSameAs(expired);
        assertThat(getAllServeEvents()).isEmpty();
    }

    @Test
    void aProviderThatThrowsFailsTheOperationWithoutARequest(WireMockRuntimeInfo server) {
        var expired = new IllegalStateException("the refresh token expired");
        TokenProvider throwing = () -> {
            throw expired;
        };

        assertThatThrownBy(() -> await(rest(server, throwing).workspace().getResolutionConfig()))
                .isInstanceOf(MemoryClientException.class)
                .hasMessage("the token provider failed")
                .cause()
                .isSameAs(expired);
        assertThat(getAllServeEvents()).isEmpty();
    }

    @Test
    void aBlankTokenFailsTheOperationWithoutARequest(WireMockRuntimeInfo server) {
        var client = rest(server, () -> CompletableFuture.completedFuture(" "));

        assertThatThrownBy(() -> await(client.workspace().getResolutionConfig()))
                .isInstanceOf(MemoryClientException.class)
                .hasMessage("the token provider returned no token");
        assertThat(getAllServeEvents()).isEmpty();
    }

    private static TokenProvider tokens(String... values) {
        var next = new AtomicInteger();
        var tokens = List.of(values);
        return () -> CompletableFuture.completedFuture(tokens.get(next.getAndIncrement()));
    }

    private static MemoryClient rest(WireMockRuntimeInfo server, TokenProvider provider) {
        return MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl() + "/v1")
                .apiKey("nams_unit-test-key")
                .tokenProvider(provider)
                .build());
    }
}
