import { describe, expect, it, vi } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError } from "../../src/errors.js";

describe("shortTerm.getExtractionStatus", () => {
  it("is not supported on the bridge transport, and sends nothing", async () => {
    const fetch = vi.spyOn(globalThis, "fetch");
    try {
      const client = new MemoryClient({ endpoint: "http://localhost:3001", transport: "bridge" });
      await expect(client.shortTerm.getExtractionStatus("c1")).rejects.toBeInstanceOf(NotSupportedError);
      expect(fetch).not.toHaveBeenCalled();
    } finally {
      fetch.mockRestore();
    }
  });
});
