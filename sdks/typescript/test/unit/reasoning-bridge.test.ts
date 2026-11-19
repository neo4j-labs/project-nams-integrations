/**
 * The TCK bridge protocol has no step search, no trace-message link, and none
 * of the trace, step and tool-call fields that only NAMS takes: the bridge
 * transport refuses each before any request rather than drop it.
 */

import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError } from "../../src/errors.js";

describe("reasoning on the bridge transport", () => {
  let fetch: MockInstance<typeof globalThis.fetch>;
  const client = () => new MemoryClient({ endpoint: "http://localhost:3001", transport: "bridge" });

  beforeEach(() => {
    fetch = vi.spyOn(globalThis, "fetch").mockImplementation(async () =>
      new Response(JSON.stringify({ id: "t1", session_id: "c1", task: "task", started_at: "2026-08-26T09:15:30Z" })),
    );
  });

  afterEach(() => fetch.mockRestore());

  it.each([
    ["searchSteps", "search_steps", (c: MemoryClient) => c.reasoning.searchSteps("hotels")],
    ["linkTraceToMessage", "link_trace_to_message", (c: MemoryClient) => c.reasoning.linkTraceToMessage("t1", "m1")],
  ])("%s is REST-only, and sends nothing", async (_, method, call) => {
    await expect(call(client())).rejects.toThrow(new NotSupportedError(`Method '${method}' is not supported by BridgeTransport: it is REST-only.`));
    expect(fetch).not.toHaveBeenCalled();
  });

  it.each([
    ["start_trace", "metadata", (c: MemoryClient) => c.reasoning.startTrace("c1", "task", { metadata: { channel: "web" } })],
    ["start_trace", "triggered_by_message_id", (c: MemoryClient) => c.reasoning.startTrace("c1", "task", { triggeredByMessageId: "m1" })],
    [
      "record_step",
      "trace_id",
      (c: MemoryClient) => c.reasoning.recordStep({ conversationId: "c1", traceId: "t1", reasoning: "r", actionTaken: "a" }),
    ],
    [
      "record_step",
      "metadata",
      (c: MemoryClient) =>
        c.reasoning.recordStep({ conversationId: "c1", reasoning: "r", actionTaken: "a", metadata: { model: "gpt-4o" } }),
    ],
    ["record_tool_call", "message_id", (c: MemoryClient) => c.reasoning.recordToolCall("s1", "search", {}, { messageId: "m1" })],
    [
      "record_tool_call",
      "touched_entity_ids",
      (c: MemoryClient) => c.reasoning.recordToolCall("s1", "search", {}, { touchedEntityIds: ["e1"] }),
    ],
    ["complete_trace", "error_kind", (c: MemoryClient) => c.reasoning.completeTrace("t1", { errorKind: "timeout" })],
    ["complete_trace", "metrics", (c: MemoryClient) => c.reasoning.completeTrace("t1", { metrics: { tokens: 1200 } })],
    ["complete_trace", "related_entity_ids", (c: MemoryClient) => c.reasoning.completeTrace("t1", { relatedEntityIds: ["e1"] })],
    ["get_similar_traces", "min_score", (c: MemoryClient) => c.reasoning.getSimilarTraces("task", { minScore: 0.5 })],
    ["get_similar_traces", "session_id", (c: MemoryClient) => c.reasoning.getSimilarTraces("task", { sessionId: "c1" })],
  ])("%s with %s, which the bridge protocol has no field for, sends nothing", async (method, param, call) => {
    await expect(call(client())).rejects.toThrow(
      new NotSupportedError(`Method '${method}' takes no '${param}' on BridgeTransport: it is REST-only.`),
    );
    expect(fetch).not.toHaveBeenCalled();
  });

  it("sends a call that sets none of them", async () => {
    await client().reasoning.startTrace("c1", "task");

    expect(fetch).toHaveBeenCalledOnce();
    expect(JSON.parse(fetch.mock.calls[0]![1]!.body as string)).toEqual({ session_id: "c1", task: "task" });
  });
});
