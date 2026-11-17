import { afterEach, describe, expect, it, vi } from "vitest";
import { MemoryClient } from "../../src/client.js";

afterEach(() => vi.unstubAllGlobals());

const reply = (status: "deleted" | "incomplete") =>
  new Response(JSON.stringify({ status, deleted: { conversations: 1 } }), {
    status: 200,
    headers: { "Content-Type": "application/json" },
  });

describe("MemoryClient.clearAllData", () => {
  it("asks the bridge to delete all data", async () => {
    const fetch = vi.fn(async (_url: string, _init?: RequestInit) => new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetch);

    await new MemoryClient({ endpoint: "http://bridge.test" }).clearAllData();

    expect(fetch).toHaveBeenCalledTimes(1);
    const [url, init] = fetch.mock.calls[0]!;
    expect(url).toBe("http://bridge.test/clear_all_data");
    expect(init?.method).toBe("POST");
  });

  it("deletes the workspace's memory on NAMS, again while NAMS answers incomplete", async () => {
    const fetch = vi
      .fn(async (_url: string, _init?: RequestInit) => reply("deleted"))
      .mockResolvedValueOnce(reply("incomplete"))
      .mockResolvedValueOnce(reply("incomplete"));
    vi.stubGlobal("fetch", fetch);

    const result = await new MemoryClient({ endpoint: "https://memory.test/v1", apiKey: "nams_test" }).clearAllData();

    expect(result).toBeUndefined();
    expect(fetch.mock.calls.map(([url, init]) => `${init?.method} ${url}`)).toEqual([
      "DELETE https://memory.test/v1/memory/all",
      "DELETE https://memory.test/v1/memory/all",
      "DELETE https://memory.test/v1/memory/all",
    ]);
  });
});
