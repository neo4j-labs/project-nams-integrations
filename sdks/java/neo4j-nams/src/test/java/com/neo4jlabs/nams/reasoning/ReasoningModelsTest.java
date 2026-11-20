package com.neo4jlabs.nams.reasoning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReasoningModelsTest {
    private static final UUID ID = UUID.fromString("15c63f73-f00f-45de-b62e-851ea483a552");
    private static final UUID STEP_ID = UUID.fromString("673139d8-dd48-48eb-a5a9-cc84e6e938e3");

    @Test
    void supportsReasoningStepsWithAndWithoutResult() {
        var withoutResult = new NewAgentStep("reason", "act");
        var withResult = new NewAgentStep("reason", "act", "done");

        assertThat(NewAgentStep.class.isRecord()).isTrue();
        assertThat(withoutResult.result()).isNull();
        assertThat(withoutResult.getResult()).isEmpty();
        assertThat(withResult.result()).isEqualTo("done");
        assertThat(withResult.getResult()).contains("done");
    }

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void refusesAMetricThatJsonCannotCarry(double value) {
        var metrics = Map.of("latency_ms", 820.5, "tokens", value);

        assertThatThrownBy(() -> new TraceCompletion(null, null, null, metrics, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("metric \"tokens\" must be a finite number");
    }

    @Test
    void refusesAMissingMetric() {
        var metrics = new HashMap<String, Double>();
        metrics.put("tokens", null);

        assertThatThrownBy(() -> new TraceCompletion(null, null, null, metrics, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("metric \"tokens\" must be a finite number");
    }

    @Test
    void keepsTheMetricsInTheirOrderAndTheRelatedEntities() {
        var metrics = new LinkedHashMap<String, Double>();
        metrics.put("tokens", 1200.0);
        metrics.put("latency_ms", 820.5);

        var completion = new TraceCompletion("done", true, "none", metrics, List.of(ID));

        assertThat(completion.metrics()).containsExactly(Map.entry("tokens", 1200.0), Map.entry("latency_ms", 820.5));
        assertThat(completion.relatedEntityIds()).containsExactly(ID);
        assertThat(new TraceCompletion("done", true).metrics()).isEmpty();
        assertThat(new TraceCompletion("done", true).relatedEntityIds()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void aBlankUserIsRefused(String userId) {
        assertThatThrownBy(() -> new TraceSearch("Find a hotel", 5, true, null, null, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new StepSearch("hotels", userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
    }

    @Test
    void buildsSuccessfulToolCallsByDefault() {
        var request = NewToolCall.builder("memory_search_entities", "{\"query\":\"alice\"}")
                .output("{\"entities\":[]}")
                .duration(Duration.ofMillis(150))
                .build();

        assertThat(NewToolCall.class.isRecord()).isTrue();
        assertThat(request.status()).isEqualTo(ToolCallStatus.SUCCESS);
        assertThat(request.output()).isEqualTo("{\"entities\":[]}");
        assertThat(request.duration()).isEqualTo(Duration.ofMillis(150));
        assertThat(request.getOutput()).contains("{\"entities\":[]}");
        assertThat(request.getDuration()).contains(Duration.ofMillis(150));
    }

    @Test
    void toolCallsCompareByUuid() {
        var first = new ToolCall(ID, STEP_ID, "first", "{}", (String) null, ToolCallStatus.SUCCESS, null, null);
        var second = new ToolCall(
                ID,
                STEP_ID,
                "renamed",
                "{\"changed\":true}",
                "failed",
                ToolCallStatus.ERROR,
                Duration.ofMillis(1),
                Instant.EPOCH);

        assertThat(ToolCall.class.isRecord()).isTrue();
        assertThat(first.output()).isNull();
        assertThat(first.duration()).isNull();
        assertThat(first.createdAt()).isNull();
        assertThat(first.getOutput()).isEmpty();
        assertThat(first.getDuration()).isEmpty();
        assertThat(first.getCreatedAt()).isEmpty();
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }
}
