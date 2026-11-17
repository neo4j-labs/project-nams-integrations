package com.neo4jlabs.nams.reasoning;

import com.neo4jlabs.nams.entity.Entity;
import java.util.List;

/**
 * A detailed view of an Agent Step: its recorded Tool Calls and the Entities it influenced.
 *
 * <p>Both lists are immutable; a null list becomes empty.
 *
 * @param step the Agent Step explained
 * @param toolCalls the Tool Calls recorded for the step
 * @param influencedEntities the Entities the step influenced
 */
public record AgentStepExplanation(AgentStep step, List<ToolCall> toolCalls, List<Entity> influencedEntities) {
    public AgentStepExplanation {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        influencedEntities = influencedEntities == null ? List.of() : List.copyOf(influencedEntities);
    }
}
