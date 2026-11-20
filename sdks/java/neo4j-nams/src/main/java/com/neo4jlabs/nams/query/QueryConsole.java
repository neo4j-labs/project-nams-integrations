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
     * Runs a read-only Cypher query and reads its first page.
     * Delegates to {@link #cypher(String, Map, int)}.
     *
     * @param cypher the query
     * @param params the query parameters
     * @return a future containing the first page of the result
     */
    default CompletableFuture<CypherResult> cypher(String cypher, Map<String, Object> params) {
        return cypher(cypher, params, 0);
    }

    /**
     * Runs a read-only Cypher query. Parameter names are sent as given. The hosted
     * service returns one page of at most 1000 rows from {@code offset}, and runs the
     * statement again for each page, so add {@code ORDER BY} for a stable order. Read
     * the next page from {@link CypherResult#nextOffset()} while
     * {@link CypherResult#hasMore()} is true. An offset above 0 is REST only: on the bridge it fails the future with
     * {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
     *
     * @param cypher the query
     * @param params the query parameters
     * @param offset the offset of the first row, 0 for the first page
     * @return a future containing the page of the result
     */
    CompletableFuture<CypherResult> cypher(String cypher, Map<String, Object> params, int offset);
}
