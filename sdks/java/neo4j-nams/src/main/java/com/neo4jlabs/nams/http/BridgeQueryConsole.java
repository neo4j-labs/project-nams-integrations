package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.query.CypherResult;
import com.neo4jlabs.nams.query.QueryConsole;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** The Cypher console over the TCK bridge protocol. */
final class BridgeQueryConsole implements QueryConsole {
    private final BridgeCalls bridge;

    BridgeQueryConsole(BridgeCalls bridge) {
        this.bridge = bridge;
    }

    /** The bridge protocol's cypher_query takes no offset; REST sends one only above 0, so only that is refused. */
    @Override
    public CompletableFuture<CypherResult> cypher(String cypher, Map<String, Object> params, int offset) {
        if (offset > 0) {
            return bridge.restOnlyPart("cypher", "offset");
        }
        return bridge.call(
                "cypher",
                "cypher_query",
                () -> new QueryRequest(cypher, params == null ? Map.of() : params),
                QueryResponse.class,
                response -> new CypherResult(
                        response.columns(),
                        RestCalls.nullToEmpty(response.rows()).stream()
                                .map(row -> QueryRows.row(row, response.columns()))
                                .toList(),
                        response.stats()));
    }

    private record QueryRequest(String cypher, Map<String, Object> params) {}

    private record QueryResponse(List<String> columns, List<Object> rows, Map<String, Object> stats) {}
}
