package com.neo4jlabs.nams.review;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A decision on the pending pair {@code sourceId} → {@code targetId}, as {@link ReviewPair} names it. A null
 * {@code sourceId}, {@code targetId} or {@code action} throws {@link NullPointerException}.
 *
 * @param sourceId the pair's source Entity
 * @param targetId the pair's target Entity
 * @param action what to do with the pair
 * @param mergeInto with {@link ReviewAction#MERGE_INTO}, the Entity to merge the source into, or null for the target
 * @param resolvedType with {@link ReviewAction#CONFIRM}, or {@link ReviewAction#MERGE_INTO} onto the target, the type
 *     that the merged Entity gets, the source's or the target's; or null to keep the target's
 * @param skipReason with {@link ReviewAction#SKIP}, why the pair was skipped, or null
 */
public record DecideReview(
        UUID sourceId, UUID targetId, ReviewAction action, UUID mergeInto, String resolvedType, String skipReason) {
    public DecideReview {
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(action, "action");
    }

    public Optional<UUID> getMergeInto() {
        return Optional.ofNullable(mergeInto);
    }

    public Optional<String> getResolvedType() {
        return Optional.ofNullable(resolvedType);
    }

    public Optional<String> getSkipReason() {
        return Optional.ofNullable(skipReason);
    }
}
