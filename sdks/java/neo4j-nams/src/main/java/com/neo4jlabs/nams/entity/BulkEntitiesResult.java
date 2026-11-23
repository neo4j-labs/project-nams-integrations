package com.neo4jlabs.nams.entity;

import java.util.List;

/**
 * What the hosted service did with the Entities of one {@link LongTermMemory#bulkAddEntities(List)} call.
 *
 * @param created the Entities it created
 * @param merged the Entities it merged into an existing one
 * @param reviewPending the Entities it created and queued for review against a possible duplicate
 * @param failed the Entities it did not write
 * @param results an immutable list of one outcome per Entity sent, in the order sent
 */
public record BulkEntitiesResult(
        int created, int merged, int reviewPending, int failed, List<BulkEntityOutcome> results) {
    public BulkEntitiesResult {
        results = results == null ? List.of() : List.copyOf(results);
    }
}
