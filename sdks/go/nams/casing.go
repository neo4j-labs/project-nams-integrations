package nams

import (
	"strings"
	"unicode"
)

// snakeKey converts camelCase / PascalCase to snake_case.
func snakeKey(s string) string {
	var b strings.Builder
	for i, r := range s {
		if i > 0 && unicode.IsUpper(r) {
			b.WriteByte('_')
		}
		b.WriteRune(unicode.ToLower(r))
	}
	return b.String()
}

// camelKey converts snake_case to camelCase.
func camelKey(s string) string {
	var b strings.Builder
	upper := false
	for _, r := range s {
		if r == '_' {
			upper = true
			continue
		}
		if upper {
			b.WriteRune(unicode.ToUpper(r))
			upper = false
		} else {
			b.WriteRune(r)
		}
	}
	return b.String()
}

// userDataKeys are the keys whose value is the caller's own data, with keys
// that NAMS uses as written: metadata, entity and relationship properties,
// Cypher params and result rows, tool-call payloads and trace metrics. The
// value passes through unchanged, nested keys included.
var userDataKeys = map[string]bool{
	"metadata":   true,
	"properties": true,
	"params":     true,
	"rows":       true,
	"input":      true,
	"output":     true,
	"arguments":  true,
	"result":     true,
	"metrics":    true,
}

// snakeToCamel walks any value, rewriting map keys from snake_case to
// camelCase, except below a user-data key.
func snakeToCamel(value interface{}) interface{} {
	return convertKeys(value, camelKey)
}

// camelToSnake walks any value, rewriting map keys from camelCase to
// snake_case, except below a user-data key.
func camelToSnake(value interface{}) interface{} {
	return convertKeys(value, snakeKey)
}

func convertKeys(value interface{}, convertKey func(string) string) interface{} {
	switch v := value.(type) {
	case map[string]interface{}:
		out := make(map[string]interface{}, len(v))
		for k, val := range v {
			if userDataKeys[k] {
				out[convertKey(k)] = val
			} else {
				out[convertKey(k)] = convertKeys(val, convertKey)
			}
		}
		return out
	case []interface{}:
		out := make([]interface{}, len(v))
		for i, val := range v {
			out[i] = convertKeys(val, convertKey)
		}
		return out
	default:
		return v
	}
}
