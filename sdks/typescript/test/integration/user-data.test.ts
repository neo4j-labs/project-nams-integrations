/**
 * User data crosses the REST transport with its keys as written, in both
 * directions: metadata, Cypher params and rows, tool-call arguments and
 * result, which REST sends as their JSON text, and graph node properties.
 */

import { afterAll, afterEach, beforeAll, describe, expect, it } from "vitest";
import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { MemoryClient } from "../../src/client.js";

const ENDPOINT = "https://memory.test/v1";
const CONV = "c1";

const server = setupServer();

beforeAll(() => server.listen({ onUnhandledRequest: "error" }));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

const METADATA = { source_app: "web", traceId: "t-1", nested: { inner_key: { deepKey: "v" } } };

async function withClient<T>(call: (client: MemoryClient) => Promise<T>): Promise<T> {
  const client = new MemoryClient({ endpoint: ENDPOINT, apiKey: "nams_test_key" });
  try {
    return await call(client);
  } finally {
    await client.close();
  }
}

describe("metadata", () => {
  it("is sent and read back as written on a message", async () => {
    let sent: { metadata?: unknown } = {};
    server.use(
      http.post(`${ENDPOINT}/conversations/${CONV}/messages`, async ({ request }) => {
        sent = (await request.json()) as { metadata?: unknown };
        return HttpResponse.json({ id: "m1", conversationId: CONV, role: "user", content: "x", metadata: METADATA }, { status: 201 });
      }),
    );

    const message = await withClient((c) => c.shortTerm.addMessage(CONV, "user", "x", { metadata: METADATA }));

    expect(sent.metadata).toEqual(METADATA);
    expect(message.metadata).toEqual(METADATA);
  });

  it("is sent and read back as written on a conversation", async () => {
    let sent: { metadata?: unknown } = {};
    server.use(
      http.post(`${ENDPOINT}/conversations`, async ({ request }) => {
        sent = (await request.json()) as { metadata?: unknown };
        return HttpResponse.json({ id: CONV, userId: "alice", workspaceId: "ws", metadata: METADATA }, { status: 201 });
      }),
      http.get(`${ENDPOINT}/conversations`, () =>
        HttpResponse.json({ conversations: [{ id: CONV, userId: "alice", metadata: METADATA }] }),
      ),
    );

    const created = await withClient((c) => c.shortTerm.createConversation({ userId: "alice", metadata: METADATA }));
    const listed = await withClient((c) => c.shortTerm.listConversations());

    expect(sent.metadata).toEqual(METADATA);
    expect(created.metadata).toEqual(METADATA);
    expect(listed[0]!.metadata).toEqual(METADATA);
  });

  it("is sent as written in a bulk add", async () => {
    let sent: { messages?: { metadata?: unknown }[] } = {};
    server.use(
      http.post(`${ENDPOINT}/conversations/${CONV}/messages/bulk`, async ({ request }) => {
        sent = (await request.json()) as typeof sent;
        return HttpResponse.json({ messages: [{ id: "m1", role: "user", content: "x", metadata: METADATA }] }, { status: 201 });
      }),
    );

    const messages = await withClient((c) =>
      c.shortTerm.bulkAddMessages(CONV, [{ role: "user", content: "x", metadata: METADATA }]),
    );

    expect(sent.messages![0]!.metadata).toEqual(METADATA);
    expect(messages[0]!.metadata).toEqual(METADATA);
  });
});

describe("Cypher", () => {
  it("sends params and reads rows with their keys as written", async () => {
    let sent: { params?: unknown } = {};
    server.use(
      http.post(`${ENDPOINT}/query`, async ({ request }) => {
        sent = (await request.json()) as { params?: unknown };
        return HttpResponse.json({
          columns: ["entityName", "entity_type"],
          rows: [{ entityName: "Alice", entity_type: "PERSON" }],
          stats: {},
        });
      }),
    );

    const result = await withClient((c) =>
      c.query.cypher({ cypher: "MATCH (e {userId: $user_id}) RETURN e.name AS entityName", params: { user_id: "alice", nested: { inner_key: 1 } } }),
    );

    expect(sent.params).toEqual({ user_id: "alice", nested: { inner_key: 1 } });
    expect(result.columns).toEqual(["entityName", "entity_type"]);
    expect(result.rows).toEqual([{ entityName: "Alice", entity_type: "PERSON" }]);
  });
});

describe("tool calls", () => {
  it("sends the arguments and result as their JSON text", async () => {
    let sent: { arguments?: unknown; input?: unknown; result?: unknown; output?: unknown } = {};
    server.use(
      http.post(`${ENDPOINT}/reasoning/tool-calls`, async ({ request }) => {
        sent = (await request.json()) as typeof sent;
        return HttpResponse.json({ id: "t1", stepId: "s1", toolName: "search", status: "success" }, { status: 201 });
      }),
    );

    await withClient((c) =>
      c.reasoning.recordToolCall("s1", "search", { city_name: "Zermatt", maxResults: 3, filter: "stars>=4" }, {
        result: { hotel_count: 3 },
      }),
    );

    expect(sent).toMatchObject({
      input: '{"city_name":"Zermatt","maxResults":3,"filter":"stars>=4"}',
      output: '{"hotel_count":3}',
    });
    expect(sent).not.toHaveProperty("arguments");
    expect(sent).not.toHaveProperty("result");
  });
});

describe("properties", () => {
  it("are read back as written on graph nodes", async () => {
    const properties = { since_year: 2024, firstMet: "Bern" };
    server.use(
      http.post(`${ENDPOINT}/graph/expand`, () =>
        HttpResponse.json({ nodes: [{ id: "e1", labels: ["Entity"], properties }], edges: [] }),
      ),
    );

    const graph = await withClient((c) => c.longTerm.expandGraph("e1"));

    expect(graph.nodes[0]!.properties).toEqual(properties);
  });
});
