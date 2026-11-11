import { describe, expect, it } from "vitest";
import { readE2ESetup } from "../e2e/e2e-setup.js";

const DEV = "https://nams.development.example.test/v1";

describe("e2e setup", () => {
  it("reads the endpoint and key from the environment", () => {
    const setup = readE2ESetup({ MEMORY_ENDPOINT: ` ${DEV} `, MEMORY_API_KEY: " key " });
    expect(setup).toStrictEqual({
      settings: { endpoint: DEV, apiKey: "key", workspaceId: undefined },
    });
  });

  it("passes MEMORY_WORKSPACE_ID through when it is set", () => {
    const setup = readE2ESetup({ MEMORY_ENDPOINT: DEV, MEMORY_API_KEY: "key", MEMORY_WORKSPACE_ID: "ws-1" });
    expect(setup.settings?.workspaceId).toBe("ws-1");
  });

  it("skips without an endpoint instead of falling back to production", () => {
    expect(readE2ESetup({ MEMORY_API_KEY: "key" })).toEqual({
      skipReason: "MEMORY_ENDPOINT is not set",
    });
  });

  it("skips without a key", () => {
    expect(readE2ESetup({ MEMORY_ENDPOINT: DEV, MEMORY_API_KEY: "  " })).toEqual({
      skipReason: "MEMORY_API_KEY is not set",
    });
  });

  it("names both variables when both are missing", () => {
    expect(readE2ESetup({})).toEqual({
      skipReason: "MEMORY_API_KEY and MEMORY_ENDPOINT are not set",
    });
  });
});
