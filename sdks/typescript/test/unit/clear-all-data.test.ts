import { afterEach, describe, expect, it, vi } from "vitest";
import { MemoryClient } from "../../src/client.js";

afterEach(() => vi.unstubAllGlobals());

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

  it("sends nothing to hosted NAMS, which has no workspace-wide delete", async () => {
    const fetch = vi.fn();
    vi.stubGlobal("fetch", fetch);

    await new MemoryClient({ endpoint: "https://memory.test/v1", apiKey: "nams_test" }).clearAllData();

    expect(fetch).not.toHaveBeenCalled();
  });
});
