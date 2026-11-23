package com.neo4jlabs.nams.http;

/**
 * The confidence that an added relationship carries, checked before any request: the service refuses one above 1,
 * and JSON cannot carry NaN or an infinity.
 */
final class RelationshipConfidence {
    private RelationshipConfidence() {}

    static void requireAccepted(Double confidence) {
        if (confidence != null && !(Double.isFinite(confidence) && confidence <= 1)) {
            throw new IllegalArgumentException("confidence must be a finite number of at most 1");
        }
    }
}
