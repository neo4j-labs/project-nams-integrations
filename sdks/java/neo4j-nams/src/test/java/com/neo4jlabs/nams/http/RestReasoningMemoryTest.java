package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.reasoning.AgentStep;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.reasoning.ToolCallStatus;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** Reasoning memory over REST: the route, query, and body of each operation, and its response mapping. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class RestReasoningMemoryTest {
    private static final UUID CONVERSATION = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");
    private static final UUID STEP = UUID.fromString("0e8b6c63-1b9a-4b55-9c1e-6a0f41d2f6aa");
    private static final UUID CALL = UUID.fromString("3b3af5b6-2bff-41fc-bdb2-c72e63822d47");
    private static final UUID TRACE = UUID.fromString("5d1c2f4e-8a7b-4c3d-9e2f-1a0b9c8d7e6f");

    @Test
    void recordToolCallSendsTheError(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/reasoning/tool-calls"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":"%s","stepId":"%s","toolName":"search","status":"error"}
                        """.formatted(CALL, STEP))));

        var call = await(rest(server)
                .reasoning()
                .recordToolCall(
                        STEP,
                        NewToolCall.builder("search", "{}")
                                .status(ToolCallStatus.ERROR)
                                .error("timeout")
                                .build()));

        assertThat(call.error()).isEqualTo("timeout");
        verify(postRequestedFor(urlEqualTo("/v1/reasoning/tool-calls"))
                .withRequestBody(equalToJson("""
                {"stepId":"%s","toolName":"search","input":"{}","status":"error","error":"timeout"}
                """.formatted(STEP))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("stepsWithoutAThoughtOrAnAction")
    void addStepRefusesAStepThatNamsCannotStoreBeforeAnyRequest(
            String missing, NewReasoningStep step, WireMockRuntimeInfo server) {
        var reasoning = rest(server).reasoning();

        assertThatThrownBy(() -> reasoning.addStep(TRACE, step))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(missing);
        assertThat(getAllServeEvents()).isEmpty();
    }

    static Stream<Arguments> stepsWithoutAThoughtOrAnAction() {
        return Stream.of(
                Arguments.of("thought", new NewReasoningStep(null, "search_hotels", null)),
                Arguments.of("thought", new NewReasoningStep("", "search_hotels", null)),
                Arguments.of("action", new NewReasoningStep("Look up hotels", null, null)),
                Arguments.of("action", new NewReasoningStep("Look up hotels", "", null)));
    }

    @Test
    void addStepReadsANullResultAsNoObservation(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/reasoning/steps"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                        {"id":"%s","conversationId":"%s","traceId":"%s","stepNumber":1,
                          "reasoning":"why","actionTaken":"act","result":null}
                        """.formatted(STEP, CONVERSATION, TRACE))));

        var step = await(rest(server).reasoning().addStep(TRACE, new NewReasoningStep("why", "act", null)));

        assertThat(step.getObservation()).isEmpty();
        verify(postRequestedFor(urlEqualTo("/v1/reasoning/steps")).withRequestBody(equalToJson("""
                {"traceId":"%s","reasoning":"why","actionTaken":"act"}
                """.formatted(TRACE))));
    }

    @Test
    void listStepsReadsTheConversationsSteps(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/reasoning/steps?conversation_id=" + CONVERSATION))
                .willReturn(okJson("""
                {"steps":[{"id":"%s","reasoning":"why","actionTaken":"act","result":"done",
                  "createdAt":"2026-11-09T10:00:00Z","stepNumber":1}]}
                """.formatted(STEP))));

        var steps = await(rest(server).reasoning().listSteps(CONVERSATION));

        assertThat(steps).singleElement().satisfies(step -> {
            assertThat(step.id()).isEqualTo(STEP);
            assertThat(step.conversationId()).isEqualTo(CONVERSATION);
            assertThat(step.reasoning()).isEqualTo("why");
            assertThat(step.createdAt()).contains(Instant.parse("2026-11-09T10:00:00Z"));
        });
    }

    @Test
    void getEntityProvenanceReadsTheServicesProvenanceRows(WireMockRuntimeInfo server) {
        var entity = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/reasoning/provenance/" + entity))
                .willReturn(okJson("""
                {"entityId":"%s","provenance":[{"conversationId":"%s","stepId":"%s","reasoning":"why",
                  "actionTaken":"act","result":null,"toolCallId":"%s","toolName":"search","status":"success",
                  "createdAt":"2026-11-09T10:00:00Z"}]}
                """.formatted(entity, CONVERSATION, STEP, CALL))));

        var provenance = await(rest(server).reasoning().getEntityProvenance(entity));

        assertThat(provenance.entityId()).isEqualTo(entity);
        assertThat(provenance.steps()).singleElement().satisfies(step -> {
            assertThat(step.id()).isEqualTo(STEP);
            assertThat(step.conversationId()).isEqualTo(CONVERSATION);
        });
    }

    @Test
    void getEntityProvenanceReadsTheSpecsStepRows(WireMockRuntimeInfo server) {
        var entity = UUID.randomUUID();
        stubFor(get(urlEqualTo("/v1/reasoning/provenance/" + entity))
                .willReturn(okJson("""
                {"entityId":"%s","steps":[{"id":"%s","conversationId":"%s","reasoning":"why","actionTaken":"act"}]}
                """.formatted(entity, STEP, CONVERSATION))));

        assertThat(await(rest(server).reasoning().getEntityProvenance(entity)).steps())
                .extracting(AgentStep::id)
                .containsExactly(STEP);
    }
}
