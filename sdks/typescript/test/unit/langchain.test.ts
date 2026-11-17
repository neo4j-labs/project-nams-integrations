import { describe, expect, it } from "vitest";
import { Neo4jChatMessageHistory } from "../../src/integrations/langchain.js";
import type { MemoryClient } from "../../src/index.js";

describe("Neo4jChatMessageHistory", () => {
  it("reads the history with NAMS's largest message page, not its default of 50", async () => {
    const limits: Array<number | undefined> = [];
    const client = {
      shortTerm: {
        async getConversation(_id: string, options?: { limit?: number }) {
          limits.push(options?.limit);
          return { id: _id, messages: [{ role: "user", content: "hi" }] };
        },
      },
    } as unknown as MemoryClient;

    const messages = await new Neo4jChatMessageHistory(client, "conv-1").getMessages();

    expect(messages).toEqual([{ type: "human", content: "hi" }]);
    expect(limits).toEqual([200]);
  });
});
