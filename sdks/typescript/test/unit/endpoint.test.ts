/**
 * Unit tests — which service a client calls: the `endpoint` option, else
 * MEMORY_ENDPOINT, else the hosted service.
 */

import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { ValidationError } from "../../src/errors.js";
import type { MemoryClientOptions } from "../../src/types.js";

const fetch = vi.fn<typeof globalThis.fetch>(async () => Response.json({ conversations: [] }));

beforeEach(() => {
  fetch.mockClear();
  vi.stubGlobal("fetch", fetch);
  vi.stubEnv("MEMORY_ENDPOINT", undefined);
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
});

async function requestedUrl(options?: MemoryClientOptions): Promise<string> {
  await new MemoryClient(options).shortTerm.listConversations();
  expect(fetch).toHaveBeenCalledTimes(1);
  return String(fetch.mock.calls[0]![0]);
}

describe("the service a client calls", () => {
  it("is the one that MEMORY_ENDPOINT names, without an endpoint option", async () => {
    vi.stubEnv("MEMORY_ENDPOINT", "https://dev.memory.test/v1");

    expect(await requestedUrl()).toBe("https://dev.memory.test/v1/conversations");
  });

  it.each([
    ["absent", undefined],
    ["empty", ""],
    ["blank", " \t"],
  ])("is the hosted service when MEMORY_ENDPOINT is %s", async (_, value) => {
    vi.stubEnv("MEMORY_ENDPOINT", value);

    expect(await requestedUrl()).toBe("https://memory.neo4jlabs.com/v1/conversations");
  });

  it("ignores whitespace around MEMORY_ENDPOINT", async () => {
    vi.stubEnv("MEMORY_ENDPOINT", "  https://dev.memory.test/v1  ");

    expect(await requestedUrl()).toBe("https://dev.memory.test/v1/conversations");
  });

  it("is the endpoint option, whatever MEMORY_ENDPOINT names", async () => {
    vi.stubEnv("MEMORY_ENDPOINT", "https://dev.memory.test/v1");

    expect(await requestedUrl({ endpoint: "https://option.memory.test/v1" })).toBe(
      "https://option.memory.test/v1/conversations",
    );
  });

  it("is never another one when the endpoint option is empty", () => {
    vi.stubEnv("MEMORY_ENDPOINT", "https://dev.memory.test/v1");

    expect(() => new MemoryClient({ endpoint: "" })).toThrow(ValidationError);
  });

  it.each([
    ["no process", undefined],
    ["no process.env", {}],
  ])("is the hosted service on a runtime with %s", async (_, runtimeProcess) => {
    vi.stubGlobal("process", runtimeProcess);

    expect(await requestedUrl()).toBe("https://memory.neo4jlabs.com/v1/conversations");
  });
});

describe("the transport for MEMORY_ENDPOINT", () => {
  it("is the bridge when its path has no version segment", async () => {
    vi.stubEnv("MEMORY_ENDPOINT", "http://localhost:3001");

    expect(await requestedUrl()).toBe("http://localhost:3001/list_conversations");
  });

  it("is the one that the transport option forces", async () => {
    vi.stubEnv("MEMORY_ENDPOINT", "https://dev.memory.test/v1");

    expect(await requestedUrl({ transport: "bridge" })).toBe("https://dev.memory.test/v1/list_conversations");
  });

  it.each([
    ["absent", undefined],
    ["blank", " "],
  ])("cannot be the bridge when it is %s and no endpoint option is given", (_, value) => {
    vi.stubEnv("MEMORY_ENDPOINT", value);

    expect(() => new MemoryClient({ transport: "bridge" })).toThrow(ValidationError);
  });
});
