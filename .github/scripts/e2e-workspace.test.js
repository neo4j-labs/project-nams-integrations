const assert = require('node:assert/strict');
const { readFileSync, rmSync, writeFileSync } = require('node:fs');
const { mkdtemp } = require('node:fs/promises');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');
const { main } = require('./e2e-workspace.js');

const ENDPOINT = 'https://nams.dev.example.test/v1';
const ADMIN_KEY = 'nams_admin_test_key';
const PASSPHRASE = 'test passphrase for e2e keys';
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
    if (reply.status === 204) return new Response(null, { status: 204 });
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
      E2E_KEY_PASSPHRASE: PASSPHRASE,
      GITHUB_RUN_ID: '4277',
      GITHUB_RUN_ATTEMPT: '2',
      GITHUB_JOB: 'mint',
      ...files,
      ...env,
    },
    stdout,
    stderr: { write(text) { stderr += text; return true; } },
  });
  const outputFile = readFileSync(files.GITHUB_OUTPUT, 'utf8');
  const outputs = Object.fromEntries(outputFile
    .split('\n').filter(Boolean).map((line) => line.split(/=(.*)/s).slice(0, 2)));
  const githubEnv = readFileSync(files.GITHUB_ENV, 'utf8');
  rmSync(dir, { recursive: true });
  return {
    code, stdout: writes.map((w) => w.text).join(''), stderr, writes, githubEnv, outputs, outputFile,
  };
}

const workspace = (name, extra = {}) => ({
  id: `ws-${name.replace(/^sdk-e2e-/, '')}`, name, role: 'owner', status: 'active', dbMode: 'managed', ...extra,
});
const listed = (...workspaces) => ({ body: { workspaces } });
const minted = (id, label, workspaceId, key = WORKSPACE_KEY) => ({
  status: 201, body: { id, key, label, category: 'workspace', workspaceId },
});

test('mint', { timeout: 10_000 }, async (t) => {
  await t.test('finds the job\'s workspace by its exact name and mints a workspace key for this run', async (t) => {
    const calls = fakeNams(t, {
      'GET /v1/users/me/workspaces': [listed(
        workspace('sdk-e2e-python-old'),
        workspace('sdk-e2e-python'),
        workspace('sdk-e2e-pythons'),
      )],
      'POST /v1/auth/api-keys': [minted('key-1', 'sdk-e2e-4277-2-python', 'ws-python')],
    });
    const result = await run(['mint'], { E2E_JOBS: 'python' });

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(calls.map((c) => `${c.method} ${c.path}`), [
      'GET /v1/users/me/workspaces', 'POST /v1/auth/api-keys',
    ]);
    for (const call of calls) assert.equal(call.headers.get('authorization'), `Bearer ${ADMIN_KEY}`);
    assert.deepEqual(calls[1].body, { label: 'sdk-e2e-4277-2-python', category: 'workspace', workspaceId: 'ws-python' });
    assert.equal(result.outputs['python-key-id'], 'key-1');
    assert.match(result.outputs['python-key'], /^\S+$/);
  });

  await t.test('keeps the plaintext key out of the log and the outputs file', async (t) => {
    fakeNams(t, {
      'GET /v1/users/me/workspaces': [listed(workspace('sdk-e2e-python'), workspace('sdk-e2e-go'))],
      'POST /v1/auth/api-keys': [
        minted('key-1', 'sdk-e2e-4277-2-python', 'ws-python', `${WORKSPACE_KEY}_python`),
        minted('key-2', 'sdk-e2e-4277-2-go', 'ws-go', `${WORKSPACE_KEY}_go`),
      ],
    });
    const result = await run(['mint'], { E2E_JOBS: 'python go' });

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(Object.keys(result.outputs).sort(), ['go-key', 'go-key-id', 'python-key', 'python-key-id']);
    for (const text of [result.stdout, result.stderr, result.outputFile, result.githubEnv]) {
      assert.ok(!text.includes(WORKSPACE_KEY));
    }
  });

  await t.test('creates and provisions the workspace when the account owns none of that name', async (t) => {
    const calls = fakeNams(t, {
      // Shared with this account by someone else.
      'GET /v1/users/me/workspaces': [listed(workspace('sdk-e2e-python', { id: 'ws-theirs', role: 'member' }))],
      'POST /v1/workspaces': [{ status: 201, body: { id: 'ws-new', name: 'sdk-e2e-python', status: 'pending' } }],
      'POST /v1/workspace/provision': [{ body: { status: 'active', adopted: false } }],
      'POST /v1/auth/api-keys': [minted('key-1', 'sdk-e2e-4277-2-python', 'ws-new')],
    });
    const result = await run(['mint'], { E2E_JOBS: 'python' });

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(calls.map((c) => `${c.method} ${c.path}`), [
      'GET /v1/users/me/workspaces', 'POST /v1/workspaces', 'POST /v1/workspace/provision', 'POST /v1/auth/api-keys',
    ]);
    assert.deepEqual(calls[1].body, { name: 'sdk-e2e-python' });
    assert.equal(calls[2].headers.get('x-workspace-id'), 'ws-new');
    assert.equal(calls[3].body.workspaceId, 'ws-new');
    assert.match(result.stdout, /Created workspace sdk-e2e-python \(ws-new\)/);
  });

  await t.test('uses the workspace that NAMS names when the name is already taken', async (t) => {
    const calls = fakeNams(t, {
      // Another run created it after this one listed the workspaces.
      'GET /v1/users/me/workspaces': [listed()],
      'POST /v1/workspaces': [{ status: 409, body: { error: 'name_taken', existing_workspace_id: 'ws-python' } }],
      'POST /v1/workspace/provision': [{ body: { status: 'active', adopted: true } }],
      'POST /v1/auth/api-keys': [minted('key-1', 'sdk-e2e-4277-2-python', 'ws-python')],
    });
    const result = await run(['mint'], { E2E_JOBS: 'python' });

    assert.equal(result.code, 0, result.stderr);
    assert.equal(calls[2].headers.get('x-workspace-id'), 'ws-python');
    assert.equal(calls[3].body.workspaceId, 'ws-python');
    assert.equal(result.outputs['python-key-id'], 'key-1');
  });

  await t.test('says so when the name is taken but NAMS names no workspace', async (t) => {
    fakeNams(t, {
      'GET /v1/users/me/workspaces': [listed()],
      'POST /v1/workspaces': [{
        status: 409,
        body: { error: 'name_taken', message: 'You already have a workspace named "sdk-e2e-python". Choose a different name.' },
      }],
    });
    const result = await run(['mint'], { E2E_JOBS: 'python' });

    assert.equal(result.code, 1);
    assert.match(result.stderr,
      /sdk-e2e-python: NAMS says the name is taken, but no workspace of the account has it; a deleted workspace may still hold it\./);
    assert.deepEqual(result.outputs, {});
  });

  const stillStarting = {
    status: 202,
    body: { status: 'provisioning', retry: true, message: 'The database is still starting. Call again to continue.' },
  };

  await t.test('provisions a workspace that dev archived, calling again while NAMS answers 202', async (t) => {
    const calls = fakeNams(t, {
      'GET /v1/users/me/workspaces': [listed(workspace('sdk-e2e-python', { status: 'deprovisioned' }))],
      'POST /v1/workspace/provision': [stillStarting, stillStarting, { body: { status: 'active', adopted: false } }],
      'POST /v1/auth/api-keys': [minted('key-1', 'sdk-e2e-4277-2-python', 'ws-python')],
    });
    const result = await run(['mint'], { E2E_JOBS: 'python' });

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(calls.map((c) => c.path), [
      '/v1/users/me/workspaces',
      '/v1/workspace/provision', '/v1/workspace/provision', '/v1/workspace/provision',
      '/v1/auth/api-keys',
    ]);
    assert.match(result.stdout, /sdk-e2e-python is deprovisioned; provisioning it/);
    assert.match(result.stdout, /The database of sdk-e2e-python is still starting \(HTTP 202\)/);
  });

  await t.test('stops calling provision after its time limit', async (t) => {
    t.mock.timers.enable({ apis: ['Date'] });
    const calls = fakeNams(t, {
      'GET /v1/users/me/workspaces': [listed(workspace('sdk-e2e-python', { status: 'deprovisioned' }))],
      // Each call uses up the server's request budget before it answers 202.
      'POST /v1/workspace/provision': () => {
        t.mock.timers.tick(50_000);
        return stillStarting;
      },
    });
    const result = await run(['mint'], { E2E_JOBS: 'python' });

    assert.equal(result.code, 1);
    assert.match(result.stderr,
      /sdk-e2e-python: the workspace ws-python was not provisioned within 5 minutes; NAMS still answered 202\./);
    assert.equal(calls.filter((c) => c.path === '/v1/workspace/provision').length, 6);
    assert.ok(!calls.some((c) => c.path === '/v1/auth/api-keys'));
    assert.deepEqual(result.outputs, {});
  });

  await t.test('mints the keys of the other jobs when one job fails, and then fails', async (t) => {
    fakeNams(t, {
      'GET /v1/users/me/workspaces': [listed(
        workspace('sdk-e2e-python', { status: 'deprovisioned' }),
        workspace('sdk-e2e-go'),
      )],
      'POST /v1/workspace/provision': [{
        status: 503,
        body: { error: 'no_capacity', message: `No capacity for ${ADMIN_KEY}.\n::warning::not from the script` },
      }],
      'POST /v1/auth/api-keys': [minted('key-2', 'sdk-e2e-4277-2-go', 'ws-go')],
    });
    const result = await run(['mint'], { E2E_JOBS: 'python go' });

    assert.equal(result.code, 1);
    assert.equal(result.stderr,
      'E2E mint failed for sdk-e2e-python: POST /workspace/provision failed: HTTP 503: no_capacity: '
      + 'No capacity for [REDACTED]. ::warning::not from the script\n');
    assert.deepEqual(Object.keys(result.outputs).sort(), ['go-key', 'go-key-id']);
  });

  await t.test('puts the ID of a key it cannot use in the outputs, so that revoke removes the key', async (t) => {
    fakeNams(t, {
      'GET /v1/users/me/workspaces': [listed(workspace('sdk-e2e-python'))],
      'POST /v1/auth/api-keys': [minted('key-1', 'sdk-e2e-4277-2-python', 'ws-python', 'nams_two\nlines')],
    });
    const result = await run(['mint'], { E2E_JOBS: 'python' });

    assert.equal(result.code, 1);
    assert.match(result.stderr, /sdk-e2e-python: POST \/auth\/api-keys returned key key-1 without a usable key\./);
    assert.deepEqual(result.outputs, { 'python-key-id': 'key-1' });
    assert.ok(!result.stderr.includes('nams_two'));
  });

  for (const [what, routes, reason] of [
    ['a workspace ID from the list', {
      'GET /v1/users/me/workspaces': [listed(workspace('sdk-e2e-python', { id: 'ws-1\npython-key-id=key-admin' }))],
    }, /NAMS returned the workspace ID "ws-1\\npython-key-id=key-admin" for sdk-e2e-python/],
    ['the ID of the workspace that holds the name', {
      'GET /v1/users/me/workspaces': [listed()],
      'POST /v1/workspaces': [{ status: 409, body: { error: 'name_taken', existing_workspace_id: 'ws-1\n::error::x' } }],
    }, /NAMS returned the workspace ID "ws-1\\n::error::x" for sdk-e2e-python/],
    ['a key ID', {
      'GET /v1/users/me/workspaces': [listed(workspace('sdk-e2e-python'))],
      'POST /v1/auth/api-keys': [minted('key-1\npython-key=x', 'sdk-e2e-4277-2-python', 'ws-python')],
    }, /NAMS returned the key ID "key-1\\npython-key=x" for sdk-e2e-4277-2-python/],
  ]) {
    await t.test(`refuses ${what} that is not plain text, before it reaches an output or a header`, async (t) => {
      const calls = fakeNams(t, routes);
      const result = await run(['mint'], { E2E_JOBS: 'python' });

      assert.equal(result.code, 1);
      assert.match(result.stderr, reason);
      assert.deepEqual(result.outputs, {});
      assert.ok(!calls.some((c) => c.path === '/v1/workspace/provision'));
    });
  }

  for (const [what, env, reason] of [
    ['without an endpoint, so it never falls back to production', { MEMORY_ENDPOINT: '' }, /MEMORY_ENDPOINT is required/],
    ['without the admin key', { MEMORY_ADMIN_API_KEY: ' ' }, /MEMORY_ADMIN_API_KEY is required/],
    ['without the passphrase', { E2E_KEY_PASSPHRASE: '' }, /E2E_KEY_PASSPHRASE is required/],
    ['for a job whose key the sweep would never revoke', { E2E_JOBS: 'python TypeScript_e2e' },
      /sdk-e2e-4277-2-TypeScript_e2e is not a label that the E2E sweep revokes/],
    ['without a run ID', { GITHUB_RUN_ID: '' }, /sdk-e2e--2-python is not a label that the E2E sweep revokes/],
  ]) {
    await t.test(`stops before any request ${what}`, async (t) => {
      const calls = fakeNams(t, {});
      const result = await run(['mint'], { E2E_JOBS: 'python', ...env });

      assert.equal(result.code, 1);
      assert.match(result.stderr, reason);
      assert.equal(calls.length, 0);
    });
  }

  await t.test('mints nothing when no e2e job runs', async (t) => {
    const calls = fakeNams(t, {});
    const result = await run(['mint'], { E2E_JOBS: ' ' });

    assert.equal(result.code, 0, result.stderr);
    assert.equal(calls.length, 0);
    assert.match(result.stdout, /No e2e job runs, so there is no key to mint\./);
  });
});

// Mints a key for one job, as the mint job does, and returns its outputs.
async function mintedFor(t, job, env = {}) {
  const label = `sdk-e2e-4277-${env.GITHUB_RUN_ATTEMPT ?? '2'}-${job}`;
  fakeNams(t, {
    'GET /v1/users/me/workspaces': [listed(workspace(`sdk-e2e-${job}`))],
    'POST /v1/auth/api-keys': [minted('key-1', label, `ws-${job}`)],
  });
  const result = await run(['mint'], { E2E_JOBS: job, ...env });
  assert.equal(result.code, 0, result.stderr);
  return result.outputs;
}

// The env of a test job's unlock step, which has no admin key.
const testJob = (job, encrypted, env = {}) => ({
  MEMORY_ADMIN_API_KEY: '', GITHUB_JOB: job, E2E_KEY: encrypted, ...env,
});

test('unlock', { timeout: 10_000 }, async (t) => {
  await t.test('decrypts the key that mint encrypted, and exports it as MEMORY_API_KEY', async (t) => {
    const outputs = await mintedFor(t, 'python');
    const calls = fakeNams(t, {});
    const result = await run(['unlock'], testJob('python', outputs['python-key']));

    assert.equal(result.code, 0, result.stderr);
    assert.equal(result.githubEnv, `MEMORY_API_KEY=${WORKSPACE_KEY}\n`);
    assert.equal(calls.length, 0);
  });

  await t.test('masks the key before it exports it, and writes it nowhere else', async (t) => {
    const outputs = await mintedFor(t, 'python');
    const result = await run(['unlock'], testJob('python', outputs['python-key']));

    assert.equal(result.code, 0, result.stderr);
    const withKey = result.writes.filter((w) => w.text.includes(WORKSPACE_KEY));
    assert.deepEqual(withKey.map((w) => w.text), [`::add-mask::${WORKSPACE_KEY}\n`]);
    assert.ok(!withKey[0].githubEnv.includes(WORKSPACE_KEY), 'the key was in GITHUB_ENV before the mask');
    assert.ok(!result.stderr.includes(WORKSPACE_KEY));
    assert.equal(result.outputFile, '');
  });

  for (const [what, mintEnv, unlockEnv, reason] of [
    ['minted for an earlier run attempt', { GITHUB_RUN_ATTEMPT: '1' }, {},
      /E2E_KEY holds the key for sdk-e2e-4277-1-python, and this job is sdk-e2e-4277-2-python\. The revoke job of run attempt 1 has revoked it: re-run all jobs, not only the failed ones\./],
    ['minted for another job', {}, { GITHUB_JOB: 'go' },
      /E2E_KEY holds the key for sdk-e2e-4277-2-python, and this job is sdk-e2e-4277-2-go\.$/m],
    ['with another passphrase', {}, { E2E_KEY_PASSPHRASE: 'another passphrase' },
      /Could not decrypt E2E_KEY with E2E_KEY_PASSPHRASE\./],
    ['whose label was changed', { GITHUB_RUN_ATTEMPT: '1' }, { relabel: true },
      /Could not decrypt E2E_KEY with E2E_KEY_PASSPHRASE\./],
    ['that is not there', {}, { E2E_KEY: '' }, /E2E_KEY is required/],
  ]) {
    await t.test(`refuses a key ${what}, and exports nothing`, async (t) => {
      const outputs = await mintedFor(t, 'python', mintEnv);
      const { relabel, ...env } = unlockEnv;
      const encrypted = relabel
        ? outputs['python-key'].replace('sdk-e2e-4277-1-python', 'sdk-e2e-4277-2-python')
        : outputs['python-key'];
      const result = await run(['unlock'], testJob('python', encrypted, env));

      assert.equal(result.code, 1);
      assert.match(result.stderr, reason);
      assert.equal(result.githubEnv, '');
      assert.ok(!result.stdout.includes(WORKSPACE_KEY));
    });
  }
});

const wiped = (status, messages = 0) => ({ body: { status, deleted: { messages, conversations: 0, entities: 0 } } });

test('wipe', { timeout: 10_000 }, async (t) => {
  await t.test('deletes all memory of the job\'s workspace with its own key, again while NAMS answers incomplete', async (t) => {
    const calls = fakeNams(t, {
      'DELETE /v1/memory/all': [wiped('incomplete', 500), wiped('incomplete', 500), wiped('deleted', 12)],
    });
    const result = await run(['wipe'], { MEMORY_ADMIN_API_KEY: '', MEMORY_API_KEY: WORKSPACE_KEY, GITHUB_JOB: 'python' });

    assert.equal(result.code, 0, result.stderr);
    assert.equal(calls.length, 3);
    for (const call of calls) {
      assert.equal(call.headers.get('authorization'), `Bearer ${WORKSPACE_KEY}`);
      assert.equal(call.headers.get('x-workspace-id'), null);
    }
    assert.match(result.stdout, /Deleted all memory of the job's workspace \(3 calls\)\./);
  });

  await t.test('stops after its time limit while NAMS still answers incomplete', async (t) => {
    t.mock.timers.enable({ apis: ['Date'] });
    const calls = fakeNams(t, {
      'DELETE /v1/memory/all': () => {
        t.mock.timers.tick(50_000);
        return wiped('incomplete', 500);
      },
    });
    const result = await run(['wipe'], { MEMORY_ADMIN_API_KEY: '', MEMORY_API_KEY: WORKSPACE_KEY, GITHUB_JOB: 'python' });

    assert.equal(result.code, 1);
    assert.equal(calls.length, 12);
    assert.match(result.stderr,
      /The memory of the job's workspace was not deleted within 10 minutes \(12 calls\); NAMS still answered incomplete\./);
  });
});

const ontology = (id, name, extra = {}) => ({
  id, name, is_system: false, is_active: false, current_revision: 1, ...extra,
});

test('reset-ontology', { timeout: 10_000 }, async (t) => {
  await t.test('activates the newest nams-default version and deletes the workspace\'s own ontologies', async (t) => {
    const calls = fakeNams(t, {
      'GET /v1/ontologies': [{
        body: {
          ontologies: [
            ontology('onto-default', 'nams-default', { is_system: true, current_revision: 3 }),
            ontology('onto-conservation', 'conservation', { is_system: true }),
            // Left by a run that was cancelled before its cleanup.
            ontology('onto-clone', 'conservation-clone', { is_active: true, current_revision: 2 }),
            ontology('onto-other', 'another-clone'),
          ],
        },
      }],
      'GET /v1/ontologies/onto-default': [{
        body: {
          record: { id: 'onto-default', name: 'nams-default', is_system: true },
          versions: [
            { id: 'ov-default-2', revision: 2 }, { id: 'ov-default-3', revision: 3 }, { id: 'ov-default-1', revision: 1 },
          ],
        },
      }],
      'POST /v1/ontologies/active': [{ body: { id: 'ov-default-3', ontology_id: 'onto-default', revision: 3 } }],
      'DELETE /v1/ontologies/onto-clone': [{ status: 204 }],
      'DELETE /v1/ontologies/onto-other': [{ status: 404, body: { error: 'ontology not found' } }],
    });
    const result = await run(['reset-ontology'], {
      MEMORY_ADMIN_API_KEY: '', MEMORY_API_KEY: WORKSPACE_KEY, GITHUB_JOB: 'typescript-ontology',
    });

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(calls.map((c) => `${c.method} ${c.path}`), [
      'GET /v1/ontologies',
      'GET /v1/ontologies/onto-default',
      'POST /v1/ontologies/active',
      'DELETE /v1/ontologies/onto-clone',
      'DELETE /v1/ontologies/onto-other',
    ]);
    for (const call of calls) assert.equal(call.headers.get('authorization'), `Bearer ${WORKSPACE_KEY}`);
    assert.deepEqual(calls[2].body, { version_id: 'ov-default-3' });
    assert.match(result.stdout, /Activated nams-default revision 3 \(ov-default-3\)\./);
    assert.match(result.stdout, /Deleted ontology conservation-clone \(onto-clone\)\./);
    assert.match(result.stdout, /The ontology another-clone \(onto-other\) was already gone\./);
  });

  await t.test('says so when NAMS has no nams-default template, and changes nothing', async (t) => {
    const calls = fakeNams(t, {
      'GET /v1/ontologies': [{ body: { ontologies: [ontology('onto-clone', 'nams-default', { is_active: true })] } }],
    });
    const result = await run(['reset-ontology'], {
      MEMORY_ADMIN_API_KEY: '', MEMORY_API_KEY: WORKSPACE_KEY, GITHUB_JOB: 'typescript-ontology',
    });

    assert.equal(result.code, 1);
    assert.equal(calls.length, 1);
    assert.match(result.stderr, /GET \/ontologies lists no system ontology named nams-default\./);
  });
});

test('revoke', { timeout: 10_000 }, async (t) => {
  await t.test('after a partial mint, revokes every key that mint created', async (t) => {
    fakeNams(t, {
      'GET /v1/users/me/workspaces': [listed(
        workspace('sdk-e2e-python'), workspace('sdk-e2e-go'), workspace('sdk-e2e-java', { status: 'error' }),
      )],
      'POST /v1/workspace/provision': [{ status: 503, body: { error: 'provisioning_failed' } }],
      'POST /v1/auth/api-keys': [
        minted('key-py', 'sdk-e2e-4277-2-python', 'ws-python', ''),
        minted('key-go', 'sdk-e2e-4277-2-go', 'ws-go'),
      ],
    });
    const mintResult = await run(['mint'], { E2E_JOBS: 'python go java' });
    assert.equal(mintResult.code, 1);
    // As e2e.yml passes them: one line per job, empty for a job without a key.
    const keyIds = ['python', 'go', 'java'].map((job) => mintResult.outputs[`${job}-key-id`] ?? '').join('\n');

    const calls = fakeNams(t, {
      'DELETE /v1/auth/api-keys/key-py': [{ body: { status: 'revoked' } }],
      'DELETE /v1/auth/api-keys/key-go': [{ body: { status: 'revoked' } }],
    });
    const result = await run(['revoke'], { E2E_KEY_IDS: keyIds, GITHUB_JOB: 'revoke' });

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(calls.map((c) => `${c.method} ${c.path}`), [
      'DELETE /v1/auth/api-keys/key-py', 'DELETE /v1/auth/api-keys/key-go',
    ]);
    for (const call of calls) assert.equal(call.headers.get('authorization'), `Bearer ${ADMIN_KEY}`);
    assert.match(result.stdout, /Revoked workspace key key-py\./);
    assert.match(result.stdout, /Revoked workspace key key-go\./);
  });

  await t.test('passes when NAMS refuses, and warns with the ID of each key it could not revoke', async (t) => {
    const calls = fakeNams(t, {
      'DELETE /v1/auth/api-keys/key-1': [{ status: 500, body: { error: 'Internal error' } }],
      'DELETE /v1/auth/api-keys/key-2': [{ status: 404, body: { error: 'Key not found' } }],
      'DELETE /v1/auth/api-keys/key-3': [{ body: { status: 'revoked' } }],
    });
    const result = await run(['revoke'], { E2E_KEY_IDS: 'key-1 key-2 key-3 ::error::x', GITHUB_JOB: 'revoke' });

    assert.equal(result.code, 0, result.stderr);
    assert.equal(calls.length, 3);
    assert.match(result.stdout,
      /^::warning title=E2E key left behind::Could not revoke workspace key key-1: DELETE \/auth\/api-keys\/key-1 failed: HTTP 500: Internal error\. The E2E Sweep revokes it later\.$/m);
    assert.match(result.stdout, /^The workspace key key-2 was already gone\.$/m);
    assert.match(result.stdout, /^Revoked workspace key key-3\.$/m);
    assert.match(result.stdout, /^::warning title=E2E key left behind::Could not revoke workspace key "::error::x": it is not plain text\./m);
    assert.doesNotMatch(result.stdout, /^::error::x/m);
  });

  await t.test('passes, and warns, when it cannot reach NAMS at all', async (t) => {
    const calls = fakeNams(t, {});
    const result = await run(['revoke'], { E2E_KEY_IDS: 'key-1', MEMORY_ENDPOINT: '', GITHUB_JOB: 'revoke' });

    assert.equal(result.code, 0, result.stderr);
    assert.equal(calls.length, 0);
    assert.match(result.stdout,
      /^::warning title=E2E key left behind::Could not revoke workspace keys key-1: MEMORY_ENDPOINT is required\. The E2E Sweep revokes them later\.$/m);
  });
});

const MINUTE = 60_000;
const ago = (ms) => new Date(Date.now() - ms).toISOString();
const DAY_OLD = ago(24 * 60 * MINUTE);
const GITHUB_API = 'https://api.github.example.test';
const GITHUB_TOKEN = 'ghs_test_token';
const REPOSITORY = 'neo4j-labs/project-nams-integrations';

// The account's keys behind the fake NAMS, and the run attempts behind a fake
// GitHub API. `runs` maps "<run id>-<attempt>" to a status (completed when
// absent), or to an HTTP status for a lookup that fails. `failing` lists the
// key IDs whose revoke NAMS refuses.
function fakeAccount(t, { keys = [], runs = {}, failing = [] }) {
  const routes = { 'GET /v1/auth/api-keys': () => ({ body: { keys } }) };
  for (const key of keys) {
    routes[`DELETE /v1/auth/api-keys/${key.id}`] = () => (failing.includes(key.id)
      ? { status: 500, body: { error: 'Internal error' } }
      : { body: { status: 'revoked' } });
    const [, run, attempt] = String(key.label).match(/^sdk-e2e-(\d+)-(\d+)-/) ?? [];
    if (!run) continue;
    routes[`GET /repos/${REPOSITORY}/actions/runs/${run}/attempts/${attempt}`] = () => {
      const state = runs[`${run}-${attempt}`] ?? 'completed';
      if (typeof state === 'number') return { status: state, body: { message: 'Not Found' } };
      return { body: { id: Number(run), run_attempt: Number(attempt), status: state } };
    };
  }
  const calls = fakeNams(t, routes);
  return {
    calls,
    revoked: () => calls.filter((c) => c.method === 'DELETE').map((c) => c.path.split('/').pop()),
    looked: () => calls.filter((c) => c.path.startsWith('/repos/')).map((c) => c.path.split('/runs/')[1]),
  };
}

const sweepEnv = { GITHUB_API_URL: GITHUB_API, GITHUB_REPOSITORY: REPOSITORY, GITHUB_TOKEN, GITHUB_JOB: 'sweep' };

// The jobs of e2e.yml by ID, each as the text of its block.
function e2eJobs() {
  const workflow = readFileSync(join(__dirname, '..', 'workflows', 'e2e.yml'), 'utf8');
  const blocks = workflow.split(/^jobs:$/m)[1].split(/^  (?=[a-z0-9_-]+:$)/m).filter((job) => /^    runs-on:/m.test(job));
  return Object.fromEntries(blocks.map((block) => [block.split(':')[0], block]));
}

const LOOKALIKE_LABELS = [
  'sdk-e2e',
  'sdk-e2e-python',
  'sdk-e2e-typescript-ontology',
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
  await t.test('revokes only old, unrevoked workspace keys with a CI label', async (t) => {
    const account = fakeAccount(t, {
      keys: [
        { id: 'key-ci', label: 'sdk-e2e-4277-1-python', workspaceId: 'ws-python', createdAt: DAY_OLD },
        { id: 'key-ontology', label: 'sdk-e2e-12-3-typescript-ontology', workspaceId: 'ws-ontology', createdAt: DAY_OLD },
        { id: 'key-revoked', label: 'sdk-e2e-4277-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD, revokedAt: DAY_OLD },
        { id: 'key-admin', label: 'sdk-e2e-4277-1-java', workspaceId: '', createdAt: DAY_OLD },
        ...LOOKALIKE_LABELS.map((label, i) => ({ id: `key-${i}`, label, workspaceId: `ws-${i}`, createdAt: DAY_OLD })),
      ],
    });
    const result = await run(['sweep'], sweepEnv);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(account.revoked(), ['key-ci', 'key-ontology']);
    assert.match(result.stdout, /Revoked workspace key sdk-e2e-4277-1-python \(key-ci\)\./);
    for (const call of account.calls) {
      const expected = call.path.startsWith('/repos/') ? GITHUB_TOKEN : ADMIN_KEY;
      assert.equal(call.headers.get('authorization'), `Bearer ${expected}`);
    }
  });

  await t.test('keeps a key that a running e2e job may still use', async (t) => {
    const jobs = e2eJobs();
    assert.ok(Object.keys(jobs).length >= 8);
    // A job without timeout-minutes may run for GitHub's default of 6 hours.
    for (const [id, job] of Object.entries(jobs)) assert.match(job, /^    timeout-minutes: \d+$/m, `no timeout-minutes in job ${id}`);
    const longestJob = Math.max(...Object.values(jobs).map((job) => Number(job.match(/^    timeout-minutes: (\d+)$/m)[1])));
    const margin = 30;
    const account = fakeAccount(t, {
      keys: [
        { id: 'key-old', label: 'sdk-e2e-1-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD },
        { id: 'key-longest-job', label: 'sdk-e2e-2-1-go', workspaceId: 'ws-go', createdAt: ago((longestJob + margin - 1) * MINUTE) },
        { id: 'key-new', label: 'sdk-e2e-3-1-go', workspaceId: 'ws-go', createdAt: ago(MINUTE) },
        { id: 'key-future', label: 'sdk-e2e-4-1-go', workspaceId: 'ws-go', createdAt: ago(-60 * MINUTE) },
        { id: 'key-undated', label: 'sdk-e2e-5-1-go', workspaceId: 'ws-go' },
        { id: 'key-unreadable', label: 'sdk-e2e-6-1-go', workspaceId: 'ws-go', createdAt: 'yesterday' },
      ],
    });
    const result = await run(['sweep'], sweepEnv);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(account.revoked(), ['key-old']);
    assert.match(result.stdout, /Kept workspace key sdk-e2e-3-1-go \(key-new\): created 1 min ago/);
    assert.match(result.stdout, /Kept workspace key sdk-e2e-5-1-go \(key-undated\): NAMS gave no creation time/);
    assert.match(result.stdout, /Kept workspace key sdk-e2e-6-1-go \(key-unreadable\): NAMS gave no creation time/);
  });

  await t.test('keeps an old key while its run attempt has not completed, as when its job waits in a queue', async (t) => {
    const account = fakeAccount(t, {
      keys: [
        { id: 'key-queued', label: 'sdk-e2e-10-1-python', workspaceId: 'ws-python', createdAt: DAY_OLD },
        { id: 'key-queued-go', label: 'sdk-e2e-10-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD },
        { id: 'key-running', label: 'sdk-e2e-11-2-python', workspaceId: 'ws-python', createdAt: DAY_OLD },
        { id: 'key-done', label: 'sdk-e2e-11-1-python', workspaceId: 'ws-python', createdAt: DAY_OLD },
        { id: 'key-deleted-run', label: 'sdk-e2e-12-1-python', workspaceId: 'ws-python', createdAt: DAY_OLD },
      ],
      runs: { '10-1': 'queued', '11-2': 'in_progress', '12-1': 404 },
    });
    const result = await run(['sweep'], sweepEnv);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(account.revoked(), ['key-done', 'key-deleted-run']);
    assert.deepEqual(account.looked(), ['10/attempts/1', '11/attempts/2', '11/attempts/1', '12/attempts/1']);
    assert.match(result.stdout, /Kept workspace key sdk-e2e-10-1-python \(key-queued\): run 10, attempt 1 is queued\./);
    assert.match(result.stdout, /Kept workspace key sdk-e2e-11-2-python \(key-running\): run 11, attempt 2 is in_progress\./);
    assert.match(result.stdout, /Revoked workspace key sdk-e2e-12-1-python \(key-deleted-run\)\./);
  });

  await t.test('keeps a key whose run it cannot look up, carries on, and then fails', async (t) => {
    const account = fakeAccount(t, {
      keys: [
        { id: 'key-a', label: 'sdk-e2e-1-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD },
        { id: 'key-b', label: 'sdk-e2e-2-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD },
      ],
      runs: { '1-1': 502 },
    });
    const result = await run(['sweep'], sweepEnv);

    assert.equal(result.code, 1);
    assert.deepEqual(account.revoked(), ['key-b']);
    assert.match(result.stdout,
      /^::error title=E2E sweep::Could not look up run 1, attempt 1 of workspace key sdk-e2e-1-1-go \(key-a\): GET \/repos\/neo4j-labs\/project-nams-integrations\/actions\/runs\/1\/attempts\/1 failed: HTTP 502: Not Found$/m);
  });

  await t.test('carries on past a revoke that NAMS refuses, and then fails', async (t) => {
    const account = fakeAccount(t, {
      keys: [
        { id: 'key-a', label: 'sdk-e2e-1-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD },
        { id: 'key-b', label: 'sdk-e2e-2-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD },
      ],
      failing: ['key-a'],
    });
    const result = await run(['sweep'], sweepEnv);

    assert.equal(result.code, 1);
    assert.deepEqual(account.revoked(), ['key-a', 'key-b']);
    assert.match(result.stdout,
      /^::error title=E2E sweep::Could not revoke workspace key sdk-e2e-1-1-go \(key-a\): DELETE \/auth\/api-keys\/key-a failed: HTTP 500: Internal error$/m);
    assert.match(result.stdout, /^Revoked workspace key sdk-e2e-2-1-go \(key-b\)\.$/m);
  });

  await t.test('leaves alone a key whose ID from NAMS is not plain text', async (t) => {
    const account = fakeAccount(t, {
      keys: [{ id: 'key-1\n::error::injected', label: 'sdk-e2e-1-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD }],
    });
    const result = await run(['sweep'], sweepEnv);

    assert.equal(result.code, 0, result.stderr);
    assert.deepEqual(account.calls.map((c) => `${c.method} ${c.path}`), ['GET /v1/auth/api-keys']);
    assert.doesNotMatch(result.stdout, /^::error::injected/m);
    assert.match(result.stdout, /Kept workspace key sdk-e2e-1-1-go: NAMS gave the ID "key-1\\n::error::injected"/);
  });

  await t.test('in a dry run, lists what it would revoke and revokes nothing', async (t) => {
    const account = fakeAccount(t, {
      keys: [
        { id: 'key-old', label: 'sdk-e2e-1-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD },
        { id: 'key-queued', label: 'sdk-e2e-2-1-go', workspaceId: 'ws-go', createdAt: DAY_OLD },
      ],
      runs: { '2-1': 'queued' },
    });
    const result = await run(['sweep', '--dry-run'], sweepEnv);

    assert.equal(result.code, 0, result.stderr);
    assert.ok(account.calls.every((c) => c.method === 'GET'));
    assert.match(result.stdout, /^Would revoke workspace key sdk-e2e-1-1-go \(key-old\)\.$/m);
    assert.match(result.stdout, /^Kept workspace key sdk-e2e-2-1-go \(key-queued\): run 2, attempt 1 is queued\.$/m);
  });

  await t.test('stops before any request without the GitHub token', async (t) => {
    const calls = fakeNams(t, {});
    const result = await run(['sweep'], { ...sweepEnv, GITHUB_TOKEN: '' });

    assert.equal(result.code, 1);
    assert.match(result.stderr, /GITHUB_TOKEN is required/);
    assert.equal(calls.length, 0);
  });
});

test('e2e.yml gives each test job a key of its own, one run at a time, and revokes it', () => {
  const jobs = e2eJobs();
  const testJobs = Object.keys(jobs).filter((id) => jobs[id].includes('e2e-workspace.js unlock'));
  assert.ok(testJobs.length >= 8);
  const minted = jobs.mint.match(/E2E_JOBS: >-\n((?: {12}.*\n)+)/)[1].split('\n')
    .flatMap((line) => (line.match(/ && '([^']*)' \|\| '' \}\}$/)?.[1] ?? '').split(' '));
  for (const id of testJobs) {
    const job = jobs[id];
    assert.ok(minted.includes(id), `mint makes no key for ${id}`);
    assert.match(jobs.mint, new RegExp(`^      ${id}-key: \\$\\{\\{ steps\\.mint\\.outputs\\.${id}-key \\}\\}$`, 'm'));
    assert.match(jobs.mint, new RegExp(`^      ${id}-key-id: \\$\\{\\{ steps\\.mint\\.outputs\\.${id}-key-id \\}\\}$`, 'm'));
    // unlock derives the key's label from the job ID.
    assert.match(job, new RegExp(`^          E2E_KEY: \\$\\{\\{ needs\\.mint\\.outputs\\.${id}-key \\}\\}$`, 'm'));
    assert.match(job, new RegExp(`^    if: \\$\\{\\{ !cancelled\\(\\) && needs\\.mint\\.outputs\\.${id}-key != '' \\}\\}$`, 'm'));
    assert.match(job, new RegExp(`^    concurrency:\\n      group: e2e-${id}\\n      cancel-in-progress: false\\n      queue: max$`, 'm'));
    assert.match(jobs.revoke, new RegExp(`^    needs: \\[.*\\b${id}\\b.*\\]$`, 'm'));
    assert.match(jobs.revoke, new RegExp(`^            \\$\\{\\{ needs\\.mint\\.outputs\\.${id}-key-id \\}\\}$`, 'm'));
  }
  assert.ok(!Object.entries(jobs).some(([id, job]) => !['mint', 'revoke'].includes(id) && job.includes('MEMORY_ADMIN_API_KEY')),
    'only mint and revoke may get the admin key');
});
