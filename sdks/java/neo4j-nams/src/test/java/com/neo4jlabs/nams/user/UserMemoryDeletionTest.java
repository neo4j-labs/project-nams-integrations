package com.neo4jlabs.nams.user;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.ResponseDecodingException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@WireMockTest
class UserMemoryDeletionTest {
    @Test
    void deletedStatusIsComplete(WireMockRuntimeInfo server) {
        stubFor(delete(urlEqualTo("/v1/memory?userId=alice"))
                .willReturn(okJson("{\"userId\":\"alice\",\"status\":\"deleted\"}")));

        var result = await(client(server).deleteUserMemory("alice"));

        assertThat(result.userId()).isEqualTo("alice");
        assertThat(result.complete()).isTrue();
        verify(1, deleteRequestedFor(urlEqualTo("/v1/memory?userId=alice")));
    }

    @Test
    void incompleteStatusIsNotComplete(WireMockRuntimeInfo server) {
        stubFor(delete(urlEqualTo("/v1/memory?userId=alice"))
                .willReturn(okJson("{\"userId\":\"alice\",\"status\":\"incomplete\"}")));

        var result = await(client(server).deleteUserMemory("alice"));

        assertThat(result.userId()).isEqualTo("alice");
        assertThat(result.complete()).isFalse();
        verify(1, deleteRequestedFor(urlEqualTo("/v1/memory?userId=alice")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"userId\":\"alice\"}",
                "{\"userId\":\"alice\",\"status\":null}",
                "{\"userId\":\"alice\",\"status\":\"success\"}"
            })
    void missingOrUnknownStatusFailsDecoding(String body, WireMockRuntimeInfo server) {
        stubFor(delete(urlEqualTo("/v1/memory?userId=alice")).willReturn(okJson(body)));

        assertThatThrownBy(() -> await(client(server).deleteUserMemory("alice")))
                .isInstanceOf(ResponseDecodingException.class);
    }

    @Test
    void nullUserIdIsRejected(WireMockRuntimeInfo server) {
        assertThatThrownBy(() -> client(server).deleteUserMemory(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("userId");
        verify(0, deleteRequestedFor(urlPathEqualTo("/v1/memory")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "\t\n"})
    void blankUserIdIsRejected(String userId, WireMockRuntimeInfo server) {
        assertThatThrownBy(() -> client(server).deleteUserMemory(userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        verify(0, deleteRequestedFor(urlPathEqualTo("/v1/memory")));
    }

    @Test
    void invalidUserIdIsAServiceFailure(WireMockRuntimeInfo server) {
        stubFor(delete(urlEqualTo("/v1/memory?userId=alice"))
                .willReturn(aResponse()
                        .withStatus(400)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"error\":\"invalid_user_id\"}")));

        assertThatThrownBy(() -> await(client(server).deleteUserMemory("alice")))
                .isInstanceOfSatisfying(
                        MemoryServiceException.class,
                        failure -> assertThat(failure.statusCode()).isEqualTo(400));
        verify(1, deleteRequestedFor(urlEqualTo("/v1/memory?userId=alice")));
    }

    private static MemoryClient client(WireMockRuntimeInfo server) {
        return MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl() + "/v1")
                .apiKey("key")
                .build());
    }
}
