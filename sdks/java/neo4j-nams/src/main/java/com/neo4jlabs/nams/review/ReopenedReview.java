package com.neo4jlabs.nams.review;

import java.util.UUID;

/**
 * The result of {@link ReviewsClient#reopen(UUID, UUID)}.
 *
 * @param status {@code pending}: the pair is pending again, or already was
 * @param sourceId the pair's source Entity
 * @param targetId the pair's target Entity
 * @param reversedMerge whether the pair was confirmed or redirected, and the service reversed its merge
 */
public record ReopenedReview(String status, UUID sourceId, UUID targetId, boolean reversedMerge) {}
