package com.neo4jlabs.nams.review;

/**
 * The part of the queue that {@link ReviewsClient#list(ListReviews)} reads: the pending pairs; the confirmed,
 * redirected and rejected ones; or those that a reviewer skipped.
 */
public enum ReviewListStatus {
    PENDING("pending"),
    DECIDED("decided"),
    SKIPPED("skipped");

    private final String wireValue;

    ReviewListStatus(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code pending}, {@code decided} or {@code skipped}
     */
    public String wireValue() {
        return wireValue;
    }
}
