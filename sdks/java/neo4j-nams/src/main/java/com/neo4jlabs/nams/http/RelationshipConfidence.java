package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.entity.NewRelationship;
import java.util.List;

/**
 * The confidence that an added relationship carries, checked before any request: the service refuses one of 0 or
 * below or above 1, and JSON cannot carry NaN or an infinity, which fall outside that range too.
 */
final class RelationshipConfidence {
    private RelationshipConfidence() {}

    static void requireAccepted(Double confidence) {
        if (confidence != null && !(confidence > 0 && confidence <= 1)) {
            throw new IllegalArgumentException("confidence must be above 0 and at most 1");
        }
    }

    static void requireEachAccepted(List<NewRelationship> relationships) {
        relationships.forEach(relationship -> requireAccepted(relationship.confidence()));
    }
}
