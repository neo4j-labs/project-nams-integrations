package com.neo4jlabs.nams.reasoning;

import java.util.List;
import java.util.UUID;

public record ConversationTrace(
        UUID conversationId,
        List<AgentStep> steps,
        List<ToolCall> toolCalls) {
    public ConversationTrace {
        steps = steps == null ? List.of() : List.copyOf(steps);
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public List<ToolCall> toolCalls(AgentStep step) {
        return toolCalls.stream()
                .filter(call -> java.util.Objects.equals(call.stepId(), step.id()))
                .toList();
    }
}
