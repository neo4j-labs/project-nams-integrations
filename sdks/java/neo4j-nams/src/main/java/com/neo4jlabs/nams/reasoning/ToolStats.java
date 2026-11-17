package com.neo4jlabs.nams.reasoning;

import java.util.Optional;

/**
 * Usage statistics of one tool.
 *
 * @param name the tool
 * @param totalCalls the number of calls
 * @param successfulCalls the number of successful calls
 * @param failedCalls the number of failed calls
 * @param successRate the share of successful calls, from 0 to 1
 * @param avgDurationMs the mean call duration in milliseconds, or null when no call reported one
 */
public record ToolStats(
        String name,
        long totalCalls,
        long successfulCalls,
        long failedCalls,
        double successRate,
        Double avgDurationMs) {
    public Optional<Double> getAvgDurationMs() {
        return Optional.ofNullable(avgDurationMs);
    }
}
