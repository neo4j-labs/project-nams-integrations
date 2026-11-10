import { describe, expect, it } from "vitest";
import { readE2ESetup } from "../e2e/e2e-setup.js";

const DEV = "https://nams.development.example.test/v1";

describe("e2e setup", () => {
  it("reads the endpoint, key and user prefix from the environment", () => {
    const setup = readE2ESetup(
      { MEMORY_ENDPOINT: ` ${DEV} `, MEMORY_API_KEY: " key ", MEMORY_E2E_USER_ID: "e2e-7-1-ts" },
      "tck-e2e-ts",
    );
    expect(setup).toEqual({
      settings: { endpoint: DEV, apiKey: "key", userIdPrefix: "e2e-7-1-ts", workspaceId: undefined },
    });
  });

  it("uses the suite's own user prefix when MEMORY_E2E_USER_ID is unset", () => {
    const setup = readE2ESetup({ MEMORY_ENDPOINT: DEV, MEMORY_API_KEY: "key" }, "tck-e2e-ts-strands");
    expect(setup.settings?.userIdPrefix).toBe("tck-e2e-ts-strands");
  });

  it("passes MEMORY_WORKSPACE_ID through when it is set", () => {
    const setup = readE2ESetup(
      { MEMORY_ENDPOINT: DEV, MEMORY_API_KEY: "key", MEMORY_WORKSPACE_ID: "ws-1" },
      "tck-e2e-ts",
    );
    expect(setup.settings?.workspaceId).toBe("ws-1");
  });

  it("skips without an endpoint instead of falling back to production", () => {
    expect(readE2ESetup({ MEMORY_API_KEY: "key" }, "tck-e2e-ts")).toEqual({
      skipReason: "MEMORY_ENDPOINT is not set",
    });
  });

  it("skips without a key", () => {
    expect(readE2ESetup({ MEMORY_ENDPOINT: DEV, MEMORY_API_KEY: "  " }, "tck-e2e-ts")).toEqual({
      skipReason: "MEMORY_API_KEY is not set",
    });
  });

  it("names both variables when both are missing", () => {
    expect(readE2ESetup({}, "tck-e2e-ts")).toEqual({
      skipReason: "MEMORY_API_KEY and MEMORY_ENDPOINT are not set",
    });
  });
});
