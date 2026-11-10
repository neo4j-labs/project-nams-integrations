/**
 * Live smoke test: the provider against a NAMS service.
 *
 * A stub model stands in for the LLM, so no model key is needed. The test
 * checks what the provider does with NAMS: it saves a turn to the user's
 * conversation, and on the next turn it adds that saved turn to the prompt.
 * Skips unless MEMORY_ENDPOINT and MEMORY_API_KEY are set; CI points it at
 * the NAMS dev API.
 */

import { randomUUID } from 'node:crypto';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { generateText } from 'ai';
import { MockLanguageModelV4 } from 'ai/test';
import { MemoryClient } from '@neo4j-labs/nams';
import { createNams } from '../../src';
import { readE2ESetup } from './e2e-setup';

const SETUP = readE2ESetup(process.env, 'tck-e2e-ts-vercel');
const describeLive = SETUP.settings
  ? describe
  : (name: string, fn: () => void) => describe.skip(`${name} [skipped: ${SETUP.skipReason}]`, fn);

function stubModel(answer: string): MockLanguageModelV4 {
  return new MockLanguageModelV4({
    doGenerate: async () => ({
      content: [{ type: 'text', text: answer }],
      finishReason: { unified: 'stop', raw: undefined },
      usage: {
        inputTokens: { total: 1, noCache: 1, cacheRead: undefined, cacheWrite: undefined },
        outputTokens: { total: 1, text: 1, reasoning: undefined },
      },
      warnings: [],
    }),
  });
}

const promptText = (model: MockLanguageModelV4): string =>
  JSON.stringify(model.doGenerateCalls.at(-1)?.prompt ?? []);

describeLive('Vercel AI provider (live NAMS)', () => {
  const marker = `periwinkle${randomUUID().slice(0, 8)}`;
  let userId: string;
  let client: MemoryClient;
  let nams: ReturnType<typeof createNams>;

  beforeAll(() => {
    const { endpoint, apiKey, workspaceId, userIdPrefix } = SETUP.settings!;
    userId = `${userIdPrefix}-${randomUUID().slice(0, 8)}`;
    client = new MemoryClient({ endpoint, apiKey, workspaceId });
    nams = createNams({ endpoint, apiKey, workspaceId });
  });

  afterAll(async () => {
    if (!client) return;
    for (const conversation of await client.shortTerm.listConversations({ userId })) {
      await client.shortTerm.deleteConversation(conversation.id).catch(() => {});
    }
    await client.close();
  });

  it('saves a turn to the user\'s conversation, and adds it to the next turn\'s prompt', async () => {
    const answer = `Noted, your favourite colour is ${marker}.`;
    const userText = `My favourite colour is ${marker}.`;

    await generateText({ model: nams.wrap(stubModel(answer), { userId }), prompt: userText });

    const conversations = await client.shortTerm.listConversations({ userId });
    expect(conversations.map(c => c.userId)).toEqual([userId]);
    const { messages } = await client.shortTerm.getConversation(conversations[0]!.id);
    expect(messages.map(m => [m.role, m.content])).toEqual(
      expect.arrayContaining([['user', userText], ['assistant', answer]]),
    );

    // NAMS searches messages by text until their embeddings exist, so the
    // question repeats words of the saved message.
    const next = stubModel('It is in your memory.');
    await generateText({ model: nams.wrap(next, { userId }), prompt: 'my favourite colour' });

    expect(promptText(next)).toContain('Relevant long-term memory');
    expect(promptText(next)).toContain(marker);
  }, 30_000);
});
