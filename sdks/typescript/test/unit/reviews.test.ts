/**
 * Unit tests — ReviewsClient.
 */

import { describe, expect, it, vi } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError } from "../../src/errors.js";

describe("ReviewsClient", () => {
  it.each([
    ["list", (c: MemoryClient) => c.reviews.list()],
    ["getStats", (c: MemoryClient) => c.reviews.getStats()],
    ["decide", (c: MemoryClient) => c.reviews.decide("e-2", "e-1", "reject")],
    ["reopen", (c: MemoryClient) => c.reviews.reopen("e-2", "e-1")],
  ])("%s is not supported on the bridge transport, and sends nothing", async (_, call) => {
    const fetch = vi.spyOn(globalThis, "fetch");
    try {
      const client = new MemoryClient({ endpoint: "http://localhost:3001", transport: "bridge" });
      await expect(call(client)).rejects.toBeInstanceOf(NotSupportedError);
      expect(fetch).not.toHaveBeenCalled();
    } finally {
      fetch.mockRestore();
    }
  });
});
