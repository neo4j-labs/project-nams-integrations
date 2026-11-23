/**
 * NAMS answers 400 to a relationship confidence above 1, and stores 1 for one
 * of 0 or below; JSON has no NaN or Infinity.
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

describe("addRelationship confidence", () => {
  it.each([
    ["above 1", 1.5],
    ["NaN", Number.NaN],
    ["Infinity", Number.POSITIVE_INFINITY],
    ["-Infinity", Number.NEGATIVE_INFINITY],
  ])("refuses a confidence %s before any request", async (_, confidence) => {
    const { client, sent } = recordingClient();

    await expect(client.longTerm.addRelationship("e-1", "e-2", "WORKS_AT", { confidence })).rejects.toThrow(
      new ValidationError("addRelationship: confidence must be a finite number of at most 1"),
    );
    expect(sent).toEqual([]);
  });

  it("sends 1, and 0 or below, which NAMS stores as 1", async () => {
    const { client, sent } = recordingClient();

    for (const confidence of [1, 0, -0.5]) {
      await client.longTerm.addRelationship("e-1", "e-2", "WORKS_AT", { confidence });
    }

    expect(sent.map((p) => p.confidence)).toEqual([1, 0, -0.5]);
  });
});
