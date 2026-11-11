import { describe } from "vitest";

export interface E2ESettings {
  endpoint: string;
  apiKey: string;
  workspaceId: string | undefined;
}

export interface E2ESetup {
  settings?: E2ESettings;
  skipReason?: string;
}

export function readE2ESetup(env: Record<string, string | undefined>): E2ESetup {
  const apiKey = (env.MEMORY_API_KEY ?? "").trim();
  const endpoint = (env.MEMORY_ENDPOINT ?? "").trim();
  const missing = [apiKey ? "" : "MEMORY_API_KEY", endpoint ? "" : "MEMORY_ENDPOINT"].filter(Boolean);
  if (missing.length > 0) {
    return { skipReason: `${missing.join(" and ")} ${missing.length > 1 ? "are" : "is"} not set` };
  }
  return {
    settings: {
      endpoint,
      apiKey,
      workspaceId: (env.MEMORY_WORKSPACE_ID ?? "").trim() || undefined,
    },
  };
}

export function describeE2E(setup: E2ESetup): (name: string, fn: () => void) => void {
  if (setup.settings) return describe;
  return (name, fn) => describe.skip(`${name} [skipped: ${setup.skipReason}]`, fn);
}
