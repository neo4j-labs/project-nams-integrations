package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.query.CypherResult;
import com.neo4jlabs.nams.query.QueryConsole;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** The Cypher console over the hosted REST API. */
final class RestQueryConsole implements QueryConsole {
    private final RestCalls rest;

    RestQueryConsole(RestCalls rest) {
        this.rest = rest;
    }

    @Override
    public CompletableFuture<CypherResult> cypher(String cypher, Map<String, Object> params) {
        return rest.post(
                "cypher",
                "/query",
                Map.of(),
                new QueryRequest(cypher, params == null ? Map.of() : params),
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
