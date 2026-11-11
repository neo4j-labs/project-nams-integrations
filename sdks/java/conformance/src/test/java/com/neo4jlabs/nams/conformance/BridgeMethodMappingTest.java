package com.neo4jlabs.nams.conformance;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Every Bridge Method that the TCK protocol defines goes through the Java client: the
 * reference bridge receives the Java client's request, and the TCK receives the client's
 * result in the protocol's shape.
 */
class BridgeMethodMappingTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ID = "5f1d0c3a-3c0e-4f43-9a65-8b8f2a6f4a10";
    private static final String OTHER = "0e8b6c63-1b9a-4b55-9c1e-6a0f41d2f6aa";
    private static final String CALL = "3b3af5b6-2bff-41fc-bdb2-c72e63822d47";
    private static final String SESSION = session("alpha");
    private static final String ENTITY = """
            {"id":"%s","name":"Acme","type":"ORGANIZATION","subtype":null,"description":"A company",
             "embedding":null,"canonical_name":null,"created_at":"2026-11-09T10:00:00Z"}""".formatted(ID);
    private static final String MESSAGE = """
            {"id":"%s","role":"user","content":"hi","timestamp":null,"metadata":{}}""".formatted(CALL);
    private static final String TOOL_CALL = """
            {"id":"%s","tool_name":"search","arguments":{"q":"x"},"result":null,"status":"success",
             "duration_ms":null,"error":null}""".formatted(CALL);
    private static final String STEP = """
            {"id":"%s","trace_id":"%s","step_number":1,"thought":"think","action":null,"observation":null,
             "tool_calls":[%s]}""".formatted(OTHER, ID, TOOL_CALL);
    private static final String UPSTREAM_TRACE = """
            {"id":"%s","session_id":"%s","task":"Plan","steps":[%s],"outcome":null,"success":null,
             "started_at":"2026-11-09T10:00:00Z","completed_at":null}""".formatted(ID, SESSION, STEP);
    private static final String TRACE = """
            {"id":"%s","session_id":"alpha","task":"Plan","steps":[%s],"outcome":null,"success":null,
             "started_at":"2026-11-09T10:00:00Z","completed_at":null}""".formatted(ID, STEP);
    private static final String UNBOUND = "9b2f0c1e-6a3d-4c7b-8e5f-1a2b3c4d5e6f";
    private static final String UNBOUND_TRACE = """
            {"id":"%s","session_id":"%s","task":"Plan","steps":[],"outcome":"done","success":true,
             "started_at":"2026-11-09T10:00:00Z","completed_at":"2026-11-09T10:05:00Z"}""".formatted(ID, UNBOUND);
    private static final String EXPLANATION = """
            {"id":"%s","conversation_id":"%s","reasoning":"why","action_taken":"act","result":null,
             "created_at":"2026-11-09T10:00:00Z","tool_calls":[%s],"influenced_entities":[%s]}"""
            .formatted(OTHER, ID, TOOL_CALL, ENTITY);
    private static final String AGENT_STEP = """
            {"id":"%s","conversation_id":"%s","reasoning":"why","action_taken":"act","result":null,
             "created_at":"2026-11-09T10:00:00Z"}""".formatted(OTHER, ID);
    private static final String CONVERSATION = """
            {"id":"%s","session_id":"%s","messages":[],"title":null,"created_at":"2026-11-09T10:00:00Z",
             "updated_at":null,"user_id":"alice","message_count":null,"metadata":{"source":"tck"}}""".formatted(ID, ID);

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

    @ParameterizedTest(name = "{0}")
    @MethodSource("methods")
    void carriesTheBridgeMethodThroughTheJavaClient(String method, String request, String upstreamRequest,
            String upstreamResponse, String response) throws Exception {
        if (upstreamResponse != null) reference.respond(method, upstreamResponse);

        var answer = bridge.call(method, request);

        assertThat(reference.requests(method)).as("the reference bridge's requests").singleElement()
                .satisfies(sent -> assertThat(sent.body()).isEqualTo(JSON.readTree(upstreamRequest)));
        if (response == null) {
            assertThat(answer.statusCode()).as(answer.body()).isEqualTo(204);
        } else {
            assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
            assertThat(JSON.readTree(answer.body())).isEqualTo(JSON.readTree(response));
        }
    }

    @Test
    void deleteConversationClearsTheReferenceSession() throws Exception {
        var answer = bridge.call("delete_conversation", "{\"conversation_id\":\"%s\"}".formatted(ID));

        assertThat(answer.statusCode()).as(answer.body()).isEqualTo(204);
        assertThat(reference.requests("delete_conversation")).isEmpty();
        assertThat(reference.requests("clear_session")).singleElement()
                .satisfies(sent -> assertThat(sent.body())
                        .isEqualTo(JSON.readTree("{\"session_id\":\"%s\"}".formatted(ID))));
    }

    static Stream<Arguments> methods() {
        return Stream.of(
                method("search_messages", """
                        {"query":"Python","session_id":"alpha","limit":5,"threshold":0.0}""", """
                        {"query":"Python","session_id":"%s","limit":5,"threshold":0.0}""".formatted(SESSION),
                        "[" + MESSAGE + "]", "[" + MESSAGE + "]"),
                method("delete_message", "{\"message_id\":\"%s\"}".formatted(CALL),
                        "{\"message_id\":\"%s\"}".formatted(CALL), "{\"deleted\":true}", "{\"deleted\":true}"),
                method("add_entity", """
                        {"name":"Acme","entity_type":"ORGANIZATION","description":"A company"}""", """
                        {"name":"Acme","entity_type":"ORGANIZATION","type":"ORGANIZATION","description":"A company"}""",
                        ENTITY, ENTITY),
                method("add_preference", "{\"category\":\"food\",\"preference\":\"pizza\"}",
                        "{\"category\":\"food\",\"preference\":\"pizza\"}",
                        "{\"id\":\"%s\",\"category\":\"food\",\"preference\":\"pizza\",\"context\":null}".formatted(ID),
                        """
                        {"id":"%s","category":"food","preference":"pizza","context":null,"embedding":null}"""
                                .formatted(ID)),
                method("add_fact", "{\"subject\":\"Alice\",\"predicate\":\"KNOWS\",\"obj\":\"Bob\"}",
                        "{\"subject\":\"Alice\",\"predicate\":\"KNOWS\",\"obj\":\"Bob\"}",
                        "{\"id\":\"%s\",\"subject\":\"Alice\",\"predicate\":\"KNOWS\",\"object\":\"Bob\"}".formatted(ID),
                        """
                        {"id":"%s","subject":"Alice","predicate":"KNOWS","object":"Bob","embedding":null}"""
                                .formatted(ID)),
                method("search_preferences", "{\"query\":\"pizza\",\"category\":\"food\"}",
                        "{\"query\":\"pizza\",\"category\":\"food\",\"limit\":10}", "[]", "[]"),
                method("get_entity_by_name", "{\"name\":\"Acme\"}", "{\"name\":\"Acme\"}", ENTITY, ENTITY),
                method("get_related_entities", "{\"entity_id\":\"%s\",\"depth\":2}".formatted(ID),
                        "{\"entity_id\":\"%s\",\"depth\":2}".formatted(ID), "[" + ENTITY + "]", "[" + ENTITY + "]"),
                method("start_trace", "{\"session_id\":\"alpha\",\"task\":\"Plan\"}",
                        "{\"session_id\":\"%s\",\"task\":\"Plan\"}".formatted(SESSION), UPSTREAM_TRACE, TRACE),
                method("add_step", "{\"trace_id\":\"%s\",\"thought\":\"think\"}".formatted(ID),
                        "{\"trace_id\":\"%s\",\"thought\":\"think\"}".formatted(ID), STEP, STEP),
                method("complete_trace", "{\"trace_id\":\"%s\",\"outcome\":\"done\",\"success\":true}".formatted(ID),
                        "{\"trace_id\":\"%s\",\"outcome\":\"done\",\"success\":true}".formatted(ID),
                        UNBOUND_TRACE, UNBOUND_TRACE),
                method("get_trace_with_steps", "{\"trace_id\":\"%s\"}".formatted(ID),
                        "{\"trace_id\":\"%s\"}".formatted(ID), UNBOUND_TRACE, UNBOUND_TRACE),
                method("list_traces", "{\"session_id\":\"alpha\"}",
                        "{\"session_id\":\"%s\",\"limit\":100}".formatted(SESSION), "[" + UPSTREAM_TRACE + "]",
                        "[" + TRACE + "]"),
                method("get_tool_stats", "{\"tool_name\":\"search\"}", "{\"tool_name\":\"search\"}", """
                        [{"name":"search","total_calls":3,"successful_calls":2,"failed_calls":1,"success_rate":0.5,
                          "avg_duration_ms":null}]""", """
                        [{"name":"search","total_calls":3,"successful_calls":2,"failed_calls":1,"success_rate":0.5,
                          "avg_duration_ms":null}]"""),
                method("add_relationship", """
                        {"source_id":"%s","target_id":"%s","relationship_type":"KNOWS"}""".formatted(ID, OTHER), """
                        {"source_id":"%s","target_id":"%s","relationship_type":"KNOWS"}""".formatted(ID, OTHER), """
                        {"id":"rel-1","source_id":"%s","target_id":"%s","relationship_type":"KNOWS","properties":{}}"""
                                .formatted(ID, OTHER), """
                        {"id":"rel-1","source_id":"%s","target_id":"%s","relationship_type":"KNOWS","properties":{}}"""
                                .formatted(ID, OTHER)),
                method("add_relationship", """
                        {"source_id":"%s","target_id":"%s","relationship_type":"KNOWS","properties":{"since":2020}}"""
                        .formatted(ID, OTHER), """
                        {"source_id":"%s","target_id":"%s","relationship_type":"KNOWS","properties":{"since":2020}}"""
                        .formatted(ID, OTHER), """
                        {"id":"rel-1","source_id":"%s","target_id":"%s","relationship_type":"KNOWS",
                         "properties":{"since":2020}}""".formatted(ID, OTHER), """
                        {"id":"rel-1","source_id":"%s","target_id":"%s","relationship_type":"KNOWS","properties":{}}"""
                        .formatted(ID, OTHER)),
                method("merge_duplicate_entities", "{\"source_id\":\"%s\",\"target_id\":\"%s\"}".formatted(OTHER, ID),
                        "{\"source_id\":\"%s\",\"target_id\":\"%s\"}".formatted(OTHER, ID), ENTITY, ENTITY),
                method("merge_duplicate_entities", """
                        {"source_id":"%s","target_id":"%s","canonical_name":"Acme"}""".formatted(OTHER, ID), """
                        {"source_id":"%s","target_id":"%s","canonical_name":"Acme"}""".formatted(OTHER, ID),
                        ENTITY, ENTITY),
                method("get_similar_traces", "{\"task\":\"Plan\"}",
                        "{\"task\":\"Plan\",\"limit\":5,\"success_only\":true}", "[]", "[]"),
                method("create_conversation", "{\"user_id\":\"alice\",\"metadata\":{\"source\":\"tck\"}}",
                        "{\"user_id\":\"alice\",\"metadata\":{\"source\":\"tck\"}}", CONVERSATION, CONVERSATION),
                method("list_conversations", "{\"limit\":5}", "{\"limit\":5}", "[" + CONVERSATION + "]",
                        "[" + CONVERSATION + "]"),
                method("get_conversation_metadata", "{\"conversation_id\":\"%s\"}".formatted(ID),
                        "{\"conversation_id\":\"%s\"}".formatted(ID), CONVERSATION, CONVERSATION),
                method("get_context", "{\"conversation_id\":\"%s\"}".formatted(ID),
                        "{\"conversation_id\":\"%s\"}".formatted(ID), """
                        {"reflections":[{"id":"%s","content":"r"}],"observations":[],"recent_messages":[%s]}"""
                                .formatted(OTHER, MESSAGE), """
                        {"reflections":[{"id":"%s","conversation_id":"%s","content":"r","created_at":null}],
                         "observations":[],"recent_messages":[%s]}""".formatted(OTHER, ID, MESSAGE)),
                method("bulk_add_messages", """
                        {"conversation_id":"%s","messages":[{"role":"user","content":"hi"}]}""".formatted(ID), """
                        {"conversation_id":"%s","messages":[{"role":"user","content":"hi"}]}""".formatted(ID),
                        "[" + MESSAGE + "]", "[" + MESSAGE + "]"),
                method("get_observations", "{\"conversation_id\":\"%s\",\"limit\":3}".formatted(ID),
                        "{\"conversation_id\":\"%s\",\"limit\":3}".formatted(ID),
                        "[{\"id\":\"%s\",\"content\":\"o\"}]".formatted(OTHER), """
                        [{"id":"%s","conversation_id":"%s","content":"o","window_start":null,"window_end":null,
                          "created_at":null}]""".formatted(OTHER, ID)),
                method("get_reflections", "{\"conversation_id\":\"%s\"}".formatted(ID),
                        "{\"conversation_id\":\"%s\"}".formatted(ID), "[]", "[]"),
                method("list_entities", "{\"type\":\"ORGANIZATION\",\"limit\":2}",
                        "{\"type\":\"ORGANIZATION\",\"limit\":2}", "[" + ENTITY + "]", "[" + ENTITY + "]"),
                method("get_entity", "{\"entity_id\":\"%s\"}".formatted(ID), "{\"entity_id\":\"%s\"}".formatted(ID),
                        ENTITY, ENTITY),
                method("update_entity", "{\"entity_id\":\"%s\",\"name\":\"Acme\"}".formatted(ID),
                        "{\"entity_id\":\"%s\",\"name\":\"Acme\"}".formatted(ID), ENTITY, ENTITY),
                method("delete_entity", "{\"entity_id\":\"%s\"}".formatted(ID), "{\"entity_id\":\"%s\"}".formatted(ID),
                        "", null),
                method("set_entity_feedback", "{\"entity_id\":\"%s\",\"user_score\":0.5,\"confirmed\":true}".formatted(ID),
                        "{\"entity_id\":\"%s\",\"user_score\":0.5,\"confirmed\":true}".formatted(ID),
                        "{\"id\":\"%s\",\"updated\":true}".formatted(ID), "{\"id\":\"%s\",\"updated\":true}".formatted(ID)),
                method("get_entity_history", "{\"entity_id\":\"%s\"}".formatted(ID),
                        "{\"entity_id\":\"%s\"}".formatted(ID), """
                        {"entity_id":"%s","mentions":[{"conversation_id":"%s","message_id":null,"content":"Acme",
                          "timestamp":"2026-11-09T10:00:00Z"}]}""".formatted(ID, OTHER), """
                        {"entity_id":"%s","mentions":[{"conversation_id":"%s","message_id":null,"content":"Acme",
                          "timestamp":"2026-11-09T10:00:00Z"}]}""".formatted(ID, OTHER)),
                method("merge_entities", "{\"source_id\":\"%s\",\"target_id\":\"%s\"}".formatted(OTHER, ID),
                        "{\"source_id\":\"%s\",\"target_id\":\"%s\"}".formatted(OTHER, ID),
                        "{\"source_id\":\"%s\",\"target_id\":\"%s\",\"status\":\"merged\"}".formatted(OTHER, ID),
                        "{\"source_id\":\"%s\",\"target_id\":\"%s\",\"status\":\"merged\"}".formatted(OTHER, ID)),
                method("get_entity_graph", "{}", "{}", """
                        {"nodes":[{"id":"%s","name":"Acme","type":"ORGANIZATION"}],
                         "edges":[{"id":"e-1","source":"%s","target":"%s","type":"KNOWS"}]}""".formatted(ID, ID, OTHER),
                        """
                        {"nodes":[{"id":"%s","name":"Acme","type":"ORGANIZATION"}],
                         "edges":[{"id":"e-1","source":"%s","target":"%s","type":"KNOWS"}]}""".formatted(ID, ID, OTHER)),
                method("record_step", """
                        {"conversation_id":"%s","reasoning":"why","action_taken":"act"}""".formatted(ID), """
                        {"conversation_id":"%s","reasoning":"why","action_taken":"act"}""".formatted(ID),
                        AGENT_STEP, AGENT_STEP),
                method("list_steps", "{\"conversation_id\":\"%s\"}".formatted(ID),
                        "{\"conversation_id\":\"%s\"}".formatted(ID), "[" + AGENT_STEP + "]", "[" + AGENT_STEP + "]"),
                method("explain_step", "{\"step_id\":\"%s\"}".formatted(OTHER), "{\"step_id\":\"%s\"}".formatted(OTHER),
                        EXPLANATION, EXPLANATION),
                method("get_trace_by_conversation", "{\"conversation_id\":\"%s\"}".formatted(ID),
                        "{\"conversation_id\":\"%s\"}".formatted(ID),
                        "{\"conversation_id\":\"%s\",\"steps\":[%s],\"tool_calls\":[]}".formatted(ID, AGENT_STEP),
                        "{\"conversation_id\":\"%s\",\"steps\":[%s],\"tool_calls\":[]}".formatted(ID, AGENT_STEP)),
                method("get_entity_provenance", "{\"entity_id\":\"%s\"}".formatted(ID),
                        "{\"entity_id\":\"%s\"}".formatted(ID),
                        "{\"entity_id\":\"%s\",\"steps\":[%s]}".formatted(ID, AGENT_STEP),
                        "{\"entity_id\":\"%s\",\"steps\":[%s]}".formatted(ID, AGENT_STEP)),
                method("cypher_query", "{\"cypher\":\"RETURN $user_id AS id\",\"params\":{\"user_id\":\"alice\"}}",
                        "{\"cypher\":\"RETURN $user_id AS id\",\"params\":{\"user_id\":\"alice\"}}",
                        "{\"columns\":[\"id\"],\"rows\":[[\"alice\"]],\"stats\":null}",
                        "{\"columns\":[\"id\"],\"rows\":[[\"alice\"]],\"stats\":{}}"));
    }

    @Test
    void clearAllDataGoesThroughTheJavaClient() throws Exception {
        assertThat(bridge.call("clear_all_data", "{}").statusCode()).isEqualTo(204);

        assertThat(reference.requests("clear_all_data")).singleElement()
                .satisfies(sent -> assertThat(sent.body()).isEqualTo(JSON.createObjectNode()));
    }

    @Test
    void anUnknownTraceOrNameAnswersNull() throws Exception {
        reference.respond("get_trace_with_steps", "null");
        reference.respond("get_entity_by_name", "null");

        assertThat(bridge.call("get_trace_with_steps", "{\"trace_id\":\"%s\"}".formatted(ID)).statusCode())
                .isEqualTo(204);
        assertThat(bridge.call("get_entity_by_name", "{\"name\":\"Nobody\"}").statusCode()).isEqualTo(204);
    }

    @ParameterizedTest
    @MethodSource("valuesTheClientCannotCarry")
    void reportsAValueTheClientCannotCarryAsAClientGap(String method, String request, String gap) throws Exception {
        var response = bridge.call(method, request);

        assertThat(response.statusCode()).isEqualTo(501);
        assertThat(JSON.readTree(response.body()).get("error").asString()).isEqualTo("client gap: " + gap);
        assertThat(reference.requestCount()).isZero();
    }

    static Stream<Arguments> valuesTheClientCannotCarry() {
        return Stream.of(
                arguments("create_conversation", "{\"user_id\":\"alice\",\"metadata\":{\"count\":1}}",
                        "Java message metadata supports only string values"));
    }

    @Test
    void anUnknownMethodIsNotFound() throws Exception {
        assertThat(bridge.call("rotate_api_key", "{}").statusCode()).isEqualTo(404);
        assertThat(reference.requestCount()).isZero();
    }

    private static Arguments method(String method, String request, String upstreamRequest, String upstreamResponse,
            String response) {
        return arguments(method, request, upstreamRequest, upstreamResponse, response);
    }

    private static String session(String name) {
        return UUID.nameUUIDFromBytes(("tck.session:" + name).getBytes(UTF_8)).toString();
    }
}
