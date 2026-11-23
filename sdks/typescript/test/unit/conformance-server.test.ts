/**
 * The conformance server speaks the TCK bridge protocol to the TCK and calls
 * the TypeScript client for each method. The client here runs on a recording
 * transport that stands in for the upstream reference bridge.
 */

import type { Server } from "node:http";
import type { AddressInfo } from "node:net";
import { afterEach, describe, expect, it } from "vitest";
import { createBridgeServer } from "../../conformance/bridge-server.js";
import { MemoryClient } from "../../src/client.js";
import type { Transport } from "../../src/transport/index.js";

interface UpstreamCall {
  method: string;
  params: Record<string, unknown>;
}

function upstream(replies: Record<string, unknown> = {}) {
  const calls: UpstreamCall[] = [];
  const transport: Transport = {
    async request<T>(method: string, params: Record<string, unknown>): Promise<T> {
      calls.push({ method, params });
      return replies[method] as T;
    },
    async connect() {},
    async close() {},
  };
  return { calls, client: new MemoryClient(transport) };
}

let server: Server | undefined;

afterEach(async () => {
  await new Promise<void>((resolve) => (server ? server.close(() => resolve()) : resolve()));
  server = undefined;
});

async function serve(client: MemoryClient): Promise<string> {
  const s = createBridgeServer(client);
  server = s;
  await new Promise<void>((resolve) => s.listen(0, "127.0.0.1", resolve));
  return `http://127.0.0.1:${(s.address() as AddressInfo).port}`;
}

async function call(base: string, method: string, body: Record<string, unknown> = {}) {
  return fetch(`${base}/${method}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
}

describe("conformance server results", () => {
  it("answers with snake_case keys and keeps the keys of metadata as written", async () => {
    const { client } = upstream({
      get_conversation: {
        id: "0b6f8a52-2f4e-4c8e-9d1a-2b8f0c1d2e3f",
        session_id: "session-a",
        messages: [
          {
            id: "5a0c1b2d-3e4f-4a5b-8c6d-7e8f9a0b1c2d",
            role: "user",
            content: "Hello",
            timestamp: "2026-11-09T10:00:00Z",
            metadata: { traceId: "t-1", source_app: "tck" },
          },
        ],
        created_at: "2026-11-09T10:00:00Z",
        updated_at: "2026-11-09T10:01:00Z",
      },
    });
    const base = await serve(client);

    const response = await call(base, "get_conversation", { session_id: "session-a" });

    expect(response.status).toBe(200);
    const body = (await response.json()) as Record<string, unknown>;
    expect(body).toMatchObject({
      session_id: "session-a",
      created_at: "2026-11-09T10:00:00Z",
      updated_at: "2026-11-09T10:01:00Z",
      messages: [{ timestamp: "2026-11-09T10:00:00Z", metadata: { traceId: "t-1", source_app: "tck" } }],
    });
    expect(body).not.toHaveProperty("sessionId");
    expect(body).not.toHaveProperty("createdAt");
  });

  it("keeps the keys of a trace's metrics as written", async () => {
    const { client } = upstream({
      get_trace_with_steps: {
        id: "trace-1",
        session_id: "session-a",
        task: "Find a hotel",
        metrics: { latencyMs: 820.5 },
        started_at: "2026-11-09T10:00:00Z",
      },
    });
    const base = await serve(client);

    const response = await call(base, "get_trace_with_steps", { trace_id: "trace-1" });

    expect(await response.json()).toMatchObject({ metrics: { latencyMs: 820.5 } });
  });
});

describe("conformance server lists", () => {
  it("answers list_conversations, list_entities, list_traces and get_related_entities with the bare list that the bridge protocol names", async () => {
    const { client } = upstream({
      list_conversations: [{ id: "c-1", session_id: "c-1", messages: [] }],
      list_entities: [{ id: "e-1", name: "Alice", type: "PERSON" }],
      list_traces: [{ id: "t-1", session_id: "s-1", task: "Find a hotel", steps: [] }],
      get_related_entities: [{ id: "e-2", name: "Acme", type: "ORGANIZATION" }],
    });
    const base = await serve(client);

    const conversations = await (await call(base, "list_conversations", { limit: 5 })).json();
    const entities = await (await call(base, "list_entities", { limit: 5 })).json();
    const traces = await (await call(base, "list_traces", { limit: 5 })).json();
    const related = await (await call(base, "get_related_entities", { entity_id: "e-1" })).json();

    expect(conversations).toMatchObject([{ id: "c-1" }]);
    expect(entities).toMatchObject([{ id: "e-1", name: "Alice" }]);
    expect(traces).toMatchObject([{ id: "t-1", session_id: "s-1", task: "Find a hotel" }]);
    expect(related).toMatchObject([{ id: "e-2", name: "Acme" }]);
  });
});

describe("conformance server arguments", () => {
  it("search_messages passes threshold through as the TCK sent it", async () => {
    const { calls, client } = upstream({ search_messages: [] });
    const base = await serve(client);

    await call(base, "search_messages", { query: "Python", threshold: 0 });
    await call(base, "search_messages", { query: "Python" });

    expect(calls.map((c) => c.params["threshold"])).toEqual([0, undefined]);
  });
});

describe("conformance server lifecycle", () => {
  it("clear_all_data asks the upstream to delete all data", async () => {
    const { calls, client } = upstream();
    const base = await serve(client);

    const response = await call(base, "clear_all_data");

    expect(response.status).toBe(204);
    expect(calls.map((c) => c.method)).toEqual(["clear_all_data"]);
  });
});
