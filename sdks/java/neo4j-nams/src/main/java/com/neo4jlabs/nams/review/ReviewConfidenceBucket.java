package com.neo4jlabs.nams.review;

/**
 * The pending pairs whose confidence is at least a threshold.
 *
 * @param threshold the threshold
 * @param atOrAbove the pending pairs whose confidence is at least {@code threshold}
 */
public record ReviewConfidenceBucket(double threshold, int atOrAbove) {}
