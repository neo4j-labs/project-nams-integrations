package com.neo4jlabs.nams.http;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads a Cypher result row: the hosted service sends a map, and the TCK protocol a list in column order. */
final class QueryRows {
    private QueryRows() {}

    static Map<String, Object> row(Object row, List<String> columns) {
        if (row instanceof Map<?, ?> map) {
            var result = new LinkedHashMap<String, Object>();
            map.forEach((key, value) -> result.put((String) key, value));
            return result;
        }
        if (row instanceof List<?> values && columns != null && values.size() == columns.size()) {
            var result = new LinkedHashMap<String, Object>();
            for (var i = 0; i < values.size(); i++) {
                result.put(columns.get(i), values.get(i));
            }
            return result;
        }
        throw new IllegalArgumentException("a row must be an object or a list with one value per column");
    }
}
