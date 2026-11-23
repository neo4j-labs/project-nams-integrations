package com.neo4jlabs.nams.review;

import java.util.Optional;

/**
 * Review queue listing input; an absent value is not sent, so the service chooses.
 *
 * @param status the part of the queue to read, or null for the service's default, the pending pairs
 * @param band the band of the pending queue to keep, or null for both; the service ignores it for decided and
 *     skipped pairs
 * @param limit the page size, 1 to 200, or null for the service's default of 50
 * @param offset the pairs to skip, or null for none
 */
public record ListReviews(ReviewListStatus status, ReviewBand band, Integer limit, Integer offset) {
    public Optional<ReviewListStatus> getStatus() {
        return Optional.ofNullable(status);
    }

    public Optional<ReviewBand> getBand() {
        return Optional.ofNullable(band);
    }

    public Optional<Integer> getLimit() {
        return Optional.ofNullable(limit);
    }

    public Optional<Integer> getOffset() {
        return Optional.ofNullable(offset);
    }
}
