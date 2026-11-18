package com.neo4jlabs.nams.reasoning;

import java.time.Instant;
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
 * @param lastUsedAt when the tool was last called, or null on the bridge transport, whose protocol has no such field
 */
public record ToolStats(
        String name,
        long totalCalls,
        long successfulCalls,
        long failedCalls,
        double successRate,
        Double avgDurationMs,
        Instant lastUsedAt) {
    public Optional<Double> getAvgDurationMs() {
        return Optional.ofNullable(avgDurationMs);
    }

    public Optional<Instant> getLastUsedAt() {
        return Optional.ofNullable(lastUsedAt);
    }
}
