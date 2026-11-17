package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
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
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** The query console and token refresh over the bridge. */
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
