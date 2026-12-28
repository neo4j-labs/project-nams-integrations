package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.http.RestShortTermMemoryTest.rest;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.auth.AccessTokenPair;
import com.neo4jlabs.nams.auth.ApiKeyCategory;
import com.neo4jlabs.nams.auth.NewApiKey;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** The query console and API-key management over REST. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class RestQueryAndAuthTest {
    @Test
    void cypherPostsTheQueryWithItsParametersUnchanged(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/query")).willReturn(okJson("""
                {"columns":["entityName"],"rows":[{"entityName":"Acme"}],"stats":{},"offset":0,"hasMore":false}
                """)));

        var result = await(rest(server)
                .query()
                .cypher("MATCH (e) WHERE e.userId = $user_id RETURN e.name AS entityName", Map.of("user_id", "alice")));

        assertThat(result.columns()).containsExactly("entityName");
        assertThat(result.rows()).containsExactly(Map.of("entityName", "Acme"));
        verify(postRequestedFor(urlEqualTo("/v1/query")).withRequestBody(equalToJson("""
                {"cypher":"MATCH (e) WHERE e.userId = $user_id RETURN e.name AS entityName","params":{"user_id":"alice"}}
                """)));
    }

    @Test
    void cypherKeepsNullValuesAndColumnOrderInObjectRows(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/query")).willReturn(okJson("""
                {"columns":["z","a","m"],"rows":[{"z":1,"a":null,"m":"x"}],"stats":{},"offset":0,"hasMore":false}
                """)));

        var result = await(rest(server).query().cypher("RETURN 1", Map.of()));

        assertThat(result.rows()).hasSize(1);
        assertThat(result.rows().get(0).keySet()).containsExactly("z", "a", "m");
        assertThat(result.rows().get(0)).containsEntry("a", null);
    }

    @Test
    void listApiKeysReadsTheKeysAndSplitsTheirScopes(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/auth/api-keys")).willReturn(okJson("""
                {"keys":[{"id":"key-1","label":"ci","scopes":"memory:read, memory:write","workspaceId":"ws-1",
                  "createdAt":"2026-11-09T10:00:00Z"}]}
                """)));

        assertThat(await(rest(server).auth().listApiKeys())).singleElement().satisfies(key -> {
            assertThat(key.scopes()).containsExactly("memory:read", "memory:write");
            assertThat(key.workspaceId()).isEqualTo("ws-1");
        });
    }

    @Test
    void createApiKeyPostsTheCategoryAndWorkspace(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/auth/api-keys"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":"key-1","label":"ci","workspaceId":"ws-1","category":"workspace","key":"nams_fixture"}
                        """)));

        var key = await(rest(server).auth().createApiKey(new NewApiKey("ci", ApiKeyCategory.WORKSPACE, "ws-1")));

        assertThat(key.key()).isEqualTo("nams_fixture");
        assertThat(key.category()).isEqualTo(ApiKeyCategory.WORKSPACE);
        verify(postRequestedFor(urlEqualTo("/v1/auth/api-keys"))
                .withRequestBody(
                        equalToJson("{\"label\":\"ci\",\"category\":\"workspace\",\"workspaceId\":\"ws-1\"}")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ADMIN     |      | {"label":"ops","category":"admin"}
            LIFECYCLE |      | {"label":"ops","category":"lifecycle"}
            ADMIN     | 5    | {"label":"ops","category":"admin","expiresInMinutes":5}
            ADMIN     | 1440 | {"label":"ops","category":"admin","expiresInMinutes":1440}
            """)
    void createApiKeyPostsAnAccountKeyWithTheLifetimeOnlyWhenItIsSet(
            ApiKeyCategory category, Integer minutes, String body, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/auth/api-keys"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"key-1\",\"label\":\"ops\",\"category\":\"%s\",\"key\":\"nams_fixture\"}"
                                .formatted(category.wireValue()))));

        var key = await(rest(server).auth().createApiKey(new NewApiKey("ops", category, null, false, minutes)));

        assertThat(key.category()).isEqualTo(category);
        verify(postRequestedFor(urlEqualTo("/v1/auth/api-keys")).withRequestBody(equalToJson(body)));
    }

    @ParameterizedTest
    @ValueSource(ints = {-5, 0, 4, 1441})
    void createApiKeyRefusesALifetimeThatNamsDoesNotServeBeforeAnyRequest(int minutes, WireMockRuntimeInfo server) {
        var auth = rest(server).auth();
        var key = new NewApiKey("ops", ApiKeyCategory.ADMIN, null, false, minutes);

        assertThat(catchThrowable(() -> auth.createApiKey(key)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "createApiKey needs expiresInMinutes from 5 to 1440 on the REST transport: NAMS requires it");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @Test
    void revokeApiKeyDeletesTheKey(WireMockRuntimeInfo server) {
        stubFor(delete(urlEqualTo("/v1/auth/api-keys/key-1")).willReturn(okJson("{\"status\":\"revoked\"}")));

        assertThat(await(rest(server).auth().revokeApiKey("key-1"))).isNull();

        verify(deleteRequestedFor(urlEqualTo("/v1/auth/api-keys/key-1")));
    }

    @Test
    void revealApiKeyReadsTheKey(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/auth/api-keys/key-1/reveal"))
                .willReturn(okJson("{\"id\":\"key-1\",\"key\":\"nams_fixture\"}")));

        var key = await(rest(server).auth().revealApiKey("key-1"));

        assertThat(key.id()).isEqualTo("key-1");
        assertThat(key.key()).isEqualTo("nams_fixture");
    }

    @Test
    void refreshAccessTokenSendsTheRefreshTokenUnderTheServicesName(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/auth/refresh")).willReturn(okJson("""
                {"token":"access-fixture","refresh_token":"refresh-fixture"}
                """)));

        var pair = await(rest(server).auth().refreshAccessToken("old-refresh-fixture"));

        assertThat(pair).isEqualTo(new AccessTokenPair("access-fixture", "refresh-fixture", null));
        assertThat(pair.toString()).doesNotContain("access-fixture").doesNotContain("refresh-fixture");
        verify(postRequestedFor(urlEqualTo("/v1/auth/refresh"))
                .withRequestBody(equalToJson("{\"refresh_token\":\"old-refresh-fixture\"}")));
    }
}
