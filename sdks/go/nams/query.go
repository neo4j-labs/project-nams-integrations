package nams

import "context"

// QueryConsole exposes the read-only Cypher query endpoint of the hosted
// service.
type QueryConsole struct {
	transport Transport
}

// CypherInput is the input to QueryConsole.Cypher.
type CypherInput struct {
	Cypher string         `json:"cypher"`
	Params map[string]any `json:"params,omitempty"`
	// Offset is the first row of the page; 0 reads the first page. REST only:
	// with an offset, the bridge transport fails with a *NotSupportedError
	// before any request.
	Offset int `json:"offset,omitempty"`
}

// Cypher executes a read-only Cypher query against the hosted service. NAMS
// returns one page of up to 1000 rows from in.Offset, and re-runs the
// statement for each page, so add ORDER BY for a stable order. Read the next
// page from NextOffset while HasMore is true.
func (q *QueryConsole) Cypher(ctx context.Context, in CypherInput) (*CypherResult, error) {
	params := map[string]any{
		"cypher": in.Cypher,
		"params": in.Params,
	}
	if in.Params == nil {
		params["params"] = map[string]any{}
	}
	if in.Offset > 0 {
		params["offset"] = in.Offset
	}
	var result CypherResult
	if err := q.transport.Call(ctx, "cypher_query", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}
