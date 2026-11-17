package com.neo4jlabs.nams.query;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The result of a read-only Cypher query. Row and statistics values are the JSON values
 * the service sent; they can be null.
 *
 * @param columns the column names in order
 * @param rows an immutable list of rows, each an immutable map from column name to value
 * @param stats the query statistics; empty when the response has none
 * @param offset the offset of this page's first row
 * @param hasMore whether rows exist past this page
 * @param nextOffset the offset of the next page, or null when there is none or it is past
 *        the deepest row that the service serves (10,000)
 */
public record CypherResult(
        List<String> columns,
        List<Map<String, Object>> rows,
        Map<String, Object> stats,
        int offset,
        boolean hasMore,
        Integer nextOffset) {
    public CypherResult {
        columns = columns == null ? List.of() : List.copyOf(columns);
        rows = rows == null
                ? List.of()
                : rows.stream().map(CypherResult::immutable).toList();
        stats = stats == null ? Map.of() : immutable(stats);
    }

    public CypherResult(List<String> columns, List<Map<String, Object>> rows, Map<String, Object> stats) {
        this(columns, rows, stats, 0, false, null);
    }

    public Optional<Integer> getNextOffset() {
        return Optional.ofNullable(nextOffset);
    }

    private static Map<String, Object> immutable(Map<String, Object> values) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
}
