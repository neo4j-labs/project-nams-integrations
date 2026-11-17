package com.neo4jlabs.nams.reasoning;

import java.util.List;
import java.util.UUID;

/**
 * The structured history of the Agent Steps and Tool Calls of a Conversation.
 *
 * <p>Both lists are immutable; a null list becomes empty.
 *
 * @param conversationId the identity of the Conversation
 * @param steps the Agent Steps of the Conversation
 * @param toolCalls the Tool Calls of all the steps
 */
public record ConversationTrace(UUID conversationId, List<AgentStep> steps, List<ToolCall> toolCalls) {
    public ConversationTrace {
        steps = steps == null ? List.of() : List.copyOf(steps);
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    /**
     * Selects the Tool Calls that belong to one Agent Step.
     *
     * @param step the Agent Step to select for
     * @return the Tool Calls whose step id equals the step's id; empty when there are none
     */
    public List<ToolCall> toolCalls(AgentStep step) {
        return toolCalls.stream()
                .filter(call -> java.util.Objects.equals(call.stepId(), step.id()))
                .toList();
    }
}
