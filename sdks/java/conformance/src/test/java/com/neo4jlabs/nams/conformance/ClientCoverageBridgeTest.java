package com.neo4jlabs.nams.conformance;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Bridge Methods beyond short-term memory: those the Java client carries, and the Client Gaps. */
class ClientCoverageBridgeTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    @TempDir static Path directory;
    private static FakeReferenceBridge reference;
    private static BridgeProcess bridge;

    @BeforeAll
    static void start() throws Exception {
        reference = new FakeReferenceBridge();
        bridge = new BridgeProcess(reference.url(), directory.resolve("bridge.log"));
    }

    @BeforeEach
    void resetReference() {
        reference.reset();
    }

    @AfterAll
    static void stop() throws Exception {
        try {
            if (bridge != null) bridge.close();
        } finally {
            if (reference != null) reference.close();
        }
    }

    @Test
    void searchEntitiesGoesThroughTheJavaClient() throws Exception {
        var response = bridge.call("search_entities", "{\"query\":\"Acme\",\"limit\":5}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(reference.requests("search_entities")).singleElement().satisfies(request ->
                assertThat(request.body()).isEqualTo(JSON.readTree("{\"query\":\"Acme\",\"limit\":5}")));
        assertThat(JSON.readTree(response.body())).isEqualTo(JSON.readTree("""
                [{"id":"5f1d0c3a-3c0e-4f43-9a65-8b8f2a6f4a10","name":"Acme","type":"ORGANIZATION",
                  "subtype":null,"description":"A company","embedding":null,"canonical_name":null,
                  "created_at":null}]
                """));
    }

    @ParameterizedTest
    @ValueSource(strings = {"search_messages", "delete_message", "add_entity", "add_preference", "add_fact",
            "search_preferences", "get_entity_by_name", "get_related_entities", "start_trace", "add_step",
            "complete_trace", "get_trace_with_steps", "list_traces", "get_tool_stats"})
    void methodsTheJavaClientLacksAreClientGaps(String method) throws Exception {
        var response = bridge.call(method, "{}");

        assertThat(response.statusCode()).isEqualTo(501);
        assertThat(JSON.readTree(response.body()).get("error").asString())
                .isEqualTo("client gap: " + method + " is not yet supported by the Java client");
        assertThat(reference.requestCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"add_relationship", "create_conversation", "cypher_query"})
    void goldAndPlatinumMethodsAreUnknown(String method) throws Exception {
        assertThat(bridge.call(method, "{}").statusCode()).isEqualTo(404);
        assertThat(reference.requestCount()).isZero();
    }
}
