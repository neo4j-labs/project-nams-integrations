/**
 * Unit tests — SkillsClient.
 */

import { describe, expect, it, vi } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { NotSupportedError } from "../../src/errors.js";

describe("SkillsClient", () => {
  it.each([
    ["getCapabilities", (c: MemoryClient) => c.skills.getCapabilities()],
    ["generate", (c: MemoryClient) => c.skills.generate({ type: "workspace" })],
    ["getRun", (c: MemoryClient) => c.skills.getRun("run-1")],
    ["list", (c: MemoryClient) => c.skills.list()],
    ["get", (c: MemoryClient) => c.skills.get("sk-1")],
    ["review", (c: MemoryClient) => c.skills.review("sk-1", "approve")],
    ["publish", (c: MemoryClient) => c.skills.publish("sk-1")],
    ["delete", (c: MemoryClient) => c.skills.delete("sk-1")],
    ["listPublished", (c: MemoryClient) => c.skills.listPublished()],
    ["download", (c: MemoryClient) => c.skills.download("sk-1")],
    ["verify", (c: MemoryClient) => c.skills.verify("sk-1")],
    ["explainProvenance", (c: MemoryClient) => c.skills.explainProvenance("sk-1")],
    ["getDrift", (c: MemoryClient) => c.skills.getDrift("sk-1")],
    ["getGovernance", (c: MemoryClient) => c.skills.getGovernance()],
    ["previewEdit", (c: MemoryClient) => c.skills.previewEdit("sk-1", [{ op: "remove", stepId: "step-1" }])],
    ["commitEdit", (c: MemoryClient) => c.skills.commitEdit("sk-1", [{ op: "remove", stepId: "step-1" }])],
    ["extractSubprocedure", (c: MemoryClient) => c.skills.extractSubprocedure("sk-1", ["step-1"])],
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
