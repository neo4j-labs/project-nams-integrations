package com.neo4jlabs.nams;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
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
import com.neo4jlabs.nams.conversation.NewMessage;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;
import org.junitpioneer.jupiter.SetEnvironmentVariable;

@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class TransportSelectionTest {
    private static final UUID CONVERSATION = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");
    private static final String MESSAGE = """
            {"id":"3b3af5b6-2bff-41fc-bdb2-c72e63822d47","role":"user","content":"hello","metadata":{}}
            """;

    @ParameterizedTest
    @CsvSource({
        "https://memory.neo4jlabs.com/v1, REST",
        "https://memory.neo4jlabs.com/v1/, REST",
        "https://example.test/api/v2, REST",
        "https://example.test/v12/memory, REST",
        "http://localhost:3001, BRIDGE",
        "http://localhost:3001/, BRIDGE",
        "http://localhost:3001/bridge, BRIDGE",
        "https://example.test/v1beta, BRIDGE",
        "https://example.test/version1, BRIDGE",
        "https://v1.example.test, BRIDGE"
    })
    void autoSelectsRestOnlyForAVersionPathSegment(String baseUrl, TransportMode expected) {
        var configuration = MemoryClientConfiguration.builder()
                .baseUrl(baseUrl)
                .apiKey("key")
                .build();

        assertThat(configuration.transportMode()).isEqualTo(expected);
    }

    @Test
    void theDefaultEndpointUsesRest() {
        var configuration = MemoryClientConfiguration.builder().apiKey("key").build();

        assertThat(configuration.transportMode()).isEqualTo(TransportMode.REST);
    }

    @Test
    void anExplicitBridgeModeOverridesAVersionedEndpoint(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/add_message")).willReturn(okJson(MESSAGE)));
        var configuration = MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl() + "/v1")
                .transportMode(TransportMode.BRIDGE)
                .build();

        await(MemoryClient.create(configuration).shortTerm().addMessage(CONVERSATION, NewMessage.user("hello")));

        assertThat(configuration.transportMode()).isEqualTo(TransportMode.BRIDGE);
        verify(postRequestedFor(urlEqualTo("/v1/add_message")));
    }

    @Test
    void anExplicitRestModeOverridesAnUnversionedEndpoint(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/conversations/" + CONVERSATION + "/messages")).willReturn(okJson(MESSAGE)));
        var configuration = MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl())
                .apiKey("key")
                .transportMode(TransportMode.REST)
                .build();

        await(MemoryClient.create(configuration).shortTerm().addMessage(CONVERSATION, NewMessage.user("hello")));

        assertThat(configuration.transportMode()).isEqualTo(TransportMode.REST);
        verify(postRequestedFor(urlEqualTo("/conversations/" + CONVERSATION + "/messages")));
    }

    @Test
    void theBridgeSendsTheKeyAsABearerTokenWhenOneIsConfigured(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_message")).willReturn(okJson(MESSAGE)));

        await(MemoryClient.create(MemoryClientConfiguration.builder()
                        .baseUrl(server.getHttpBaseUrl())
                        .apiKey("bridge-key")
                        .build())
                .shortTerm()
                .addMessage(CONVERSATION, NewMessage.user("hello")));
        await(MemoryClient.create(MemoryClientConfiguration.builder()
                        .baseUrl(server.getHttpBaseUrl())
                        .build())
                .shortTerm()
                .addMessage(CONVERSATION, NewMessage.user("hello")));

        verify(
                1,
                postRequestedFor(urlEqualTo("/add_message")).withHeader("Authorization", equalTo("Bearer bridge-key")));
        verify(1, postRequestedFor(urlEqualTo("/add_message")).withoutHeader("Authorization"));
    }

    @Test
    @SetEnvironmentVariable(key = "MEMORY_ENDPOINT", value = "http://localhost:3001")
    void theBridgeNeedsNoKey() {
        var configuration = MemoryClientConfiguration.builder().build();

        assertThat(configuration.transportMode()).isEqualTo(TransportMode.BRIDGE);
        assertThat(configuration.apiKey()).isNull();
    }

    @Test
    void restStillNeedsAKey() {
        assertThatThrownBy(() -> MemoryClientConfiguration.builder()
                        .baseUrl("http://localhost:3001")
                        .transportMode(TransportMode.REST)
                        .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("apiKey must not be blank");
    }

    @Test
    void anExplicitBlankKeyFailsOnTheBridgeToo() {
        assertThatThrownBy(() -> MemoryClientConfiguration.builder()
                        .baseUrl("http://localhost:3001")
                        .apiKey(" ")
                        .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("apiKey must not be blank");
    }

    @Test
    void anExplicitBridgeModeNeedsAnEndpoint() {
        assertThatThrownBy(() -> MemoryClientConfiguration.builder()
                        .transportMode(TransportMode.BRIDGE)
                        .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("baseUrl must be set for the bridge transport");
    }

    @Test
    void rejectsANullTransportMode() {
        assertThatThrownBy(() -> MemoryClientConfiguration.builder().transportMode(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("transportMode");
    }
}
