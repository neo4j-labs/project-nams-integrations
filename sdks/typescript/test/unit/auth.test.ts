/**
 * Unit tests — AuthClient.
 */

import { describe, it, expect, vi } from "vitest";
import { AuthClient } from "../../src/auth/index.js";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError } from "../../src/errors.js";

function mockTransport(handler: (method: string, params: Record<string, unknown>) => unknown) {
  return { request: vi.fn(async (m: string, p: Record<string, unknown>) => handler(m, p)) };
}

describe("AuthClient", () => {
  it.each([
    ["listApiKeys", (c: MemoryClient) => c.auth.listApiKeys()],
    ["createApiKey", (c: MemoryClient) => c.auth.createApiKey({ label: "ci", category: "admin" })],
    ["revokeApiKey", (c: MemoryClient) => c.auth.revokeApiKey("key_1")],
    ["rotateApiKey", (c: MemoryClient) => c.auth.rotateApiKey("key_1")],
    ["revealApiKey", (c: MemoryClient) => c.auth.revealApiKey("key_1")],
    ["refreshAccessToken", (c: MemoryClient) => c.auth.refreshAccessToken("refresh_1")],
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

  it("refreshAccessToken maps the token pair", async () => {
    const t = mockTransport(() => ({ access_token: "a", refresh_token: "r", expires_in: 3600 }));
    const a = new AuthClient(t as never);
    const pair = await a.refreshAccessToken("old");
    expect(pair.accessToken).toBe("a");
    expect(pair.refreshToken).toBe("r");
    expect(pair.expiresIn).toBe(3600);
  });
});
