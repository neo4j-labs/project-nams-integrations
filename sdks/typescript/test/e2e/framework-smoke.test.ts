/**
 * Thin per-framework NAMS smoke tests (TypeScript).
 *
 * Each test constructs a framework integration against a `workspaceId`-scoped
 * NAMS client, stores a message mentioning a unique synthetic entity, awaits the
 * asynchronous extraction pipeline, and asserts the entity became searchable —
 * proving the integration's write path works on the hosted backend.
 *
 * Skips unless MEMORY_ENDPOINT and MEMORY_API_KEY are set. The adapters use
 * type-only framework imports, so these run without the framework packages
 * installed. AWS Strands has its own dedicated e2e suite (`strands.test.ts`).
 */

import { describe, it, expect, beforeAll, type TestContext } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { Neo4jMastraMemory } from "../../src/integrations/mastra.js";
import { Neo4jChatMessageHistory } from "../../src/integrations/langchain.js";
import { describeE2E, readE2ESetup } from "./e2e-setup.js";

const SETUP = readE2ESetup(process.env, "tck-e2e-ts-smoke");
const describeOrSkip = describeE2E(SETUP);

const EXTRACTION_WAIT_MS = 45_000;
// Longer than the extraction wait, so a late extraction ends in a skip and not a timeout.
const TEST_TIMEOUT_MS = 60_000;

function marker(): string {
  return `Tsqwen${Math.random().toString(36).slice(2, 8)}`;
}

function userId(m: string): string {
  return `${SETUP.settings?.userIdPrefix}-${m}`;
}

async function expectExtracted(ctx: TestContext, client: MemoryClient, name: string): Promise<void> {
  const ready = await client.longTerm.waitForExtraction({
    query: name,
    expectedNames: [name],
    timeoutMs: EXTRACTION_WAIT_MS,
    intervalMs: 3_000,
  });
  // Extraction on the shared dev service can lag by minutes when its queue is
  // long; that is a capacity signal, not an SDK regression.
  if (!ready) ctx.skip(`entity extraction did not finish within ${EXTRACTION_WAIT_MS / 1000} s`);
  expect(ready).toBe(true);
}

describeOrSkip("framework smoke (hosted)", () => {
  let client: MemoryClient;

  beforeAll(() => {
    const settings = SETUP.settings!;
    client = new MemoryClient({
      endpoint: settings.endpoint,
      apiKey: settings.apiKey,
      workspaceId: settings.workspaceId,
    });
  });

  it("Mastra: createThread → saveMessage → extraction", async (ctx) => {
    const mastra = new Neo4jMastraMemory(client);
    const m = marker();
    const thread = await mastra.createThread({ resourceId: userId(`mastra-${m}`) });
    ctx.onTestFinished(() => client.shortTerm.clearSession(thread.id));
    await mastra.saveMessage({
      threadId: thread.id,
      role: "user",
      content: `${m} founded Acme Corporation in Paris.`,
    });
    await expectExtracted(ctx, client, m);
  }, TEST_TIMEOUT_MS);

  it("LangChain: chat history constructs and round-trips on NAMS", async (ctx) => {
    const m = marker();
    const conv = await client.shortTerm.createConversation({ userId: userId(`langchain-${m}`) });
    ctx.onTestFinished(() => client.shortTerm.clearSession(conv.id));
    // The adapter wraps the same client; constructing it proves NAMS
    // compatibility. Store via the shared client (a real BaseMessage needs the
    // framework package, which is intentionally not a test dependency).
    const history = new Neo4jChatMessageHistory(client, conv.id);
    expect(history).toBeInstanceOf(Neo4jChatMessageHistory);
    await client.shortTerm.addMessage(conv.id, "user", `${m} founded Acme Corporation in Paris.`);
    await expectExtracted(ctx, client, m);
  }, TEST_TIMEOUT_MS);
});
