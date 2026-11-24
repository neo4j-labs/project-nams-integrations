/**
 * JSON has no NaN or Infinity. The range that NAMS takes is checked against
 * the pinned spec in the contract tests.
 */

import { describe, expect, it } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { ValidationError } from "../../src/errors.js";
import type { Transport } from "../../src/transport/index.js";

function recordingClient(): { client: MemoryClient; sent: Record<string, unknown>[] } {
  const sent: Record<string, unknown>[] = [];
  const transport: Transport = {
    async connect() {},
    async close() {},
    async request<T>(_method: string, params?: Record<string, unknown>): Promise<T> {
      sent.push(params ?? {});
      return { id: "r1", source_id: "e-1", target_id: "e-2", relationship_type: "WORKS_AT" } as T;
    },
  };
  return { client: new MemoryClient(transport), sent };
}

const NOT_FINITE = [
  ["NaN", Number.NaN],
  ["Infinity", Number.POSITIVE_INFINITY],
  ["-Infinity", Number.NEGATIVE_INFINITY],
] as const;

describe("relationship confidence", () => {
  it.each(NOT_FINITE)("addRelationship refuses a confidence %s before any request", async (_, confidence) => {
    const { client, sent } = recordingClient();

    await expect(client.longTerm.addRelationship("e-1", "e-2", "WORKS_AT", { confidence })).rejects.toThrow(
      new ValidationError("addRelationship: confidence must be above 0 and at most 1"),
    );
    expect(sent).toEqual([]);
  });

  it.each(NOT_FINITE)("bulkAddRelationships refuses an item with a confidence %s before any request", async (_, confidence) => {
    const { client, sent } = recordingClient();

    await expect(
      client.longTerm.bulkAddRelationships([{ sourceId: "e-1", targetId: "e-2", relationshipType: "WORKS_AT", confidence }]),
    ).rejects.toThrow(new ValidationError("bulkAddRelationships: confidence must be above 0 and at most 1"));
    expect(sent).toEqual([]);
  });
});
