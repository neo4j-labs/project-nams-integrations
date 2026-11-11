package com.neo4jlabs.nams.query;

import com.neo4jlabs.nams.MemoryClient;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The read-only Cypher console of the memory graph. Obtained from
 * {@link MemoryClient#query()}; the hosted service rejects a write.
 */
public interface QueryConsole {
    /**
     * Runs a read-only Cypher query without parameters.
     * Delegates to {@link #cypher(String, Map)}.
     *
     * @param cypher the query
     * @return a future containing the first page of the result
     */
    default CompletableFuture<CypherResult> cypher(String cypher) {
        return cypher(cypher, Map.of());
    }

    /**
     * Runs a read-only Cypher query. Parameter names are sent as given. The hosted
     * service returns at most 1000 rows; the client reads only that first page.
     *
     * @param cypher the query
     * @param params the query parameters
     * @return a future containing the first page of the result
     */
    CompletableFuture<CypherResult> cypher(String cypher, Map<String, Object> params);
}
