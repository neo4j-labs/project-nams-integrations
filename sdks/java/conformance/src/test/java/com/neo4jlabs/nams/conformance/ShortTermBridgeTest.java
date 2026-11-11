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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs TCK short-term memory calls through the Java client's bridge transport. */
class ShortTermBridgeTest {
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
    void addMessageSendsTheSessionAsAConversationIdentity() throws Exception {
        var response = bridge.call("add_message", """
                {"session_id":"tck-session-alpha","role":"user","content":"hello",
                 "metadata":{"source":"test","priority":"high"}}
                """);

        assertThat(response.statusCode()).isEqualTo(200);
        var sent = reference.requests("add_message").get(0).body();
        assertThat(UUID.fromString(sent.get("session_id").asString())).isNotNull();
        assertThat(sent.get("role").asString()).isEqualTo("user");
        assertThat(sent.get("content").asString()).isEqualTo("hello");
        assertThat(sent.get("metadata")).isEqualTo(JSON.readTree("{\"source\":\"test\",\"priority\":\"high\"}"));
        var message = JSON.readTree(response.body());
        assertThat(message.get("role").asString()).isEqualTo("user");
        assertThat(message.get("content").asString()).isEqualTo("hello");
        assertThat(message.get("metadata")).isEqualTo(sent.get("metadata"));
        assertThat(UUID.fromString(message.get("id").asString())).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"metadata\":null", ",\"metadata\":{}"})
    void acceptsAbsentNullAndEmptyMetadata(String metadata) throws Exception {
        var response = bridge.call("add_message", """
                {"session_id":"empty","role":"user","content":"hello"%s}
                """.formatted(metadata));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(reference.requests("add_message").get(0).body().has("metadata")).isFalse();
        assertThat(JSON.readTree(response.body()).get("metadata")).isEqualTo(JSON.createObjectNode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"42", "1.5", "true", "null", "[]", "{\"nested\":\"value\"}"})
    void reportsNonStringMetadataValuesAsAClientGapBeforeCallingTheBridge(String value) throws Exception {
        var response = bridge.call("add_message", """
                {"session_id":"typed","role":"user","content":"hello",
                 "metadata":{"source":"test","unsupported":%s}}
                """.formatted(value));

        assertThat(response.statusCode()).isEqualTo(501);
        assertThat(JSON.readTree(response.body()).get("error").asString())
                .isEqualTo("client gap: Java message metadata supports only string values");
        assertThat(reference.requestCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"42", "true", "[]", "\"text\""})
    void rejectsNonObjectMetadataBeforeCallingTheBridge(String value) throws Exception {
        var response = bridge.call("add_message", """
                {"session_id":"invalid","role":"user","content":"hello","metadata":%s}
                """.formatted(value));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JSON.readTree(response.body()).get("error").asString())
                .isEqualTo("add_message: metadata must be an object");
        assertThat(reference.requestCount()).isZero();
    }

    @Test
    void getConversationReturnsTheSessionInInsertionOrder() throws Exception {
        for (var content : new String[] {"first", "second", "third"}) {
            add("ordered", content);
        }
        add("other", "elsewhere");

        var conversation = JSON.readTree(bridge.call("get_conversation", "{\"session_id\":\"ordered\"}").body());
        var again = JSON.readTree(bridge.call("get_conversation", "{\"session_id\":\"ordered\"}").body());
        var other = JSON.readTree(bridge.call("get_conversation", "{\"session_id\":\"other\"}").body());

        assertThat(conversation.get("session_id").asString()).isEqualTo("ordered");
        assertThat(conversation.get("messages").valueStream().map(m -> m.get("content").asString()))
                .containsExactly("first", "second", "third");
        assertThat(conversation.get("created_at").asString()).isEqualTo("2026-11-09T10:00:00Z");
        assertThat(again.get("id")).isEqualTo(conversation.get("id"));
        assertThat(other.get("id")).isNotEqualTo(conversation.get("id"));
        assertThat(other.get("messages")).hasSize(1);
    }

    @Test
    void getConversationPassesTheLimitAndReadsAnUnknownSessionAsEmpty() throws Exception {
        add("limited", "one");
        add("limited", "two");

        var limited = JSON.readTree(bridge.call("get_conversation",
                "{\"session_id\":\"limited\",\"limit\":1}").body());
        var unknown = JSON.readTree(bridge.call("get_conversation", "{\"session_id\":\"unknown\"}").body());

        assertThat(limited.get("messages")).hasSize(1);
        assertThat(reference.requests("get_conversation")).anySatisfy(request ->
                assertThat(request.body().path("limit").asInt()).isEqualTo(1));
        assertThat(unknown.get("session_id").asString()).isEqualTo("unknown");
        assertThat(unknown.get("messages")).isEmpty();
    }

    @Test
    void listSessionsReportsBoundSessionsByName() throws Exception {
        add("listed-a", "one");
        add("listed-a", "two");
        add("listed-b", "three");
        var foreign = UUID.randomUUID().toString();
        reference.addSession(foreign, "not bound by this server");

        var response = bridge.call("list_sessions", "{\"limit\":100}");

        assertThat(response.statusCode()).isEqualTo(200);
        var sessions = JSON.readTree(response.body());
        assertThat(sessions.valueStream().map(s -> s.get("session_id").asString()))
                .contains("listed-a", "listed-b").doesNotContain(foreign);
        assertThat(sessions.valueStream().filter(s -> s.get("session_id").asString().equals("listed-a")))
                .singleElement().satisfies(s -> {
                    assertThat(s.get("message_count").asInt()).isEqualTo(2);
                    assertThat(s.get("created_at").asString()).isEqualTo("2026-11-09T10:00:00Z");
                });
        assertThat(reference.requests("list_sessions")).last()
                .satisfies(request -> assertThat(request.body().get("limit").asInt()).isEqualTo(100));
    }

    @Test
    void clearSessionDeletesOnlyThatSession() throws Exception {
        add("cleared", "gone");
        add("kept", "stays");

        assertThat(bridge.call("clear_session", "{\"session_id\":\"cleared\"}").statusCode()).isEqualTo(204);
        assertThat(bridge.call("clear_session", "{\"session_id\":\"cleared\"}").statusCode()).isEqualTo(204);

        assertThat(JSON.readTree(bridge.call("get_conversation", "{\"session_id\":\"cleared\"}").body())
                .get("messages")).isEmpty();
        assertThat(JSON.readTree(bridge.call("get_conversation", "{\"session_id\":\"kept\"}").body())
                .get("messages")).hasSize(1);
    }

    @Test
    void clearAllDataClearsTheBridgeAndForgetsTheBoundSessions() throws Exception {
        add("bound", "message");
        reference.addSession(UUID.randomUUID().toString(), "not bound by this server");

        assertThat(bridge.call("clear_all_data", "{}").statusCode()).isEqualTo(204);

        assertThat(reference.requests("clear_all_data")).hasSize(1);
        assertThat(reference.sessionCount()).isZero();
        assertThat(JSON.readTree(bridge.call("list_sessions", "{}").body())).isEmpty();
    }

    private static void add(String session, String content) throws Exception {
        var response = bridge.call("add_message", JSON.createObjectNode().put("session_id", session)
                .put("role", "user").put("content", content).toString());
        assertThat(response.statusCode()).isEqualTo(200);
    }
}
