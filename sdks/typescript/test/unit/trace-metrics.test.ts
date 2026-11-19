/**
 * Trace metrics hold numbers only: NAMS stores a map of numbers and answers
 * 400 to any other value, and JSON has no NaN or Infinity.
 */

import { describe, expect, it } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { ValidationError } from "../../src/errors.js";
import type { Transport } from "../../src/transport/index.js";

function recordingClient(): { client: MemoryClient; methods: string[] } {
  const methods: string[] = [];
  const transport: Transport = {
    async connect() {},
    async close() {},
    async request<T>(method: string): Promise<T> {
      methods.push(method);
      return { id: "t1", task: "task" } as T;
    },
  };
  return { client: new MemoryClient(transport), methods };
}

describe("completeTrace metrics", () => {
  it.each([
    ["a string", "fast"],
    ["a boolean", true],
    ["null", null],
    ["NaN", Number.NaN],
    ["Infinity", Number.POSITIVE_INFINITY],
  ])("refuses %s before any request", async (_, value) => {
    const { client, methods } = recordingClient();
    const metrics = { latency_ms: 820.5, tokens: value } as unknown as Record<string, number>;

    await expect(client.reasoning.completeTrace("t1", { metrics })).rejects.toThrow(
      new ValidationError('completeTrace: metric "tokens" must be a finite number'),
    );
    expect(methods).toEqual([]);
  });

  it("sends finite numbers", async () => {
    const { client, methods } = recordingClient();

    await client.reasoning.completeTrace("t1", { metrics: { latency_ms: 820.5, tokens: 1200 } });

    expect(methods).toEqual(["complete_trace"]);
  });
});
