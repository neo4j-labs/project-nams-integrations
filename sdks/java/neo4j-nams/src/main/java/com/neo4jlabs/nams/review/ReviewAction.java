package com.neo4jlabs.nams.review;

/**
 * What {@link ReviewsClient#decide(DecideReview)} does with a pair: {@link #CONFIRM} merges the source into the
 * target, {@link #MERGE_INTO} merges it into another Entity instead, {@link #REJECT} records that the two differ, and
 * {@link #SKIP} takes the pair out of the queue without a decision.
 */
public enum ReviewAction {
    CONFIRM("confirm"),
    REJECT("reject"),
    MERGE_INTO("merge_into"),
    SKIP("skip");

    private final String wireValue;

    ReviewAction(String wireValue) {
        this.wireValue = wireValue;
    }

    /**
     * Returns the name that the service uses.
     *
     * @return {@code confirm}, {@code reject}, {@code merge_into} or {@code skip}
     */
    public String wireValue() {
        return wireValue;
    }
}
