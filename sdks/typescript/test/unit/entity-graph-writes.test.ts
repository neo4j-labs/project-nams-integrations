/**
 * The bulk writes and the graph expansion have no TCK bridge method, and NAMS
 * stores entity properties as strings.
 */

import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError, ValidationError } from "../../src/errors.js";

let fetch: MockInstance<typeof globalThis.fetch>;

beforeEach(() => {
  fetch = vi.spyOn(globalThis, "fetch").mockImplementation(async () => new Response("{}"));
});

afterEach(() => fetch.mockRestore());

describe("bulk writes and graph expansion on the bridge transport", () => {
  const client = () => new MemoryClient({ endpoint: "http://localhost:3001", transport: "bridge" });

  it.each([
    ["expand_graph", (c: MemoryClient) => c.longTerm.expandGraph("n1")],
    ["count_entities", (c: MemoryClient) => c.longTerm.countEntities()],
    ["bulk_add_entities", (c: MemoryClient) => c.longTerm.bulkAddEntities([{ name: "Alice", type: "PERSON" }])],
    [
      "bulk_add_relationships",
      (c: MemoryClient) => c.longTerm.bulkAddRelationships([{ sourceId: "e1", targetId: "e2", relationshipType: "KNOWS" }]),
    ],
  ])("%s is REST-only, and sends nothing", async (method, call) => {
    await expect(call(client())).rejects.toThrow(
      new NotSupportedError(`Method '${method}' is not supported by BridgeTransport: it is REST-only.`),
    );
    expect(fetch).not.toHaveBeenCalled();
  });
});

describe("entity properties", () => {
  const notString = { home_town: "Bern", visits: 3 } as unknown as Record<string, string>;

  it.each([
    ["addEntity", (c: MemoryClient) => c.longTerm.addEntity("Alice", "PERSON", { properties: notString })],
    ["bulkAddEntities", (c: MemoryClient) => c.longTerm.bulkAddEntities([{ name: "Alice", type: "PERSON", properties: notString }])],
  ])("%s refuses a value that is not a string, before any request", async (method, call) => {
    const client = new MemoryClient({ endpoint: "https://memory.test/v1", apiKey: "nams_test" });

    await expect(call(client)).rejects.toThrow(new ValidationError(`${method}: property "visits" must be a string`));
    expect(fetch).not.toHaveBeenCalled();
  });
});
