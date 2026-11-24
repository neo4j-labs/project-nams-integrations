/**
 * listEntities and getEntityGraph send `from` and `to` as RFC 3339 in UTC.
 * A value that names no instant cannot be sent, and is refused before any
 * request.
 */

import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { ValidationError } from "../../src/errors.js";

describe("creation-time bounds", () => {
  let fetch: MockInstance<typeof globalThis.fetch>;
  const client = () => new MemoryClient({ endpoint: "http://nams.test/v1", apiKey: "nams_test", transport: "rest" });
  const invalid = new Date("not a date");
  const notADate = "2026-08-01" as unknown as Date;

  beforeEach(() => {
    fetch = vi.spyOn(globalThis, "fetch").mockImplementation(async () => new Response("{}"));
  });

  afterEach(() => fetch.mockRestore());

  it.each([
    ["listEntities", "from", (c: MemoryClient) => c.longTerm.listEntities({ from: invalid })],
    ["listEntities", "to", (c: MemoryClient) => c.longTerm.listEntities({ to: notADate })],
    ["getEntityGraph", "from", (c: MemoryClient) => c.longTerm.getEntityGraph({ from: notADate })],
    ["getEntityGraph", "to", (c: MemoryClient) => c.longTerm.getEntityGraph({ to: invalid })],
  ])("%s refuses a %s that is not a valid Date, before any request", async (method, name, call) => {
    await expect(call(client())).rejects.toThrow(new ValidationError(`${method}: ${name} must be a valid Date`));
    expect(fetch).not.toHaveBeenCalled();
  });
});
