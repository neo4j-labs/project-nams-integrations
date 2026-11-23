package com.neo4jlabs.nams.review;

import java.util.List;

/**
 * One page of {@link ReviewsClient#list(ListReviews)}.
 *
 * @param pairs an immutable list of the pairs: pending pairs highest confidence first, or grouped by conflicting type
 *     pair for {@link ReviewBand#TYPE_CONFLICT}; decided and skipped pairs newest decision first
 * @param truncated whether the service returned as many pairs as the limit (50 when none is given), so another page
 *     may follow; a decision takes a pair out of the pending queue, which moves the pairs after it forward
 */
public record ReviewPage(List<ReviewPair> pairs, boolean truncated) {
    public ReviewPage {
        pairs = pairs == null ? List.of() : List.copyOf(pairs);
    }
}
