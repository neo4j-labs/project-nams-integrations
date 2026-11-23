package com.neo4jlabs.nams.review;

import java.util.List;

/**
 * The result of {@link ReviewsClient#getStats()}.
 *
 * @param counts the counts of the queue's pairs
 * @param topTypeConflicts an immutable list of the five most frequent conflicting type pairs of the pending queue,
 *     most frequent first
 * @param confidenceDistribution an immutable list of the pending pairs at the thresholds 0.99, 0.95, 0.9, 0.85, 0.8,
 *     0.7 and 0.5; empty when no pair is pending
 */
public record ReviewStats(
        ReviewCounts counts,
        List<ReviewTypeConflict> topTypeConflicts,
        List<ReviewConfidenceBucket> confidenceDistribution) {
    public ReviewStats {
        counts = counts == null ? new ReviewCounts(0, 0, 0, 0, 0, 0) : counts;
        topTypeConflicts = topTypeConflicts == null ? List.of() : List.copyOf(topTypeConflicts);
        confidenceDistribution = confidenceDistribution == null ? List.of() : List.copyOf(confidenceDistribution);
    }
}
