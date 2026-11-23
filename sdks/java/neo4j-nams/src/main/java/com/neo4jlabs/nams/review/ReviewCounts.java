package com.neo4jlabs.nams.review;

/**
 * The counts of the review queue's pairs.
 *
 * @param pending the pairs in the pending queue
 * @param confirmed the confirmed and redirected pairs
 * @param rejected the rejected pairs
 * @param skipped the skipped pairs
 * @param pendingTypeConflict the pending pairs whose two Entities have different types
 * @param pendingSimilarity the pending pairs whose two Entities have the same type
 */
public record ReviewCounts(
        int pending, int confirmed, int rejected, int skipped, int pendingTypeConflict, int pendingSimilarity) {}
