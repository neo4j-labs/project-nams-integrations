package com.neo4jlabs.nams.http;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.conversation.MessageRole;
import com.neo4jlabs.nams.conversation.NewMessage;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

import java.util.Map;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.neo4jlabs.nams.http.BridgeShortTermMemoryTest.bridge;
import static com.neo4jlabs.nams.http.RestShortTermMemoryTest.rest;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;

/** Metadata keys, Cypher params and query row keys go out and come back as the caller wrote them. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class UserDataKeysTest {
    private static final UUID CONVERSATION = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");
    private static final UUID MESSAGE = UUID.fromString("3b3af5b6-2bff-41fc-bdb2-c72e63822d47");
    private static final Map<String, String> METADATA = Map.of("source_app", "web", "traceId", "t-1");
    private static final String CYPHER = "MATCH (e:Entity {userId: $user_id}) RETURN e.name AS entityName";

    @Test
    void restKeepsMetadataKeysCypherParamsAndRowKeys(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/conversations/" + CONVERSATION + "/messages")).willReturn(aResponse()
                .withStatus(201).withHeader("Content-Type", "application/json").withBody("""
                        {"id":"%s","conversationId":"%s","role":"user","content":"hello",
                         "metadata":{"source_app":"web","traceId":"t-1"}}
                        """.formatted(MESSAGE, CONVERSATION))));
        stubFor(post(urlEqualTo("/v1/query")).willReturn(okJson("""
                {"columns":["entityName"],"rows":[{"entityName":"Alice"}],"stats":{},"offset":0,"hasMore":false}
                """)));
        var client = rest(server);

        var message = await(client.shortTerm().addMessage(CONVERSATION, new NewMessage(MessageRole.USER, "hello", METADATA)));
        var result = await(client.query().cypher(CYPHER, Map.of("user_id", "alice")));

        assertThat(message.metadata()).isEqualTo(METADATA);
        assertThat(result.columns()).containsExactly("entityName");
        assertThat(result.rows()).containsExactly(Map.of("entityName", "Alice"));
        verify(postRequestedFor(urlEqualTo("/v1/conversations/" + CONVERSATION + "/messages"))
                .withRequestBody(matchingJsonPath("$.metadata", equalToJson("{\"source_app\":\"web\",\"traceId\":\"t-1\"}"))));
        verify(postRequestedFor(urlEqualTo("/v1/query"))
                .withRequestBody(matchingJsonPath("$.params", equalToJson("{\"user_id\":\"alice\"}"))));
    }

    @Test
    void bridgeKeepsMetadataKeysCypherParamsAndRowKeys(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_message")).willReturn(okJson("""
                {"id":"%s","role":"user","content":"hello","metadata":{"source_app":"web","traceId":"t-1"}}
                """.formatted(MESSAGE))));
        stubFor(post(urlEqualTo("/cypher_query")).willReturn(okJson("""
                {"columns":["entityName"],"rows":[{"entityName":"Alice"}],"stats":{}}
                """)));
        var client = bridge(server);

        var message = await(client.shortTerm().addMessage(CONVERSATION, new NewMessage(MessageRole.USER, "hello", METADATA)));
        var result = await(client.query().cypher(CYPHER, Map.of("user_id", "alice")));

        assertThat(message.metadata()).isEqualTo(METADATA);
        assertThat(result.columns()).containsExactly("entityName");
        assertThat(result.rows()).containsExactly(Map.of("entityName", "Alice"));
        verify(postRequestedFor(urlEqualTo("/add_message"))
                .withRequestBody(matchingJsonPath("$.metadata", equalToJson("{\"source_app\":\"web\",\"traceId\":\"t-1\"}"))));
        verify(postRequestedFor(urlEqualTo("/cypher_query"))
                .withRequestBody(matchingJsonPath("$.params", equalToJson("{\"user_id\":\"alice\"}"))));
    }
}
