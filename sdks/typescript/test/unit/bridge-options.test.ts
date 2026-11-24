/**
 * The TCK bridge protocol has no cursor, offset, entity type filter, entity
 * properties, entity sort or order, creation-time bounds, graph limit,
 * related-entities limit or relationship confidence for these methods: the bridge transport refuses each before any request
 * rather than drop it.
 */

import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError } from "../../src/errors.js";

describe("paging and filter options on the bridge transport", () => {
  let fetch: MockInstance<typeof globalThis.fetch>;
  const client = () => new MemoryClient({ endpoint: "http://localhost:3001", transport: "bridge" });

  beforeEach(() => {
    fetch = vi.spyOn(globalThis, "fetch").mockImplementation(async () => new Response("[]"));
  });

  afterEach(() => fetch.mockRestore());

  it.each([
    ["list_conversations", "cursor", (c: MemoryClient) => c.shortTerm.listConversations({ cursor: "cur-1" })],
    [
      "add_entity",
      "properties",
      (c: MemoryClient) => c.longTerm.addEntity("Alice", "PERSON", { properties: { home_town: "Bern" } }),
    ],
    ["search_entities", "type", (c: MemoryClient) => c.longTerm.searchEntities("Alice", { type: "PERSON" })],
    ["get_entity_by_name", "type", (c: MemoryClient) => c.longTerm.getEntityByName("Alice", { type: "PERSON" })],
    ["get_entity_graph", "limit", (c: MemoryClient) => c.longTerm.getEntityGraph({ limit: 10 })],
    ["get_entity_graph", "type", (c: MemoryClient) => c.longTerm.getEntityGraph({ type: "PERSON" })],
    ["get_entity_graph", "from", (c: MemoryClient) => c.longTerm.getEntityGraph({ from: new Date(0) })],
    ["get_entity_graph", "to", (c: MemoryClient) => c.longTerm.getEntityGraph({ to: new Date(0) })],
    ["list_entities", "sort", (c: MemoryClient) => c.longTerm.listEntities({ sort: "name" })],
    ["list_entities", "order", (c: MemoryClient) => c.longTerm.listEntities({ order: "asc" })],
    ["list_entities", "cursor", (c: MemoryClient) => c.longTerm.listEntities({ cursor: "cur-1" })],
    ["list_entities", "from", (c: MemoryClient) => c.longTerm.listEntities({ from: new Date(0) })],
    ["list_entities", "to", (c: MemoryClient) => c.longTerm.listEntities({ to: new Date(0) })],
    [
      "add_relationship",
      "confidence",
      (c: MemoryClient) => c.longTerm.addRelationship("e-1", "e-2", "WORKS_AT", { confidence: 0.8 }),
    ],
    ["get_related_entities", "limit", (c: MemoryClient) => c.longTerm.getRelatedEntities("e-1", { limit: 10 })],
    ["list_traces", "offset", (c: MemoryClient) => c.reasoning.listTraces({ offset: 0 })],
    ["cypher_query", "offset", (c: MemoryClient) => c.query.cypher({ cypher: "RETURN 1", offset: 1000 })],
  ])("%s with %s, which the bridge protocol has no field for, sends nothing", async (method, param, call) => {
    await expect(call(client())).rejects.toThrow(
      new NotSupportedError(`Method '${method}' takes no '${param}' on BridgeTransport: it is REST-only.`),
    );
    expect(fetch).not.toHaveBeenCalled();
  });
});
