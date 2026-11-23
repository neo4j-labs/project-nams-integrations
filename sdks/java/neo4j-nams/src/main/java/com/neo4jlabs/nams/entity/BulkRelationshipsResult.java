package com.neo4jlabs.nams.entity;

import java.util.List;

/**
 * What the hosted service did with the relationships of one {@link LongTermMemory#bulkAddRelationships(List)} call.
 *
 * @param created the relationships it created
 * @param reasserted the relationships that already existed, and that it asserted again
 * @param failed the relationships it did not write
 * @param results an immutable list of one outcome per relationship sent, in the order sent
 */
public record BulkRelationshipsResult(int created, int reasserted, int failed, List<BulkRelationshipOutcome> results) {
    public BulkRelationshipsResult {
        results = results == null ? List.of() : List.copyOf(results);
    }
}
