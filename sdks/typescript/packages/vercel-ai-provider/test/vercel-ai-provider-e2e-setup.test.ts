import { describe, expect, it } from 'vitest';
import { readE2ESetup } from './e2e/e2e-setup';

const DEV = 'https://nams.development.example.test/v1';

describe('e2e setup', () => {
  it('reads the endpoint, key, workspace and user prefix from the environment', () => {
    expect(readE2ESetup({
      MEMORY_ENDPOINT: ` ${DEV} `,
      MEMORY_API_KEY: ' key ',
      MEMORY_WORKSPACE_ID: 'ws-1',
      MEMORY_E2E_USER_ID: 'e2e-7-1-vercel',
    }, 'tck-e2e-vercel')).toEqual({
      settings: { endpoint: DEV, apiKey: 'key', workspaceId: 'ws-1', userIdPrefix: 'e2e-7-1-vercel' },
    });
  });

  it("uses the suite's user prefix when MEMORY_E2E_USER_ID is unset", () => {
    const setup = readE2ESetup({ MEMORY_ENDPOINT: DEV, MEMORY_API_KEY: 'key' }, 'tck-e2e-vercel');
    expect(setup.settings?.userIdPrefix).toBe('tck-e2e-vercel');
  });

  it('skips without an endpoint instead of falling back to production', () => {
    expect(readE2ESetup({ MEMORY_API_KEY: 'key' }, 'tck-e2e-vercel'))
      .toEqual({ skipReason: 'MEMORY_ENDPOINT is not set' });
  });

  it('skips without a key', () => {
    expect(readE2ESetup({ MEMORY_ENDPOINT: DEV, MEMORY_API_KEY: ' ' }, 'tck-e2e-vercel'))
      .toEqual({ skipReason: 'MEMORY_API_KEY is not set' });
  });

  it('names both variables when both are missing', () => {
    expect(readE2ESetup({}, 'tck-e2e-vercel'))
      .toEqual({ skipReason: 'MEMORY_API_KEY and MEMORY_ENDPOINT are not set' });
  });
});
