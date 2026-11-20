package com.neo4jlabs.nams.user;

/**
 * The counts of a user's User Memory that a deletion removed, by kind.
 *
 * @param conversations the Conversations
 * @param messages their Messages
 * @param entities the Entities in the user's memory
 * @param relationships the relationships between Entities, not the links from an Entity to the Messages it was
 *     extracted from
 * @param aliases the Entities' aliases
 * @param observations the Conversations' observations
 * @param reflections the Conversations' reflections
 * @param reasoningTraces the reasoning traces
 * @param agentSteps the Agent Steps
 * @param toolCalls the Tool Calls
 */
public record UserMemoryCounts(
        long conversations,
        long messages,
        long entities,
        long relationships,
        long aliases,
        long observations,
        long reflections,
        long reasoningTraces,
        long agentSteps,
        long toolCalls) {}
