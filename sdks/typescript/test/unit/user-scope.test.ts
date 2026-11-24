import { afterEach, describe, expect, it, vi } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError, ValidationError } from "../../src/errors.js";

afterEach(() => vi.unstubAllGlobals());

const ENT = "3f2b8c1e-5d4a-4e7b-9c6f-000000000011";

type Call = (client: MemoryClient, userId: string) => Promise<unknown>;

const scopedCalls: [string, Call][] = [
  ["shortTerm.listConversations", (c, userId) => c.shortTerm.listConversations({ userId })],
  ["shortTerm.searchMessages", (c, userId) => c.shortTerm.searchMessages("hotels", { userId })],
  ["longTerm.addEntity", (c, userId) => c.longTerm.addEntity("Alice", "PERSON", { userId })],
  ["longTerm.searchEntities", (c, userId) => c.longTerm.searchEntities("Alice", { userId })],
  ["longTerm.listEntities", (c, userId) => c.longTerm.listEntities({ userId })],
  ["longTerm.getEntity", (c, userId) => c.longTerm.getEntity(ENT, { userId })],
  ["longTerm.getEntityHistory", (c, userId) => c.longTerm.getEntityHistory(ENT, { userId })],
  ["longTerm.getEntityGraph", (c, userId) => c.longTerm.getEntityGraph({ userId })],
  ["longTerm.countEntities", (c, userId) => c.longTerm.countEntities({ userId })],
  ["longTerm.getEntityByName", (c, userId) => c.longTerm.getEntityByName("Alice", { userId })],
  ["longTerm.getRelatedEntities", (c, userId) => c.longTerm.getRelatedEntities(ENT, { userId })],
  ["longTerm.addRelationship", (c, userId) => c.longTerm.addRelationship(ENT, ENT, "KNOWS", { userId })],
  ["longTerm.expandGraph", (c, userId) => c.longTerm.expandGraph(ENT, [], { userId })],
  ["longTerm.bulkAddEntities", (c, userId) => c.longTerm.bulkAddEntities([{ name: "Alice", type: "PERSON", userId }])],
  [
    "longTerm.bulkAddRelationships",
    (c, userId) => c.longTerm.bulkAddRelationships([{ sourceId: ENT, targetId: ENT, relationshipType: "KNOWS", userId }]),
  ],
  ["reasoning.getSimilarTraces", (c, userId) => c.reasoning.getSimilarTraces("Find a hotel", { userId })],
  ["reasoning.listTraces", (c, userId) => c.reasoning.listTraces({ userId })],
  ["reasoning.searchSteps", (c, userId) => c.reasoning.searchSteps("hotels", { userId })],
  ["deleteUserMemory", (c, userId) => c.deleteUserMemory(userId)],
];

function stubFetch() {
  const fetch = vi.fn(async (_url: string, _init?: RequestInit) => new Response("{}", { status: 200 }));
  vi.stubGlobal("fetch", fetch);
  return fetch;
}

describe("a user on the bridge transport", () => {
  it.each(scopedCalls)("%s fails with NotSupportedError, before any request", async (_, call) => {
    const fetch = stubFetch();
    const client = new MemoryClient({ endpoint: "http://bridge.test", transport: "bridge" });

    await expect(call(client, "alice")).rejects.toBeInstanceOf(NotSupportedError);
    expect(fetch).not.toHaveBeenCalled();
  });

  it("goes to create_conversation, whose bridge method takes it", async () => {
    const fetch = vi.fn(
      async (_url: string, _init?: RequestInit) =>
        new Response(JSON.stringify({ id: "c-1", user_id: "alice" }), { status: 200 }),
    );
    vi.stubGlobal("fetch", fetch);
    const client = new MemoryClient({ endpoint: "http://bridge.test", transport: "bridge" });

    await client.shortTerm.createConversation({ userId: "alice" });

    expect(JSON.parse(String(fetch.mock.calls[0]![1]?.body))).toEqual({ user_id: "alice" });
  });
});

describe("a blank userId", () => {
  it.each([
    ["", "http://bridge.test"],
    ["", "https://memory.test/v1"],
    [" \t", "http://bridge.test"],
    [" \t", "https://memory.test/v1"],
  ])("%j is refused before any request (%s)", async (userId, endpoint) => {
    for (const [method, call] of scopedCalls) {
      const fetch = stubFetch();
      const client = new MemoryClient({ endpoint, apiKey: "nams_test" });

      await expect(call(client, userId), method).rejects.toBeInstanceOf(ValidationError);
      expect(fetch, method).not.toHaveBeenCalled();
    }
  });
});

describe("MemoryClient.deleteUserMemory", () => {
  const reply = (status: "deleted" | "incomplete", deleted: Record<string, number>) =>
    new Response(JSON.stringify({ status, userId: "alice", deleted }), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });

  it("deletes the user's memory again while NAMS answers incomplete, and adds up what each call deleted", async () => {
    const fetch = vi
      .fn(async (_url: string, _init?: RequestInit) => reply("deleted", { messages: 1, entities: 2 }))
      .mockResolvedValueOnce(reply("incomplete", { conversations: 1, messages: 40 }))
      .mockResolvedValueOnce(reply("incomplete", { messages: 40, toolCalls: 3 }));
    vi.stubGlobal("fetch", fetch);

    const result = await new MemoryClient({ endpoint: "https://memory.test/v1", apiKey: "nams_test" }).deleteUserMemory(
      "alice",
    );

    expect(fetch.mock.calls.map(([url, init]) => `${init?.method} ${url}`)).toEqual([
      "DELETE https://memory.test/v1/memory?userId=alice",
      "DELETE https://memory.test/v1/memory?userId=alice",
      "DELETE https://memory.test/v1/memory?userId=alice",
    ]);
    expect(result).toEqual({
      userId: "alice",
      deleted: {
        conversations: 1,
        messages: 81,
        entities: 2,
        relationships: 0,
        aliases: 0,
        observations: 0,
        reflections: 0,
        reasoningTraces: 0,
        agentSteps: 0,
        toolCalls: 3,
      },
    });
  });
});
