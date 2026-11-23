package com.neo4jlabs.nams.review;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Two Entities that the resolver proposed as one: the source, merged into the target on a confirm.
 *
 * @param pairId the first 8 bytes of sha256 of {@code <sourceId>→<targetId>}, in hex
 * @param sourceId the source Entity
 * @param sourceName the source's name
 * @param sourceType the source's type
 * @param targetId the target Entity
 * @param targetName the target's name
 * @param targetType the target's type
 * @param confidence the resolver's match score, between 0 and 1
 * @param method how the resolver matched the two Entities
 * @param evidence why the resolver matched them, or for a skipped pair the reason given with the skip; or null
 * @param createdAt when the resolver proposed the pair, or null when the service sent none
 * @param status {@code pending}, {@code confirmed} (the source was merged into the target), {@code redirected} (it
 *     was merged into {@code mergedInto}, another Entity), {@code rejected} or {@code skipped}; or null
 * @param reviewedAt when the pair was decided or skipped, or null for a pending pair
 * @param reviewedBy who decided or skipped the pair, or null for a pending pair
 * @param mergedInto the Entity that the source was merged into, on a confirmed or redirected pair, otherwise null
 * @param relatedPairs how many other pending pairs include the source or the target; 0 for a decided or skipped pair
 * @param mergeRelCount how many relationships of the source a confirm moves onto the target; 0 for a decided or
 *     skipped pair
 */
public record ReviewPair(
        String pairId,
        UUID sourceId,
        String sourceName,
        String sourceType,
        UUID targetId,
        String targetName,
        String targetType,
        double confidence,
        String method,
        String evidence,
        Instant createdAt,
        String status,
        Instant reviewedAt,
        String reviewedBy,
        UUID mergedInto,
        int relatedPairs,
        int mergeRelCount) {
    public Optional<String> getEvidence() {
        return Optional.ofNullable(evidence);
    }

    public Optional<String> getStatus() {
        return Optional.ofNullable(status);
    }

    public Optional<Instant> getReviewedAt() {
        return Optional.ofNullable(reviewedAt);
    }

    public Optional<String> getReviewedBy() {
        return Optional.ofNullable(reviewedBy);
    }

    public Optional<UUID> getMergedInto() {
        return Optional.ofNullable(mergedInto);
    }
}
