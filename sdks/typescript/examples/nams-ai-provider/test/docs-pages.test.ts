import { readFile } from "node:fs/promises";
import { describe, expect, it } from "vitest";

const pages = new URL("../../../../../docs/modules/typescript/pages/how-to/", import.meta.url);

describe("NAMS AI provider documentation pages", () => {
  it.each(["provider", "middleware", "tools", "hooks"])("shows the %s-mode program as it is on its page", async mode => {
    const page = await readFile(new URL(`nams-ai-provider-${mode}-mode.adoc`, pages), "utf8");
    const program = await readFile(new URL(`../src/${mode}-mode.ts`, import.meta.url), "utf8");
    expect(page).toContain(`[source,typescript]\n----\n${program}----`);
  });
});
