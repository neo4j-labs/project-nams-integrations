package com.neo4jlabs.nams.http;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.entity.NewPreference;
import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;

import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The operations the hosted REST API has no route for fail without a request, as in the TypeScript client. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class RestNotSupportedTest {
    private static final UUID ID = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");

    @ParameterizedTest(name = "{0}")
    @MethodSource("unsupported")
    void failsWithNotSupportedBeforeAnyRequest(String operation, Function<MemoryClient, CompletableFuture<?>> call,
            WireMockRuntimeInfo server) {
        var future = call.apply(RestShortTermMemoryTest.rest(server));

        assertThatThrownBy(() -> await(future)).isInstanceOfSatisfying(NotSupportedException.class, failure -> {
            assertThat(failure.operation()).isEqualTo(operation);
            assertThat(failure).hasMessageContaining("REST transport");
        });
        assertThat(getAllServeEvents()).isEmpty();
    }

    static Stream<Arguments> unsupported() {
        return Stream.of(
                operation("deleteMessage", client -> client.shortTerm().deleteMessage(ID)),
                operation("addPreference", client -> client.longTerm().addPreference(new NewPreference("food", "pizza"))),
                operation("addFact", client -> client.longTerm().addFact("Alice", "KNOWS", "Bob")),
                operation("searchPreferences", client -> client.longTerm().searchPreferences("pizza")),
                operation("getRelatedEntities", client -> client.longTerm().getRelatedEntities(ID)),
                operation("mergeDuplicateEntities", client -> client.longTerm().mergeDuplicateEntities(ID, ID)),
                operation("updateEntity", client -> client.longTerm().updateEntity(ID, new EntityUpdate("Acme", null))),
                operation("setEntityFeedback", client -> client.longTerm().setEntityFeedback(ID, 0.5, true)),
                operation("startTrace", client -> client.reasoning().startTrace(ID, "task")),
                operation("addStep", client -> client.reasoning().addStep(ID, new NewReasoningStep("think", null, null))),
                operation("completeTrace", client -> client.reasoning().completeTrace(ID)),
                operation("getTraceWithSteps", client -> client.reasoning().getTraceWithSteps(ID)),
                operation("listTraces", client -> client.reasoning().listTraces()),
                operation("getToolStats", client -> client.reasoning().getToolStats()),
                operation("getSimilarTraces", client -> client.reasoning().getSimilarTraces("task")));
    }

    private static Arguments operation(String name, Function<MemoryClient, CompletableFuture<?>> call) {
        return Arguments.of(name, call);
    }
}
