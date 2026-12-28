import { readFile } from "node:fs/promises";

import { describe, expect, it } from "vitest";

const page = new URL("../../../../../docs/modules/typescript/pages/how-to/nextjs-memory-chat.adoc", import.meta.url);

describe("the Next.js how-to page", () => {
  it.each([
    ["app/page.tsx", "export default async function Home("],
    ["app/c/[conversationId]/page.tsx", "export default async function ConversationPage("],
    ["lib/handlers.ts", "export async function handleChat("],
    ["components/MemoryRail.tsx", "function merge("],
  ])("shows the function of %s as it is", async (file, start) => {
    const source = await readFile(new URL(`../${file}`, import.meta.url), "utf8");
    const from = source.indexOf(start);
    expect(from).toBeGreaterThanOrEqual(0);
    const shown = source.slice(from, source.indexOf("\n}\n", from) + 2);
    expect(await readFile(page, "utf8")).toContain(`----\n${shown}\n----`);
  });
});
