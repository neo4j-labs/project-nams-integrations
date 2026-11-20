package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.http.BridgeShortTermMemoryTest.bridge;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.reasoning.AgentStep;
import com.neo4jlabs.nams.reasoning.ListTraces;
import com.neo4jlabs.nams.reasoning.NewAgentStep;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import com.neo4jlabs.nams.reasoning.NewReasoningTrace;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.reasoning.ReasoningStep;
import com.neo4jlabs.nams.reasoning.ReasoningTrace;
import com.neo4jlabs.nams.reasoning.ToolCall;
import com.neo4jlabs.nams.reasoning.ToolCallStatus;
import com.neo4jlabs.nams.reasoning.ToolStats;
import com.neo4jlabs.nams.reasoning.TraceCompletion;
import com.neo4jlabs.nams.reasoning.TraceSearch;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** Reasoning memory over the bridge: one Bridge Method per operation, with its snake_case body. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class BridgeReasoningMemoryTest {
    private static final UUID SESSION = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");
    private static final UUID TRACE = UUID.fromString("5f1d0c3a-3c0e-4f43-9a65-8b8f2a6f4a10");
    private static final UUID STEP = UUID.fromString("0e8b6c63-1b9a-4b55-9c1e-6a0f41d2f6aa");
    private static final UUID CALL = UUID.fromString("3b3af5b6-2bff-41fc-bdb2-c72e63822d47");
    private static final String TRACE_JSON = """
            {"id":"%s","session_id":"%s","task":"Plan a trip","outcome":"done","success":true,
             "started_at":"2026-11-09T10:00:00Z","completed_at":"2026-11-09T10:05:00Z","steps":[
               {"id":"%s","trace_id":"%s","step_number":1,"thought":"think","action":"search","observation":"found",
                "tool_calls":[{"id":"%s","tool_name":"search","arguments":{"q":"Paris"},"result":["Louvre"],
                  "status":"error","duration_ms":12,"error":"timeout"}]}]}
            """.formatted(TRACE, SESSION, STEP, TRACE, CALL);
    private static final ReasoningTrace TRACE_VALUE = new ReasoningTrace(
            TRACE,
            SESSION,
            "Plan a trip",
            List.of(new ReasoningStep(
                    STEP,
                    TRACE,
                    1,
                    "think",
                    "search",
                    "found",
                    List.of(new ToolCall(
                            CALL,
                            STEP,
                            "search",
                            "{\"q\":\"Paris\"}",
                            "[\"Louvre\"]",
                            ToolCallStatus.ERROR,
                            Duration.ofMillis(12),
                            null,
                            "timeout")))),
            "done",
            true,
            Instant.parse("2026-11-09T10:00:00Z"),
            Instant.parse("2026-11-09T10:05:00Z"));

    @Test
    void startTracePostsTheSessionAndTask(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/start_trace")).willReturn(okJson("""
                {"id":"%s","session_id":"%s","task":"Plan a trip","steps":[],"started_at":"2026-11-09T10:00:00Z"}
                """.formatted(TRACE, SESSION))));

        var trace = await(bridge(server).reasoning().startTrace(SESSION, "Plan a trip"));

        assertThat(trace)
                .usingRecursiveComparison()
                .isEqualTo(new ReasoningTrace(
                        TRACE,
                        SESSION,
                        "Plan a trip",
                        List.of(),
                        null,
                        null,
                        Instant.parse("2026-11-09T10:00:00Z"),
                        null));
        verify(postRequestedFor(urlEqualTo("/start_trace")).withRequestBody(equalToJson("""
                {"session_id":"%s","task":"Plan a trip"}
                """.formatted(SESSION))));
    }

    @Test
    void addStepPostsTheTraceAndTheGivenParts(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_step")).willReturn(okJson("""
                {"id":"%s","trace_id":"%s","step_number":2,"thought":"think","action":null,"observation":null,
                 "tool_calls":[]}
                """.formatted(STEP, TRACE))));

        var step = await(bridge(server).reasoning().addStep(TRACE, new NewReasoningStep("think", null, null)));

        assertThat(step)
                .usingRecursiveComparison()
                .isEqualTo(new ReasoningStep(STEP, TRACE, 2, "think", null, null, List.of()));
        verify(postRequestedFor(urlEqualTo("/add_step"))
                .withRequestBody(equalToJson("{\"trace_id\":\"%s\",\"thought\":\"think\"}".formatted(TRACE))));
    }

    @Test
    void recordToolCallSendsTheError(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/record_tool_call")).willReturn(okJson("""
                {"id":"%s","tool_name":"search","arguments":{},"result":null,"status":"error","duration_ms":null,
                 "error":"timeout"}
                """.formatted(CALL))));

        var call = await(bridge(server)
                .reasoning()
                .recordToolCall(
                        STEP,
                        NewToolCall.builder("search", "{}")
                                .status(ToolCallStatus.ERROR)
                                .error("timeout")
                                .build()));

        assertThat(call.error()).isEqualTo("timeout");
        verify(postRequestedFor(urlEqualTo("/record_tool_call")).withRequestBody(equalToJson("""
                {"step_id":"%s","tool_name":"search","arguments":{},"status":"error","error":"timeout"}
                """.formatted(STEP))));
    }

    @Test
    void completeTracePostsTheOutcomeAndSuccess(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/complete_trace")).willReturn(okJson(TRACE_JSON)));

        var trace = await(bridge(server).reasoning().completeTrace(TRACE, new TraceCompletion("done", true)));

        assertThat(trace).usingRecursiveComparison().isEqualTo(TRACE_VALUE);
        verify(postRequestedFor(urlEqualTo("/complete_trace")).withRequestBody(equalToJson("""
                {"trace_id":"%s","outcome":"done","success":true}
                """.formatted(TRACE))));
    }

    @Test
    void completeTraceWithoutAnOutcomeSendsOnlyTheTrace(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/complete_trace")).willReturn(okJson(TRACE_JSON)));

        await(bridge(server).reasoning().completeTrace(TRACE));

        verify(postRequestedFor(urlEqualTo("/complete_trace"))
                .withRequestBody(equalToJson("{\"trace_id\":\"%s\"}".formatted(TRACE))));
    }

    @Test
    void getTraceWithStepsReadsNullAsNoTrace(WireMockRuntimeInfo server) {
        var missing = UUID.randomUUID();
        stubFor(post(urlEqualTo("/get_trace_with_steps"))
                .withRequestBody(equalToJson("{\"trace_id\":\"%s\"}".formatted(TRACE)))
                .willReturn(okJson(TRACE_JSON)));
        stubFor(post(urlEqualTo("/get_trace_with_steps"))
                .withRequestBody(equalToJson("{\"trace_id\":\"%s\"}".formatted(missing)))
                .willReturn(okJson("null")));

        assertThat(await(bridge(server).reasoning().getTraceWithSteps(TRACE)))
                .hasValueSatisfying(
                        trace -> assertThat(trace).usingRecursiveComparison().isEqualTo(TRACE_VALUE));
        assertThat(await(bridge(server).reasoning().getTraceWithSteps(missing))).isEmpty();
    }

    @Test
    void listTracesPostsTheSessionAndTheLimitWhenGiven(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_traces")).willReturn(okJson("[" + TRACE_JSON + "]")));

        assertThat(await(bridge(server).reasoning().listTraces(new ListTraces(SESSION, 5, null, null))))
                .satisfies(page -> assertThat(page.traces())
                        .singleElement()
                        .usingRecursiveComparison()
                        .isEqualTo(TRACE_VALUE))
                .satisfies(page -> assertThat(page.hasMore()).isFalse());
        assertThat(await(bridge(server).reasoning().listTraces(new ListTraces(null, null, null, null)))
                        .traces())
                .hasSize(1);
        verify(postRequestedFor(urlEqualTo("/list_traces"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\",\"limit\":5}".formatted(SESSION))));
        verify(postRequestedFor(urlEqualTo("/list_traces")).withRequestBody(equalToJson("{}")));
    }

    @Test
    void getToolStatsPostsTheToolWhenGiven(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_tool_stats")).willReturn(okJson("""
                [{"name":"search","total_calls":3,"successful_calls":2,"failed_calls":1,"success_rate":0.667,
                  "avg_duration_ms":150.0}]
                """)));

        assertThat(await(bridge(server).reasoning().getToolStats("search")))
                .containsExactly(new ToolStats("search", 3, 2, 1, 0.667, 150.0, null));
        assertThat(await(bridge(server).reasoning().getToolStats())).hasSize(1);
        verify(postRequestedFor(urlEqualTo("/get_tool_stats"))
                .withRequestBody(equalToJson("{\"tool_name\":\"search\"}")));
        verify(postRequestedFor(urlEqualTo("/get_tool_stats")).withRequestBody(equalToJson("{}")));
    }

    @Test
    void getSimilarTracesPostsTheTaskLimitAndSuccessFilter(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_similar_traces")).willReturn(okJson("[" + TRACE_JSON + "]")));

        assertThat(await(bridge(server).reasoning().getSimilarTraces("Plan a trip", 3, false, null)))
                .hasSize(1);
        assertThat(await(bridge(server).reasoning().getSimilarTraces("Plan a trip", 5, true, null)))
                .hasSize(1);
        verify(postRequestedFor(urlEqualTo("/get_similar_traces"))
                .withRequestBody(equalToJson("{\"task\":\"Plan a trip\",\"limit\":3,\"success_only\":false}")));
        verify(postRequestedFor(urlEqualTo("/get_similar_traces"))
                .withRequestBody(equalToJson("{\"task\":\"Plan a trip\",\"limit\":5,\"success_only\":true}")));
    }

    @Test
    void recordStepPostsTheConversationAndStep(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/record_step")).willReturn(okJson("""
                {"id":"%s","conversation_id":"%s","reasoning":"why","action_taken":"act","result":"done",
                 "created_at":"2026-11-09T10:00:00Z"}
                """.formatted(STEP, SESSION))));

        var step = await(bridge(server).reasoning().recordStep(SESSION, new NewAgentStep("why", "act", "done")));

        assertThat(step.id()).isEqualTo(STEP);
        assertThat(step.conversationId()).isEqualTo(SESSION);
        assertThat(step.result()).contains("done");
        assertThat(step.createdAt()).contains(Instant.parse("2026-11-09T10:00:00Z"));
        verify(postRequestedFor(urlEqualTo("/record_step")).withRequestBody(equalToJson("""
                {"conversation_id":"%s","reasoning":"why","action_taken":"act","result":"done"}
                """.formatted(SESSION))));
    }

    @Test
    void listStepsPostsTheConversation(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_steps")).willReturn(okJson("""
                [{"id":"%s","conversation_id":"%s","reasoning":"why","action_taken":"act"}]
                """.formatted(STEP, SESSION))));

        assertThat(await(bridge(server).reasoning().listSteps(SESSION)))
                .singleElement()
                .satisfies(step -> assertThat(step.actionTaken()).isEqualTo("act"));
        verify(postRequestedFor(urlEqualTo("/list_steps"))
                .withRequestBody(equalToJson("{\"conversation_id\":\"%s\"}".formatted(SESSION))));
    }

    @Test
    void explainStepPostsTheStep(WireMockRuntimeInfo server) {
        var entity = UUID.randomUUID();
        stubFor(post(urlEqualTo("/explain_step")).willReturn(okJson("""
                {"id":"%s","conversation_id":"%s","reasoning":"why","action_taken":"act",
                 "tool_calls":[{"id":"%s","tool_name":"search","arguments":{"q":"x"},"result":null,"status":"success"}],
                 "influenced_entities":[{"id":"%s","name":"Acme","type":"ORGANIZATION"}]}
                """.formatted(STEP, SESSION, CALL, entity))));

        var explanation = await(bridge(server).reasoning().explainStep(STEP));

        assertThat(explanation.step().id()).isEqualTo(STEP);
        assertThat(explanation.toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.stepId()).isEqualTo(STEP);
            assertThat(call.input()).isEqualTo("{\"q\":\"x\"}");
        });
        assertThat(explanation.influencedEntities())
                .extracting(entityValue -> entityValue.id())
                .containsExactly(entity);
        verify(postRequestedFor(urlEqualTo("/explain_step"))
                .withRequestBody(equalToJson("{\"step_id\":\"%s\"}".formatted(STEP))));
    }

    @Test
    void getTraceByConversationPostsTheConversation(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_trace_by_conversation"))
                .willReturn(okJson("""
                {"conversation_id":"%s","steps":[{"id":"%s","conversation_id":"%s","reasoning":"why",
                  "action_taken":"act"}],"tool_calls":[]}
                """.formatted(SESSION, STEP, SESSION))));

        var trace = await(bridge(server).reasoning().getTraceByConversation(SESSION));

        assertThat(trace.conversationId()).isEqualTo(SESSION);
        assertThat(trace.steps()).extracting(AgentStep::id).containsExactly(STEP);
        verify(postRequestedFor(urlEqualTo("/get_trace_by_conversation"))
                .withRequestBody(equalToJson("{\"conversation_id\":\"%s\"}".formatted(SESSION))));
    }

    @Test
    void getEntityProvenancePostsTheEntity(WireMockRuntimeInfo server) {
        var entity = UUID.randomUUID();
        stubFor(post(urlEqualTo("/get_entity_provenance")).willReturn(okJson("""
                {"entity_id":"%s","steps":[{"id":"%s","conversation_id":"%s","reasoning":"why","action_taken":"act"}]}
                """.formatted(entity, STEP, SESSION))));

        var provenance = await(bridge(server).reasoning().getEntityProvenance(entity));

        assertThat(provenance.entityId()).isEqualTo(entity);
        assertThat(provenance.steps()).extracting(AgentStep::id).containsExactly(STEP);
        verify(postRequestedFor(urlEqualTo("/get_entity_provenance"))
                .withRequestBody(equalToJson("{\"entity_id\":\"%s\"}".formatted(entity))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("partsOnlyTheHostedServiceTakes")
    void aPartOnlyTheHostedServiceTakesFailsWithoutARequest(
            String part,
            String operation,
            Function<MemoryClient, CompletableFuture<?>> call,
            WireMockRuntimeInfo server) {
        var future = call.apply(bridge(server));

        assertThatThrownBy(() -> await(future)).isInstanceOfSatisfying(NotSupportedException.class, failure -> {
            assertThat(failure.operation()).isEqualTo(operation);
            assertThat(failure)
                    .hasMessage(operation + " takes no " + part + " on the bridge transport: it is REST-only");
        });
        assertThat(getAllServeEvents()).isEmpty();
    }

    static Stream<Arguments> partsOnlyTheHostedServiceTakes() {
        var entities = List.of(STEP);
        return Stream.of(
                part(
                        "metadata",
                        "startTrace",
                        client -> client.reasoning()
                                .startTrace(
                                        SESSION, new NewReasoningTrace("Plan a trip", Map.of("channel", "web"), null))),
                part(
                        "triggeredByMessageId",
                        "startTrace",
                        client -> client.reasoning()
                                .startTrace(SESSION, new NewReasoningTrace("Plan a trip", null, STEP))),
                part(
                        "traceId",
                        "recordStep",
                        client -> client.reasoning()
                                .recordStep(SESSION, new NewAgentStep("why", "act", null, TRACE, null))),
                part(
                        "metadata",
                        "recordStep",
                        client -> client.reasoning()
                                .recordStep(SESSION, new NewAgentStep("why", "act", null, null, Map.of("model", "m")))),
                part(
                        "messageId",
                        "recordToolCall",
                        client -> client.reasoning()
                                .recordToolCall(
                                        STEP,
                                        NewToolCall.builder("search", "{}")
                                                .messageId(CALL)
                                                .build())),
                part(
                        "touchedEntityIds",
                        "recordToolCall",
                        client -> client.reasoning()
                                .recordToolCall(
                                        STEP,
                                        NewToolCall.builder("search", "{}")
                                                .touchedEntityIds(entities)
                                                .build())),
                part(
                        "errorKind",
                        "completeTrace",
                        client -> client.reasoning()
                                .completeTrace(TRACE, new TraceCompletion(null, null, "timeout", null, null))),
                part(
                        "metrics",
                        "completeTrace",
                        client -> client.reasoning()
                                .completeTrace(
                                        TRACE, new TraceCompletion(null, null, null, Map.of("tokens", 1200.0), null))),
                part(
                        "relatedEntityIds",
                        "completeTrace",
                        client -> client.reasoning()
                                .completeTrace(TRACE, new TraceCompletion(null, null, null, null, entities))),
                part(
                        "minScore",
                        "getSimilarTraces",
                        client -> client.reasoning()
                                .getSimilarTraces(new TraceSearch("Plan a trip", 5, true, 0.5, null, null))),
                part(
                        "sessionId",
                        "getSimilarTraces",
                        client -> client.reasoning()
                                .getSimilarTraces(new TraceSearch("Plan a trip", 5, true, null, SESSION, null))));
    }

    private static Arguments part(String part, String operation, Function<MemoryClient, CompletableFuture<?>> call) {
        return Arguments.of(part, operation, call);
    }
}
