const assert = require('node:assert/strict');
const { readFileSync, rmSync, writeFileSync } = require('node:fs');
const { mkdtemp } = require('node:fs/promises');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');
const { main } = require('./e2e-workspace.js');

const ENDPOINT = 'https://nams.dev.example.test/v1';
const ADMIN_KEY = 'nams_admin_test_key';
const WORKSPACE_KEY = 'nams_workspace_test_key';

// A fake NAMS behind a mocked fetch. Each `METHOD /path` answers from its
// own queue, or from a function of the request, and every request is recorded.
function fakeNams(t, routes) {
  const calls = [];
  t.mock.method(globalThis, 'fetch', async (url, init = {}) => {
    const method = init.method ?? 'GET';
    const { pathname } = new URL(url);
    const call = {
      method,
      path: pathname,
      headers: new Headers(init.headers),
      body: init.body === undefined ? undefined : JSON.parse(init.body),
    };
    calls.push(call);
    const route = routes[`${method} ${pathname}`];
    const reply = typeof route === 'function' ? route(call) : route?.shift();
    if (!reply) throw new Error(`unexpected request ${method} ${pathname}`);
    return Response.json(reply.body ?? {}, { status: reply.status ?? 200 });
  });
  return calls;
}

// Runs the CLI in-process with GITHUB_ENV and GITHUB_OUTPUT files. Each write
// to stdout records what GITHUB_ENV held at that moment.
async function run(argv, env = {}) {
  const dir = await mkdtemp(join(tmpdir(), 'e2e-workspace-'));
  const files = { GITHUB_ENV: join(dir, 'env'), GITHUB_OUTPUT: join(dir, 'output') };
  for (const file of Object.values(files)) writeFileSync(file, '');
  const writes = [];
  const stdout = {
    write(text) {
      writes.push({ text: String(text), githubEnv: readFileSync(files.GITHUB_ENV, 'utf8') });
      return true;
    },
  };
  let stderr = '';
  const code = await main(argv, {
    env: {
      MEMORY_ENDPOINT: ENDPOINT,
      MEMORY_ADMIN_API_KEY: ADMIN_KEY,
      GITHUB_RUN_ID: '4277',
      GITHUB_RUN_ATTEMPT: '2',
      GITHUB_JOB: 'python',
      ...files,
      ...env,
    },
    stdout,
    stderr: { write(text) { stderr += text; return true; } },
  });
  const outputs = Object.fromEntries(readFileSync(files.GITHUB_OUTPUT, 'utf8')
    .split('\n').filter(Boolean).map((line) => line.split(/=(.*)/s).slice(0, 2)));
  const githubEnv = readFileSync(files.GITHUB_ENV, 'utf8');
  rmSync(dir, { recursive: true });
  return { code, stdout: writes.map((w) => w.text).join(''), stderr, writes, githubEnv, outputs };
}

const created = { status: 201, body: { id: 'ws-1', name: 'sdk-e2e-4277-2-python', status: 'pending' } };
const active = { status: 200, body: { status: 'active', adopted: false } };
const stillStarting = {
  status: 202,
  body: { status: 'provisioning', retry: true, message: 'The database is still starting. Call again to continue.' },
};
const keyed = {
  status: 201,
  body: {
    id: 'key-1', key: WORKSPACE_KEY, label: 'sdk-e2e-4277-2-python', category: 'workspace', workspaceId: 'ws-1',
  },
};

test('setup', { timeout: 10_000 }, async (t) => {
  await t.test('creates, provisions and keys a workspace named for the run, attempt and job', async (t) => {
    const calls = fakeNams(t, {
      'POST /v1/workspaces': [created],
      'POST /v1/workspace/provision': [active],
      'POST /v1/auth/api-keys': [keyed],
    });
    const result = await run(['setup']);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(calls.map((c) => `${c.method} ${c.path}`), [
      'POST /v1/workspaces', 'POST /v1/workspace/provision', 'POST /v1/auth/api-keys',
    ]);
    for (const call of calls) assert.equal(call.headers.get('authorization'), `Bearer ${ADMIN_KEY}`);
    assert.deepEqual(calls[0].body, { name: 'sdk-e2e-4277-2-python' });
    assert.equal(calls[1].headers.get('x-workspace-id'), 'ws-1');
    assert.deepEqual(calls[2].body, { label: 'sdk-e2e-4277-2-python', category: 'workspace', workspaceId: 'ws-1' });
    assert.deepEqual(result.outputs, { 'workspace-id': 'ws-1', 'key-id': 'key-1' });
    assert.equal(result.githubEnv, `MEMORY_API_KEY=${WORKSPACE_KEY}\n`);
  });

  await t.test('refuses a workspace ID from NAMS that is not plain text, before it reaches an output', async (t) => {
    const calls = fakeNams(t, {
      'POST /v1/workspaces': [{ status: 201, body: { ...created.body, id: 'ws-1\nkey-id=key-admin' } }],
    });
    const result = await run(['setup']);

    assert.equal(result.code, 1);
    assert.equal(calls.length, 1);
    assert.deepEqual(result.outputs, {});
    assert.match(result.stderr, /NAMS returned the workspace ID "ws-1\\nkey-id=key-admin" for sdk-e2e-4277-2-python/);
  });

  await t.test('refuses a key ID from NAMS that is not plain text, before it reaches an output', async (t) => {
    fakeNams(t, {
      'POST /v1/workspaces': [created],
      'POST /v1/workspace/provision': [active],
      'POST /v1/auth/api-keys': [{ status: 201, body: { ...keyed.body, id: 'key-1\nworkspace-id=ws-other' } }],
    });
    const result = await run(['setup']);

    assert.equal(result.code, 1);
    assert.deepEqual(result.outputs, { 'workspace-id': 'ws-1' });
    assert.equal(result.githubEnv, '');
    assert.ok(!result.stdout.includes(WORKSPACE_KEY));
    assert.match(result.stderr, /NAMS returned the key ID "key-1\\nworkspace-id=ws-other"/);
  });

  await t.test('calls provision again while NAMS answers 202, then creates the key', async (t) => {
    const calls = fakeNams(t, {
      'POST /v1/workspaces': [created],
      'POST /v1/workspace/provision': [stillStarting, stillStarting, active],
      'POST /v1/auth/api-keys': [keyed],
    });
    const result = await run(['setup']);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(calls.map((c) => c.path), [
      '/v1/workspaces', '/v1/workspace/provision', '/v1/workspace/provision', '/v1/workspace/provision',
      '/v1/auth/api-keys',
    ]);
    assert.match(result.stdout, /still starting/);
  });

  await t.test('stops calling provision after its time limit, and keeps the workspace ID for teardown', async (t) => {
    t.mock.timers.enable({ apis: ['Date'] });
    const calls = fakeNams(t, {
      'POST /v1/workspaces': [created],
      // Each call uses up the server's request budget before it answers 202.
      'POST /v1/workspace/provision': () => {
        t.mock.timers.tick(50_000);
        return stillStarting;
      },
    });
    const result = await run(['setup']);

    assert.equal(result.code, 1);
    assert.match(result.stderr, /sdk-e2e-4277-2-python \(ws-1\) was not provisioned within 5 minutes/);
    assert.equal(calls.filter((c) => c.path === '/v1/workspace/provision').length, 6);
    assert.ok(!calls.some((c) => c.path === '/v1/auth/api-keys'));
    assert.deepEqual(result.outputs, { 'workspace-id': 'ws-1' });
    assert.equal(result.githubEnv, '');
  });

  await t.test('says so when the account is at its workspace limit', async (t) => {
    const calls = fakeNams(t, {
      'POST /v1/workspaces': [{
        status: 403,
        body: {
          error: 'workspace_limit_reached',
          message: 'You have reached the limit of 30 managed workspaces.',
          limit: 30,
          current: 30,
        },
      }],
    });
    const result = await run(['setup']);

    assert.equal(result.code, 1);
    assert.match(result.stderr, /the account is at its limit of managed workspaces \(30 of 30\)/);
    assert.match(result.stderr, /E2E Sweep/);
    assert.equal(calls.length, 1);
    assert.deepEqual(result.outputs, {});
  });

  await t.test('masks the workspace key before it exports it', async (t) => {
    fakeNams(t, {
      'POST /v1/workspaces': [created],
      'POST /v1/workspace/provision': [active],
      'POST /v1/auth/api-keys': [keyed],
    });
    const result = await run(['setup']);

    assert.equal(result.code, 0, result.stderr);
    const withKey = result.writes.filter((w) => w.text.includes(WORKSPACE_KEY));
    assert.deepEqual(withKey.map((w) => w.text), [`::add-mask::${WORKSPACE_KEY}\n`]);
    assert.ok(!withKey[0].githubEnv.includes(WORKSPACE_KEY), 'the key was in GITHUB_ENV before the mask');
    assert.ok(result.githubEnv.includes(WORKSPACE_KEY));
  });

  await t.test('reports why provisioning failed on one line, without the admin key', async (t) => {
    fakeNams(t, {
      'POST /v1/workspaces': [created],
      'POST /v1/workspace/provision': [{
        status: 503,
        body: { error: 'no_capacity', message: `No capacity for ${ADMIN_KEY}.\n::warning::not from the script` },
      }],
    });
    const result = await run(['setup']);

    assert.equal(result.code, 1);
    assert.equal(result.stderr,
      'E2E workspace setup failed: POST /workspace/provision failed: HTTP 503: no_capacity: '
      + 'No capacity for [REDACTED]. ::warning::not from the script\n');
    assert.deepEqual(result.outputs, { 'workspace-id': 'ws-1' });
  });

  for (const [what, env, reason] of [
    ['without an endpoint, so it never falls back to production', { MEMORY_ENDPOINT: '' }, /MEMORY_ENDPOINT is required/],
    ['without the admin key', { MEMORY_ADMIN_API_KEY: ' ' }, /MEMORY_ADMIN_API_KEY is required/],
    ['for a job whose workspace the sweep would never delete', { GITHUB_JOB: 'TypeScript_e2e' },
      /sdk-e2e-4277-2-TypeScript_e2e is not a name that the E2E sweep deletes/],
    ['without a run ID', { GITHUB_RUN_ID: '' }, /sdk-e2e--2-python is not a name that the E2E sweep deletes/],
  ]) {
    await t.test(`stops before any request ${what}`, async (t) => {
      const calls = fakeNams(t, {});
      const result = await run(['setup'], env);
      assert.equal(result.code, 1);
      assert.match(result.stderr, reason);
      assert.equal(calls.length, 0);
    });
  }
});

test('teardown', { timeout: 10_000 }, async (t) => {
  await t.test('revokes the workspace key and deletes the workspace', async (t) => {
    const calls = fakeNams(t, {
      'DELETE /v1/auth/api-keys/key-1': [{ body: { status: 'revoked' } }],
      'DELETE /v1/workspace': [{ body: { status: 'deleted' } }],
    });
    const result = await run(['teardown'], { E2E_WORKSPACE_ID: 'ws-1', E2E_KEY_ID: 'key-1' });

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(calls.map((c) => `${c.method} ${c.path}`), [
      'DELETE /v1/auth/api-keys/key-1', 'DELETE /v1/workspace',
    ]);
    for (const call of calls) assert.equal(call.headers.get('authorization'), `Bearer ${ADMIN_KEY}`);
    assert.equal(calls[1].headers.get('x-workspace-id'), 'ws-1');
    assert.match(result.stdout, /Revoked workspace key key-1/);
    assert.match(result.stdout, /Deleted workspace ws-1/);
  });

  await t.test('after a setup that stopped before the key, deletes only the workspace', async (t) => {
    const calls = fakeNams(t, { 'DELETE /v1/workspace': [{ body: { status: 'deleted' } }] });
    const result = await run(['teardown'], { E2E_WORKSPACE_ID: 'ws-1', E2E_KEY_ID: '' });

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(calls.map((c) => `${c.method} ${c.path}`), ['DELETE /v1/workspace']);
    assert.match(result.stdout, /No workspace key was created/);
    assert.match(result.stdout, /Deleted workspace ws-1/);
  });

  await t.test('after a setup that created nothing, makes no request and passes', async (t) => {
    const calls = fakeNams(t, {});
    const result = await run(['teardown'], { E2E_WORKSPACE_ID: '', E2E_KEY_ID: '' });

    assert.equal(result.code, 0, result.stderr);
    assert.equal(calls.length, 0);
    assert.match(result.stdout, /No workspace was created/);
  });

  await t.test('passes when NAMS refuses, and names what it left behind', async (t) => {
    const calls = fakeNams(t, {
      'DELETE /v1/auth/api-keys/key-1': [{ status: 500, body: { error: 'Internal error' } }],
      'DELETE /v1/workspace': [{ status: 409, body: { code: 'copy_in_progress', error: 'a database copy is running' } }],
    });
    const result = await run(['teardown'], { E2E_WORKSPACE_ID: 'ws-1', E2E_KEY_ID: 'key-1' });

    assert.equal(result.code, 0, result.stderr);
    assert.equal(calls.length, 2);
    assert.match(result.stdout,
      /^::warning title=E2E workspace left behind::Could not revoke workspace key key-1: DELETE \/auth\/api-keys\/key-1 failed: HTTP 500: Internal error\. The E2E sweep revokes it later\./m);
    assert.match(result.stdout,
      /^::warning title=E2E workspace left behind::Could not delete workspace ws-1: DELETE \/workspace failed: HTTP 409: a database copy is running\. The E2E sweep deletes it later\./m);
  });

  await t.test('counts a key or workspace that is already gone as removed', async (t) => {
    fakeNams(t, {
      'DELETE /v1/auth/api-keys/key-1': [{ status: 404, body: { error: 'Key not found' } }],
      'DELETE /v1/workspace': [{ status: 404, body: { error: 'workspace not found' } }],
    });
    const result = await run(['teardown'], { E2E_WORKSPACE_ID: 'ws-1', E2E_KEY_ID: 'key-1' });

    assert.equal(result.code, 0, result.stderr);
    assert.doesNotMatch(result.stdout, /::warning/);
    assert.match(result.stdout, /The workspace key key-1 was already gone/);
    assert.match(result.stdout, /The workspace ws-1 was already gone/);
  });
});

const MINUTE = 60_000;
const ago = (ms) => new Date(Date.now() - ms).toISOString();
const DAY_OLD = ago(24 * 60 * MINUTE);

// An account's workspaces and keys behind the fake NAMS. `failing` lists the
// IDs whose delete NAMS refuses.
function fakeAccount(t, { workspaces = [], keys = [], failing = [] }) {
  const routes = {
    'GET /v1/users/me/workspaces': () => ({
      body: {
        workspaces: workspaces.map(({ id, name, role = 'owner' }) => ({
          id, name, role, status: 'active', dbMode: 'managed',
        })),
      },
    }),
    'GET /v1/workspace': (call) => {
      const workspace = workspaces.find((w) => w.id === call.headers.get('x-workspace-id'));
      if (workspace.deletedMeanwhile) return { status: 404, body: { error: 'workspace not found' } };
      if (workspace.lookupFails) return { status: 500, body: { error: 'Internal error' } };
      const { id, name, createdAt } = workspace;
      return { body: { id, name, createdAt, status: 'active', dbMode: 'managed', plan: 'free' } };
    },
    'DELETE /v1/workspace': (call) => (failing.includes(call.headers.get('x-workspace-id'))
      ? { status: 503, body: { error: 'database_delete_failed', message: 'Try again in a moment.' } }
      : { body: { status: 'deleted' } }),
    'GET /v1/auth/api-keys': () => ({ body: { keys } }),
  };
  for (const key of keys) {
    routes[`DELETE /v1/auth/api-keys/${key.id}`] = () => (failing.includes(key.id)
      ? { status: 500, body: { error: 'Internal error' } }
      : { body: { status: 'revoked' } });
  }
  const calls = fakeNams(t, routes);
  return {
    calls,
    looked: () => calls.filter((c) => c.method === 'GET' && c.path === '/v1/workspace')
      .map((c) => c.headers.get('x-workspace-id')),
    deleted: () => calls.filter((c) => c.method === 'DELETE' && c.path === '/v1/workspace')
      .map((c) => c.headers.get('x-workspace-id')),
    revoked: () => calls.filter((c) => c.method === 'DELETE' && c.path.startsWith('/v1/auth/api-keys/'))
      .map((c) => c.path.split('/').pop()),
  };
}

const CI_NAMES = ['sdk-e2e-4277-1-python', 'sdk-e2e-1-12-typescript-ontology'];
const LOOKALIKE_NAMES = [
  'sdk-e2e',
  'sdk-e2e-4277-1-',
  'sdk-e2e--1-python',
  'sdk-e2e-4277--python',
  'sdk-e2e-4277-python',
  'sdk-e2e-abc-1-python',
  'sdk-e2e-4277-1-Python',
  'SDK-E2E-4277-1-python',
  'sdk_e2e-4277-1-python',
  'sdk-e2e-4277-1-python_2',
  'sdk-e2e-4277-1-python/x',
  'my-sdk-e2e-4277-1-python',
  ' sdk-e2e-4277-1-python',
  'sdk-e2e-4277-1-python ',
  'sdk-e2e-4277-1-python\n',
  'sdk-e2e-\u0664\u0662-1-python',
  'development-smoke-tests',
];

test('sweep', { timeout: 10_000 }, async (t) => {
  await t.test('deletes old CI workspaces, and never looks at a workspace whose name only resembles one', async (t) => {
    const account = fakeAccount(t, {
      workspaces: [
        ...[...CI_NAMES, ...LOOKALIKE_NAMES].map((name, i) => ({ id: `ws-${i}`, name, createdAt: DAY_OLD })),
        // Shared with this account by someone else.
        { id: 'ws-member', name: 'sdk-e2e-4277-1-go', role: 'member', createdAt: DAY_OLD },
      ],
    });
    const result = await run(['sweep']);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(account.looked(), ['ws-0', 'ws-1']);
    assert.deepEqual(account.deleted(), ['ws-0', 'ws-1']);
    assert.match(result.stdout, /Deleted workspace sdk-e2e-4277-1-python \(ws-0\)/);
    assert.match(result.stdout, /Kept workspace sdk-e2e-4277-1-go \(ws-member\): the account is not its owner/);
  });

  await t.test('keeps a CI workspace that an e2e job may still be using', async (t) => {
    const e2eWorkflow = readFileSync(join(__dirname, '..', 'workflows', 'e2e.yml'), 'utf8');
    // A job without timeout-minutes may run for GitHub's default of 6 hours.
    const jobs = e2eWorkflow.split(/^jobs:$/m)[1].split(/^  (?=[a-z0-9_-]+:$)/m).filter((job) => /^    runs-on:/m.test(job));
    assert.ok(jobs.length >= 8);
    for (const job of jobs) assert.match(job, /^    timeout-minutes: \d+$/m, `no timeout-minutes in job ${job.split(':')[0]}`);
    const longestJob = Math.max(...[...e2eWorkflow.matchAll(/timeout-minutes:\s*(\d+)/g)].map((m) => Number(m[1])));
    const margin = 30;
    const account = fakeAccount(t, {
      workspaces: [
        { id: 'ws-old', name: 'sdk-e2e-1-1-go', createdAt: DAY_OLD },
        { id: 'ws-longest-job', name: 'sdk-e2e-2-1-go', createdAt: ago((longestJob + margin - 1) * MINUTE) },
        { id: 'ws-new', name: 'sdk-e2e-3-1-go', createdAt: ago(MINUTE) },
        { id: 'ws-future', name: 'sdk-e2e-4-1-go', createdAt: ago(-60 * MINUTE) },
        { id: 'ws-undated', name: 'sdk-e2e-5-1-go' },
        { id: 'ws-unreadable', name: 'sdk-e2e-6-1-go', createdAt: 'yesterday' },
      ],
    });
    const result = await run(['sweep']);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(account.deleted(), ['ws-old']);
    assert.match(result.stdout, /Kept workspace sdk-e2e-3-1-go \(ws-new\): created 1 min ago/);
    assert.match(result.stdout, /Kept workspace sdk-e2e-5-1-go \(ws-undated\): NAMS gave no creation time/);
    assert.match(result.stdout, /Kept workspace sdk-e2e-6-1-go \(ws-unreadable\): NAMS gave no creation time/);
  });

  await t.test('passes over a workspace that its job deleted after the sweep listed it', async (t) => {
    const account = fakeAccount(t, {
      workspaces: [
        { id: 'ws-done', name: 'sdk-e2e-1-1-go', deletedMeanwhile: true },
        { id: 'ws-old', name: 'sdk-e2e-2-1-go', createdAt: DAY_OLD },
      ],
    });
    const result = await run(['sweep']);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(account.deleted(), ['ws-old']);
    assert.match(result.stdout, /The workspace sdk-e2e-1-1-go \(ws-done\) was already gone/);
  });

  await t.test('leaves alone a workspace or key whose ID from NAMS is not plain text', async (t) => {
    const account = fakeAccount(t, {
      workspaces: [
        { id: 'ws-1\n::error::injected', name: 'sdk-e2e-1-1-go', createdAt: DAY_OLD },
        { id: 'ws-2', name: 'sdk-e2e-2-1-go', createdAt: DAY_OLD },
      ],
      keys: [{ id: 'key-1\n::error::injected', label: 'sdk-e2e-1-1-go', workspaceId: 'ws-1', createdAt: DAY_OLD }],
    });
    const result = await run(['sweep']);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(account.looked(), ['ws-2']);
    assert.deepEqual(account.deleted(), ['ws-2']);
    assert.deepEqual(account.revoked(), []);
    assert.doesNotMatch(result.stdout, /^::error::injected/m);
    assert.match(result.stdout, /Kept workspace sdk-e2e-1-1-go: NAMS gave the ID "ws-1\\n::error::injected"/);
    assert.match(result.stdout, /Kept workspace key sdk-e2e-1-1-go: NAMS gave the ID "key-1\\n::error::injected"/);
  });

  await t.test('carries on past a workspace it cannot look up, and then fails', async (t) => {
    const account = fakeAccount(t, {
      workspaces: [
        { id: 'ws-a', name: 'sdk-e2e-1-1-go', lookupFails: true },
        { id: 'ws-b', name: 'sdk-e2e-2-1-go', createdAt: DAY_OLD },
      ],
      keys: [{ id: 'key-b', label: 'sdk-e2e-2-1-go', workspaceId: 'ws-b', createdAt: DAY_OLD }],
    });
    const result = await run(['sweep']);

    assert.equal(result.code, 1);
    assert.deepEqual(account.deleted(), ['ws-b']);
    assert.deepEqual(account.revoked(), ['key-b']);
    assert.match(result.stdout, /^::error title=E2E sweep::Could not look up workspace sdk-e2e-1-1-go \(ws-a\): GET \/workspace failed: HTTP 500/m);
  });

  await t.test('in a dry run, lists what it would delete and deletes nothing', async (t) => {
    const account = fakeAccount(t, {
      workspaces: [
        { id: 'ws-old', name: 'sdk-e2e-1-1-go', createdAt: DAY_OLD },
        { id: 'ws-shared', name: 'sdk-e2e', createdAt: DAY_OLD },
      ],
      keys: [{ id: 'key-old', label: 'sdk-e2e-1-1-go', workspaceId: 'ws-gone', createdAt: DAY_OLD }],
    });
    const result = await run(['sweep', '--dry-run']);

    assert.equal(result.code, 0, result.stderr);
    assert.ok(!account.calls.some((c) => c.method !== 'GET'));
    assert.match(result.stdout, /Would delete workspace sdk-e2e-1-1-go \(ws-old\)/);
    assert.match(result.stdout, /Would revoke workspace key sdk-e2e-1-1-go \(key-old\)/);
  });

  await t.test('revokes only old, unrevoked workspace keys of CI workspaces', async (t) => {
    const account = fakeAccount(t, {
      keys: [
        { id: 'key-ci', label: 'sdk-e2e-4277-1-python', workspaceId: 'ws-gone', createdAt: DAY_OLD },
        { id: 'key-revoked', label: 'sdk-e2e-4277-1-go', workspaceId: 'ws-1', createdAt: DAY_OLD, revokedAt: DAY_OLD },
        { id: 'key-admin', label: 'sdk-e2e-4277-1-java', workspaceId: '', createdAt: DAY_OLD },
        { id: 'key-new', label: 'sdk-e2e-4278-1-python', workspaceId: 'ws-2', createdAt: ago(MINUTE) },
        { id: 'key-undated', label: 'sdk-e2e-4279-1-python', workspaceId: 'ws-3' },
        ...LOOKALIKE_NAMES.map((label, i) => ({ id: `key-${i}`, label, workspaceId: `ws-${i}`, createdAt: DAY_OLD })),
      ],
    });
    const result = await run(['sweep']);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(account.revoked(), ['key-ci']);
    assert.match(result.stdout, /Revoked workspace key sdk-e2e-4277-1-python \(key-ci\)/);
  });

  await t.test('carries on past a refused delete, and then fails', async (t) => {
    const account = fakeAccount(t, {
      workspaces: [
        { id: 'ws-a', name: 'sdk-e2e-1-1-go', createdAt: DAY_OLD },
        { id: 'ws-b', name: 'sdk-e2e-2-1-go', createdAt: DAY_OLD },
      ],
      keys: [
        { id: 'key-a', label: 'sdk-e2e-1-1-go', workspaceId: 'ws-a', createdAt: DAY_OLD },
        { id: 'key-b', label: 'sdk-e2e-2-1-go', workspaceId: 'ws-b', createdAt: DAY_OLD },
      ],
      failing: ['ws-a', 'key-a'],
    });
    const result = await run(['sweep']);

    assert.equal(result.code, 1);
    assert.deepEqual(account.deleted(), ['ws-a', 'ws-b']);
    assert.deepEqual(account.revoked(), ['key-a', 'key-b']);
    assert.match(result.stdout, /^::error title=E2E sweep::Could not delete workspace sdk-e2e-1-1-go \(ws-a\): DELETE \/workspace failed: HTTP 503: database_delete_failed/m);
    assert.match(result.stdout, /^::error title=E2E sweep::Could not revoke workspace key sdk-e2e-1-1-go \(key-a\)/m);
    assert.match(result.stdout, /Deleted workspace sdk-e2e-2-1-go \(ws-b\)/);
    assert.match(result.stdout, /Revoked workspace key sdk-e2e-2-1-go \(key-b\)/);
  });
});
