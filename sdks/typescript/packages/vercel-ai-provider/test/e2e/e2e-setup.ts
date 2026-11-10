/**
 * Settings for the live suite, read from the environment. There is no
 * default endpoint, so a run never sends e2e traffic to production by
 * accident: without MEMORY_ENDPOINT or MEMORY_API_KEY the suite skips, and its
 * name says which one is missing. CI sets MEMORY_ENDPOINT to the NAMS dev API
 * and MEMORY_E2E_USER_ID to a prefix unique to the run.
 */

export interface E2ESettings {
  endpoint: string;
  apiKey: string;
  workspaceId: string | undefined;
  userIdPrefix: string;
}

export interface E2ESetup {
  settings?: E2ESettings;
  skipReason?: string;
}

export function readE2ESetup(
  env: Record<string, string | undefined>,
  defaultUserIdPrefix: string,
): E2ESetup {
  const apiKey = (env.MEMORY_API_KEY ?? '').trim();
  const endpoint = (env.MEMORY_ENDPOINT ?? '').trim();
  const missing = [apiKey ? '' : 'MEMORY_API_KEY', endpoint ? '' : 'MEMORY_ENDPOINT'].filter(Boolean);
  if (missing.length > 0) {
    return { skipReason: `${missing.join(' and ')} ${missing.length > 1 ? 'are' : 'is'} not set` };
  }
  return {
    settings: {
      endpoint,
      apiKey,
      workspaceId: (env.MEMORY_WORKSPACE_ID ?? '').trim() || undefined,
      userIdPrefix: (env.MEMORY_E2E_USER_ID ?? '').trim() || defaultUserIdPrefix,
    },
  };
}
