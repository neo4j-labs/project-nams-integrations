package com.neo4jlabs.nams.conformance;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Records TCK tool calls through the Java client's bridge transport. */
class ToolCallBridgeTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String STEP_ID = "a2f55d70-838f-4c41-ae7d-dad30fd25720";
    private static final String CALL_ID = "3b3af5b6-2bff-41fc-bdb2-c72e63822d47";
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
    void translatesStructuredPayloadsAndDurationThroughTheJavaClient() throws Exception {
        var response = bridge.call("record_tool_call", """
                {"step_id":"%s","tool_name":"lookup",
                 "arguments":{"query":"Alice","nested":{"tags":["a","b"],"active":true,"optional":null}},
                 "result":{"found":true,"count":2},"duration_ms":150}
                """.formatted(STEP_ID));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(request()).isEqualTo(JSON.readTree("""
                {"step_id":"%s","tool_name":"lookup",
                 "arguments":{"query":"Alice","nested":{"tags":["a","b"],"active":true,"optional":null}},
                 "result":{"found":true,"count":2},"status":"success","duration_ms":150}
                """.formatted(STEP_ID)));
        assertThat(JSON.readTree(response.body())).isEqualTo(JSON.readTree("""
                {"id":"%s","tool_name":"stored_lookup",
                 "arguments":{"query":"Alice","nested":{"tags":["a","b"],"active":true,"optional":null}},
                 "result":{"found":true,"count":2},"status":"success","duration_ms":150,"error":null}
                """.formatted(CALL_ID)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"pending", "success", "failure", "error", "timeout", "cancelled"})
    void translatesAllStatusesWithoutAnErrorField(String status) throws Exception {
        var body = input().put("status", status);
        var response = bridge.call("record_tool_call", body.toString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(request().get("status").asString()).isEqualTo(status);
        assertThat(JSON.readTree(response.body()).get("status").asString()).isEqualTo(status);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[1,null,true]", "\"a string with \\n and 世界\"", "42", "1.5", "false", "null"})
    void preservesJsonResultTypes(String result) throws Exception {
        var body = input().set("result", JSON.readTree(result));
        var response = bridge.call("record_tool_call", body.toString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(response.body()).get("result")).isEqualTo(JSON.readTree(result));
        if (result.equals("null")) assertThat(request().has("result")).isFalse();
        else assertThat(request().get("result")).isEqualTo(JSON.readTree(result));
    }

    @Test
    void defaultsStatusAndPreservesAbsentOptionalFields() throws Exception {
        var response = bridge.call("record_tool_call", input().toString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(request()).isEqualTo(JSON.readTree("""
                {"step_id":"%s","tool_name":"lookup","arguments":{},"status":"success"}
                """.formatted(STEP_ID)));
        var result = JSON.readTree(response.body());
        assertThat(result.get("arguments")).isEqualTo(JSON.createObjectNode());
        assertThat(result.get("result").isNull()).isTrue();
        assertThat(result.get("duration_ms").isNull()).isTrue();
        assertThat(result.get("error").isNull()).isTrue();
    }

    @Test
    void acceptsNullOptionalsAndZeroDuration() throws Exception {
        var body = input().putNull("status").putNull("error").putNull("result").putNull("duration_ms");
        var response = bridge.call("record_tool_call", body.toString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(request().has("duration_ms")).isFalse();
        body.put("duration_ms", 0);
        response = bridge.call("record_tool_call", body.toString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(request().get("duration_ms").asLong()).isZero();
        assertThat(JSON.readTree(response.body()).get("duration_ms").asLong()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Connection refused", ""})
    void reportsTheErrorFieldAsAClientGapBeforeWriting(String error) throws Exception {
        var response = bridge.call("record_tool_call", input().put("error", error).toString());
        assertThat(response.statusCode()).isEqualTo(501);
        assertThat(JSON.readTree(response.body()).get("error").asString())
                .isEqualTo("client gap: Java tool calls have no error field");
        assertThat(reference.requestCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"step_id\":\"not-a-uuid\"}", "{\"step_id\":\"1-1-1-1-1\"}", "{\"step_id\":null}",
            "{\"arguments\":null}", "{\"arguments\":[]}", "{\"arguments\":\"{}\"}",
            "{\"tool_name\":42}", "{\"status\":\"unknown\"}", "{\"status\":1}",
            "{\"duration_ms\":-1}", "{\"duration_ms\":1.5}", "{\"duration_ms\":\"150\"}",
            "{\"duration_ms\":9223372036854775808}", "{\"error\":{}}"
    })
    void rejectsInvalidArgumentsBeforeWriting(String override) throws Exception {
        var body = input().setAll((ObjectNode) JSON.readTree(override));
        var response = bridge.call("record_tool_call", body.toString());
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JSON.readTree(response.body()).get("error").asString()).startsWith("record_tool_call: ");
        assertThat(reference.requestCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"step_id", "tool_name", "arguments"})
    void rejectsMissingRequiredFieldsBeforeWriting(String field) throws Exception {
        var body = input();
        body.remove(field);
        assertThat(bridge.call("record_tool_call", body.toString()).statusCode()).isEqualTo(400);
        assertThat(reference.requestCount()).isZero();
    }

    private static JsonNode request() {
        var requests = reference.requests("record_tool_call");
        return requests.get(requests.size() - 1).body();
    }

    private static ObjectNode input() {
        return JSON.createObjectNode().put("step_id", STEP_ID).put("tool_name", "lookup")
                .set("arguments", JSON.createObjectNode());
    }
}
