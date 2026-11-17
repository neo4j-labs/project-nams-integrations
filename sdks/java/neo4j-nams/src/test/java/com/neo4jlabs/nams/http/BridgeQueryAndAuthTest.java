package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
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

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.auth.AccessTokenPair;
import com.neo4jlabs.nams.auth.NewApiKey;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** The query console and API-key management over the bridge. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class BridgeQueryAndAuthTest {
    @Test
    void cypherPostsTheQueryWithItsParametersUnchanged(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/cypher_query")).willReturn(okJson("""
                {"columns":["name","entity_count"],"rows":[["Acme",2]],"stats":{"rows":1}}
                """)));

        var result = await(bridge(server)
                .query()
                .cypher("MATCH (e) RETURN e.name AS name LIMIT $user_limit", Map.of("user_limit", 5)));

        assertThat(result.columns()).containsExactly("name", "entity_count");
        assertThat(result.rows()).containsExactly(Map.of("name", "Acme", "entity_count", 2));
        assertThat(result.stats()).isEqualTo(Map.of("rows", 1));
        verify(postRequestedFor(urlEqualTo("/cypher_query")).withRequestBody(equalToJson("""
                {"cypher":"MATCH (e) RETURN e.name AS name LIMIT $user_limit","params":{"user_limit":5}}
                """)));
    }

    @Test
    void cypherWithoutParametersSendsAnEmptyObject(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/cypher_query")).willReturn(okJson("""
                {"columns":["n"],"rows":[{"n":1}]}
                """)));

        var result = await(bridge(server).query().cypher("RETURN 1 AS n"));

        assertThat(result.rows()).containsExactly(Map.of("n", 1));
        assertThat(result.stats()).isEmpty();
        verify(postRequestedFor(urlEqualTo("/cypher_query"))
                .withRequestBody(equalToJson("{\"cypher\":\"RETURN 1 AS n\",\"params\":{}}")));
    }

    @Test
    void listApiKeysPostsTheWorkspace(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_api_keys")).willReturn(okJson("""
                [{"id":"key-1","label":"ci","scopes":["memory:read"],"workspace_id":"ws-1",
                  "created_at":"2026-11-09T10:00:00Z","expires_at":"2027-11-09T10:00:00Z"}]
                """)));

        var keys = await(bridge(server).auth().listApiKeys("ws-1"));

        assertThat(keys).singleElement().satisfies(key -> {
            assertThat(key.id()).isEqualTo("key-1");
            assertThat(key.scopes()).containsExactly("memory:read");
            assertThat(key.workspaceId()).isEqualTo("ws-1");
            assertThat(key.createdAt()).isEqualTo(Instant.parse("2026-11-09T10:00:00Z"));
            assertThat(key.expiresAt()).isEqualTo(Instant.parse("2027-11-09T10:00:00Z"));
            assertThat(key.key()).isNull();
        });
        verify(postRequestedFor(urlEqualTo("/list_api_keys"))
                .withRequestBody(equalToJson("{\"workspace_id\":\"ws-1\"}")));
    }

    @Test
    void createApiKeyPostsTheLabelScopesAndWorkspace(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/create_api_key")).willReturn(okJson("""
                {"id":"key-1","label":"ci","scopes":["memory:read"],"workspace_id":"ws-1","key":"nams_fixture"}
                """)));

        var key = await(bridge(server).auth().createApiKey(new NewApiKey("ci", List.of("memory:read"), "ws-1")));

        assertThat(key.key()).isEqualTo("nams_fixture");
        assertThat(key.toString()).doesNotContain("nams_fixture");
        verify(postRequestedFor(urlEqualTo("/create_api_key")).withRequestBody(equalToJson("""
                {"label":"ci","scopes":["memory:read"],"workspace_id":"ws-1"}
                """)));
    }

    @Test
    void revokeApiKeyPostsTheKey(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/revoke_api_key")).willReturn(noContent()));

        assertThat(await(bridge(server).auth().revokeApiKey("key-1"))).isNull();

        verify(postRequestedFor(urlEqualTo("/revoke_api_key")).withRequestBody(equalToJson("{\"key_id\":\"key-1\"}")));
    }

    @Test
    void revealApiKeyPostsTheKeyAndWorkspace(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/reveal_api_key")).willReturn(okJson("{\"id\":\"key-1\",\"key\":\"nams_fixture\"}")));

        assertThat(await(bridge(server).auth().revealApiKey("key-1", "ws-1")).key())
                .isEqualTo("nams_fixture");

        verify(postRequestedFor(urlEqualTo("/reveal_api_key"))
                .withRequestBody(equalToJson("{\"key_id\":\"key-1\",\"workspace_id\":\"ws-1\"}")));
    }

    @Test
    void refreshAccessTokenPostsTheRefreshToken(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/refresh_access_token")).willReturn(okJson("""
                {"access_token":"access-fixture","refresh_token":"refresh-fixture","expires_in":3600}
                """)));

        var pair = await(bridge(server).auth().refreshAccessToken("old-refresh-fixture"));

        assertThat(pair).isEqualTo(new AccessTokenPair("access-fixture", "refresh-fixture", 3600L));
        assertThat(pair.toString()).doesNotContain("access-fixture").doesNotContain("refresh-fixture");
        verify(postRequestedFor(urlEqualTo("/refresh_access_token"))
                .withRequestBody(equalToJson("{\"refresh_token\":\"old-refresh-fixture\"}")));
    }
}
