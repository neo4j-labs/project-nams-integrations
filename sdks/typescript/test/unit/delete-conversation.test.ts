import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from "vitest";
import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError } from "../../src/errors.js";

const CONVERSATION = "11111111-1111-1111-1111-111111111111";

describe("shortTerm.deleteConversation over REST", () => {
  const ENDPOINT = "https://memory.test/v1";
  const server = setupServer();
  beforeAll(() => server.listen({ onUnhandledRequest: "error" }));
  afterEach(() => server.resetHandlers());
  afterAll(() => server.close());

  it("purges nothing unless asked", async () => {
    let url: URL | undefined;
    server.use(
      http.delete(`${ENDPOINT}/conversations/${CONVERSATION}`, ({ request }) => {
        url = new URL(request.url);
        return HttpResponse.json({ status: "deleted" });
      }),
    );
    const client = new MemoryClient({ endpoint: ENDPOINT, apiKey: "nams_test_key" });

    const result = await client.shortTerm.deleteConversation(CONVERSATION);
    await client.close();

    expect(url?.search).toBe("");
    expect(result).toEqual({});
  });
});

describe("shortTerm.deleteConversation on the bridge transport", () => {
  it("sends delete_conversation with the conversation id alone", async () => {
    const fetch = vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(null, { status: 204 }));
    try {
      const client = new MemoryClient({ endpoint: "http://localhost:3001", transport: "bridge" });

      const result = await client.shortTerm.deleteConversation(CONVERSATION);

      const [url, init] = fetch.mock.calls[0]!;
      expect(String(url)).toBe("http://localhost:3001/delete_conversation");
      expect(JSON.parse(String(init?.body))).toEqual({ conversation_id: CONVERSATION });
      expect(result).toEqual({});
    } finally {
      fetch.mockRestore();
    }
  });

  it("refuses a purge, which the bridge protocol has no parameter for, and sends nothing", async () => {
    const fetch = vi.spyOn(globalThis, "fetch");
    try {
      const client = new MemoryClient({ endpoint: "http://localhost:3001", transport: "bridge" });
      await expect(
        client.shortTerm.deleteConversation(CONVERSATION, { purge: "extracted" }),
      ).rejects.toBeInstanceOf(NotSupportedError);
      expect(fetch).not.toHaveBeenCalled();
    } finally {
      fetch.mockRestore();
    }
  });
});
