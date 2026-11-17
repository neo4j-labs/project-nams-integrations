package com.neo4jlabs.nams.query;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The result of a read-only Cypher query. Row and statistics values are the JSON values
 * the service sent; they can be null.
 *
 * @param columns the column names in order
 * @param rows an immutable list of rows, each an immutable map from column name to value
 * @param stats the query statistics; empty when the response has none
 */
public record CypherResult(List<String> columns, List<Map<String, Object>> rows, Map<String, Object> stats) {
    public CypherResult {
        columns = columns == null ? List.of() : List.copyOf(columns);
        rows = rows == null
                ? List.of()
                : rows.stream().map(CypherResult::immutable).toList();
        stats = stats == null ? Map.of() : immutable(stats);
    }

    private static Map<String, Object> immutable(Map<String, Object> values) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
}
