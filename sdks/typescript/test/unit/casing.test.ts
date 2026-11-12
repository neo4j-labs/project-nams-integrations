/**
 * Unit tests — snake_case ↔ camelCase translation.
 */

import { describe, it, expect } from "vitest";
import { camelToSnake, snakeToCamel } from "../../src/transport/casing.js";

describe("snakeToCamel", () => {
  it("converts top-level keys", () => {
    expect(snakeToCamel({ user_id: "x" })).toEqual({ userId: "x" });
  });

  it("leaves camelCase unchanged", () => {
    expect(snakeToCamel({ userId: "x" })).toEqual({ userId: "x" });
  });

  it("handles nested objects", () => {
    expect(snakeToCamel({ outer_key: { inner_key: 1 } })).toEqual({
      outerKey: { innerKey: 1 },
    });
  });

  it("handles arrays of objects", () => {
    expect(snakeToCamel([{ a_b: 1 }, { c_d: 2 }])).toEqual([
      { aB: 1 },
      { cD: 2 },
    ]);
  });

  it("returns primitives unchanged", () => {
    expect(snakeToCamel("hello")).toBe("hello");
    expect(snakeToCamel(42)).toBe(42);
    expect(snakeToCamel(null)).toBeNull();
    expect(snakeToCamel(true)).toBe(true);
  });

  it("handles empty objects and arrays", () => {
    expect(snakeToCamel({})).toEqual({});
    expect(snakeToCamel([])).toEqual([]);
  });
});

describe("camelToSnake", () => {
  it("converts top-level keys", () => {
    expect(camelToSnake({ userId: "x" })).toEqual({ user_id: "x" });
  });

  it("leaves snake_case unchanged", () => {
    expect(camelToSnake({ user_id: "x" })).toEqual({ user_id: "x" });
  });

  it("handles nested objects", () => {
    expect(camelToSnake({ outerKey: { innerKey: 1 } })).toEqual({
      outer_key: { inner_key: 1 },
    });
  });

  it("handles arrays", () => {
    expect(camelToSnake([{ aB: 1 }])).toEqual([{ a_b: 1 }]);
  });

  it("roundtrips snake → camel → snake", () => {
    const original = { user_id: "alice", metadata: { is_active: true, tags: ["a", "b"] } };
    expect(camelToSnake(snakeToCamel(original))).toEqual(original);
  });
});

describe("user data keeps its keys", () => {
  it("sends a multi-word metadata key as written", () => {
    expect(snakeToCamel({ session_id: "s", metadata: { source_app: "web", traceId: "t-1" } })).toEqual({
      sessionId: "s", metadata: { source_app: "web", traceId: "t-1" },
    });
  });

  it("reads a multi-word metadata key back as written", () => {
    expect(camelToSnake({ conversationId: "c", metadata: { source_app: "web", traceId: "t-1" } })).toEqual({
      conversation_id: "c", metadata: { source_app: "web", traceId: "t-1" },
    });
  });

  it("sends a Cypher param as written", () => {
    expect(snakeToCamel({ cypher: "RETURN $user_id", params: { user_id: "alice" } })).toEqual({
      cypher: "RETURN $user_id", params: { user_id: "alice" },
    });
  });

  it("reads query row keys back as the columns name them", () => {
    expect(camelToSnake({ columns: ["entityName"], rows: [{ entityName: "Alice" }], hasMore: false })).toEqual({
      columns: ["entityName"], rows: [{ entityName: "Alice" }], has_more: false,
    });
  });

  it("keeps a nested value inside metadata as written", () => {
    const metadata = { source_app: "web", nested: { innerKey: 1, outer_key: [{ deepKey: 2 }] } };
    expect(snakeToCamel({ messages: [{ message_id: "m", metadata }] })).toEqual({
      messages: [{ messageId: "m", metadata }],
    });
    expect(camelToSnake({ messages: [{ messageId: "m", metadata }] })).toEqual({
      messages: [{ message_id: "m", metadata }],
    });
  });

  it("keeps entity and relationship properties as written", () => {
    const properties = { home_city: "Zermatt", visitCount: 2 };
    expect(snakeToCamel({ source_id: "a", properties })).toEqual({ sourceId: "a", properties });
    expect(camelToSnake({ sourceId: "a", properties })).toEqual({ source_id: "a", properties });
  });

  it("keeps tool-call arguments and result, and trace metrics, as written", () => {
    const call = { arguments: { max_results: 3 }, result: [{ hitCount: 2 }], metrics: { latency_ms: 12 } };
    expect(snakeToCamel({ tool_name: "search", ...call })).toEqual({ toolName: "search", ...call });
    expect(camelToSnake({ toolName: "search", ...call })).toEqual({ tool_name: "search", ...call });
  });
});
