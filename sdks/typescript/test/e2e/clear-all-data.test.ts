/**
 * E2E clearAllData against the hosted service. It deletes the memory of the
 * whole workspace, so it runs only with RUN_WORKSPACE_CLEAR_TESTS=1, after the
 * other e2e tests of the job have finished.
 */

import { beforeAll, expect, it } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { TransportError } from "../../src/errors.js";
import { describeE2E, readE2ESetup } from "./e2e-setup.js";

const SETUP = readE2ESetup(process.env);
const describeOrSkip = describeE2E(
  SETUP.skipReason || process.env.RUN_WORKSPACE_CLEAR_TESTS === "1"
    ? SETUP
    : { skipReason: "RUN_WORKSPACE_CLEAR_TESTS is not 1" },
);

async function statusOf(call: Promise<unknown>): Promise<number | "found" | undefined> {
  try {
    await call;
    return "found";
  } catch (error) {
    if (error instanceof TransportError) return error.statusCode;
    throw error;
  }
}

describeOrSkip("clearAllData (hosted)", () => {
  let client: MemoryClient;

  beforeAll(() => {
    const { endpoint, apiKey, workspaceId } = SETUP.settings!;
    client = new MemoryClient({ endpoint, apiKey, workspaceId });
  });

  it("deletes the conversations and entities of the workspace", async () => {
    const conversation = await client.shortTerm.createConversation({ userId: "tck-e2e-ts-clear-all-data" });
    await client.shortTerm.addMessage(conversation.id, "user", "Find hotels in Zermatt");
    const entity = await client.longTerm.addEntity(`Clear-All-Data-${conversation.id}`, "concept");

    await client.clearAllData();

    expect(await statusOf(client.shortTerm.getConversationMetadata(conversation.id))).toBe(404);
    expect(await statusOf(client.longTerm.getEntity(entity.id))).toBe(404);
  }, 300_000);
});
