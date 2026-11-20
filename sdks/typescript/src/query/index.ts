/**
 * Cypher query console — read-only access to the underlying graph.
 *
 * Hosted service only: write operations are rejected with HTTP 400.
 */

import type { Transport } from "../transport/index.js";
import type { CypherResult } from "../types.js";

interface WireCypherResult {
  columns?: string[];
  rows?: unknown[][];
  stats?: Record<string, unknown>;
  offset?: number;
  has_more?: boolean;
  next_offset?: number;
}

export class QueryConsole {
  constructor(private readonly transport: Transport) {}

  /**
   * Execute a read-only Cypher query. NAMS returns one page of up to 1000
   * rows from `offset` (default 0), and re-runs the statement for each page,
   * so add `ORDER BY` for a stable order. Read the next page from
   * `nextOffset` while `hasMore` is true. The offset is REST only: the
   * bridge transport refuses it with `NotSupportedError`.
   *
   * @example
   * const r = await client.query.cypher({
   *   cypher: "MATCH (e:Entity) RETURN e.name AS name LIMIT $n",
   *   params: { n: 10 },
   * });
   */
  async cypher(input: {
    cypher: string;
    params?: Record<string, unknown>;
    offset?: number;
  }): Promise<CypherResult> {
    const wire = await this.transport.request<WireCypherResult>("cypher_query", {
      cypher: input.cypher,
      params: input.params ?? {},
      offset: input.offset,
    });
    return {
      columns: wire.columns ?? [],
      rows: wire.rows ?? [],
      stats: wire.stats,
      offset: wire.offset,
      hasMore: wire.has_more,
      nextOffset: wire.next_offset,
    };
  }
}
