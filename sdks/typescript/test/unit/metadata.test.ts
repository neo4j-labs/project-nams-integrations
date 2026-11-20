/**
 * Conversation, message, trace and step metadata holds strings only, on both
 * transports: NAMS stores a map of strings and answers 400 to any other value.
 */

import { describe, expect, it } from "vitest";
import { MemoryClient } from "../../src/client.js";
import { ValidationError } from "../../src/errors.js";
import type { Transport } from "../../src/transport/index.js";

function recordingClient(response: unknown = {}): { client: MemoryClient; methods: string[] } {
  const methods: string[] = [];
  const transport: Transport = {
    async connect() {},
    async close() {},
    async request<T>(method: string): Promise<T> {
      methods.push(method);
      return response as T;
    },
  };
  return { client: new MemoryClient(transport), methods };
}

const NOT_A_STRING = { source: "app", count: 42 } as unknown as Record<string, string>;

describe("metadata that is not a string", () => {
  it.each([
    ["addMessage", (c: MemoryClient) => c.shortTerm.addMessage("c1", "user", "hi", { metadata: NOT_A_STRING })],
    ["createConversation", (c: MemoryClient) => c.shortTerm.createConversation({ userId: "u", metadata: NOT_A_STRING })],
    ["bulkAddMessages", (c: MemoryClient) => c.shortTerm.bulkAddMessages("c1", [{ role: "user", content: "hi", metadata: NOT_A_STRING }])],
    ["startTrace", (c: MemoryClient) => c.reasoning.startTrace("c1", "task", { metadata: NOT_A_STRING })],
    [
      "recordStep",
      (c: MemoryClient) =>
        c.reasoning.recordStep({ conversationId: "c1", reasoning: "r", actionTaken: "a", metadata: NOT_A_STRING }),
    ],
  ])("is refused by %s before any request", async (method, call) => {
    const { client, methods } = recordingClient();

    await expect(call(client)).rejects.toThrow(
      new ValidationError(`${method}: metadata "count" must be a string`),
    );
    expect(methods).toEqual([]);
  });

  it("is left out when undefined, as JSON leaves it out", async () => {
    const { client, methods } = recordingClient({ id: "m1", role: "user", content: "hi" });
    const metadata = { source: "app", toolName: undefined } as unknown as Record<string, string>;

    await client.shortTerm.addMessage("c1", "user", "hi", { metadata });

    expect(methods).toEqual(["add_message"]);
  });

  it("is read back as its JSON text", async () => {
    const typed = { text: "x", similarity: 0.87, active: true, nested: { a: 1 } };
    const asText = { text: "x", similarity: "0.87", active: "true", nested: '{"a":1}' };
    const { client } = recordingClient([{ id: "m1", role: "user", content: "hi", metadata: typed }]);
    const { client: conversations } = recordingClient({ id: "c1", metadata: typed });

    const [message] = await client.shortTerm.searchMessages("hi");
    const conversation = await conversations.shortTerm.getConversationMetadata("c1");

    expect(message!.metadata).toEqual(asText);
    expect(conversation.metadata).toEqual(asText);
  });
});
