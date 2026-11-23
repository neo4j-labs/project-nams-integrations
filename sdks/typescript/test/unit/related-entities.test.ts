import { afterEach, describe, expect, it, vi } from "vitest";
import { MemoryClient } from "../../src/client.js";

afterEach(() => vi.unstubAllGlobals());

describe("getRelatedEntities on the bridge transport", () => {
  it("sends the depth as it is, and reads the entities with no hops and no truncated", async () => {
    const fetch = vi.fn(
      async (_url: string, _init?: RequestInit) =>
        new Response(JSON.stringify([{ id: "e-2", name: "Acme", type: "ORGANIZATION", created_at: "2026-08-26T09:15:30Z" }])),
    );
    vi.stubGlobal("fetch", fetch);
    const client = new MemoryClient({ endpoint: "http://bridge.test", transport: "bridge" });

    const related = await client.longTerm.getRelatedEntities("e-1", { relationshipType: "WORKS_AT", depth: 5 });

    expect(fetch.mock.calls[0]![0]).toBe("http://bridge.test/get_related_entities");
    expect(JSON.parse(String(fetch.mock.calls[0]![1]?.body))).toEqual({
      entity_id: "e-1",
      relationship_type: "WORKS_AT",
      depth: 5,
    });
    expect(related).toStrictEqual({
      entities: [
        expect.objectContaining({ id: "e-2", name: "Acme", type: "ORGANIZATION", createdAt: "2026-08-26T09:15:30Z", hops: undefined }),
      ],
    });
  });
});
