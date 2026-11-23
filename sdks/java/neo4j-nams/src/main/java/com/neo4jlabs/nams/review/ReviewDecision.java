package com.neo4jlabs.nams.review;

import java.util.Optional;
import java.util.UUID;

/**
 * The result of {@link ReviewsClient#decide(DecideReview)}.
 *
 * @param status {@code confirmed}, {@code redirected}, {@code rejected} or {@code skipped}
 * @param sourceId the pair's source Entity
 * @param targetId the pair's target Entity
 * @param mergedInto the Entity that the source was merged into when the pair was confirmed or redirected, otherwise
 *     null
 * @param resolvedType the type sent with the decision, empty when none was, when the pair was confirmed or
 *     redirected; otherwise null
 * @param reviewedBy who decided the pair, or null
 */
public record ReviewDecision(
        String status, UUID sourceId, UUID targetId, UUID mergedInto, String resolvedType, String reviewedBy) {
    public Optional<UUID> getMergedInto() {
        return Optional.ofNullable(mergedInto);
    }

    public Optional<String> getResolvedType() {
        return Optional.ofNullable(resolvedType);
    }

    public Optional<String> getReviewedBy() {
        return Optional.ofNullable(reviewedBy);
    }
}
