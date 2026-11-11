package com.neo4jlabs.nams.reasoning;

import com.neo4jlabs.nams.entity.Entity;

import java.util.List;

public record AgentStepExplanation(
        AgentStep step,
        List<ToolCall> toolCalls,
        List<Entity> influencedEntities) {
    public AgentStepExplanation {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        influencedEntities =
                influencedEntities == null ? List.of() : List.copyOf(influencedEntities);
    }
}
