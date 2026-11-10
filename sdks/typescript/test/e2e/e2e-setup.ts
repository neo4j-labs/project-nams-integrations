/**
 * Settings for the e2e suites, read from the environment.
 *
 * There is no default endpoint, so a run never sends e2e traffic to
 * production by accident: without MEMORY_ENDPOINT or MEMORY_API_KEY a suite
 * skips, and its name says which one is missing. CI sets MEMORY_ENDPOINT to
 * the NAMS dev API, and MEMORY_API_KEY to the key of a workspace that only
 * the job uses.
 */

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

/** `describe` when the suite can run; otherwise a skipped `describe` whose name gives the reason. */
export function describeE2E(setup: E2ESetup): (name: string, fn: () => void) => void {
  if (setup.settings) return describe;
  return (name, fn) => describe.skip(`${name} [skipped: ${setup.skipReason}]`, fn);
}
