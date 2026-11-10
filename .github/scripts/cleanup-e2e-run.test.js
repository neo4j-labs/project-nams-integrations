const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { once } = require('node:events');
const { createServer } = require('node:http');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'cleanup-e2e-run.js');

// A fake NAMS that answers the two read-only queries from fixed rows and
// records every write, so a test can assert what the script deleted.
async function runScript(t, nams, env = {}) {
  const requests = [];
  const server = createServer(async (request, response) => {
    let body = '';
    for await (const chunk of request) body += chunk;
    const parsed = body ? JSON.parse(body) : undefined;
    requests.push({ method: request.method, path: request.url, headers: request.headers, body: parsed });
    const answer = nams(request.method, request.url, parsed) || { status: 404, body: { error: 'not found' } };
    response.writeHead(answer.status || 200, { 'Content-Type': 'application/json' });
    response.end(JSON.stringify(answer.body));
  });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  const child = spawn(process.execPath, [script], {
    env: {
      ...process.env,
      MEMORY_ENDPOINT: `http://127.0.0.1:${server.address().port}/v1/`,
      MEMORY_API_KEY: 'test-workspace-key',
      GITHUB_RUN_ID: '4242',
      ...env,
    },
    stdio: ['ignore', 'pipe', 'pipe'],
  });
  t.after(() => {
    child.kill();
    server.closeAllConnections();
    server.close();
  });
  let stdout = '';
  let stderr = '';
  child.stdout.on('data', (chunk) => { stdout += chunk; });
  child.stderr.on('data', (chunk) => { stderr += chunk; });
  const [code] = await once(child, 'close');
  return { code, stdout, stderr, requests };
}

const isUserQuery = (body) => body?.cypher?.includes('userId');
const isEntityQuery = (body) => body?.cypher?.includes(':Entity');
const page = (rows, nextOffset) => ({ body: { columns: Object.keys(rows[0] || {}), rows, hasMore: nextOffset !== undefined, nextOffset } });
const writes = (requests) => requests.filter((r) => r.method === 'DELETE').map((r) => `${r.method} ${r.path}`);

function workspace({ users = [], entities = [] } = {}) {
  return (method, path, body) => {
    if (method === 'POST' && path === '/v1/query' && isUserQuery(body)) return page(users.map((userId) => ({ userId })));
    if (method === 'POST' && path === '/v1/query' && isEntityQuery(body)) return page(entities.map((id) => ({ id })));
    if (method === 'DELETE' && path.startsWith('/v1/memory?')) return { body: { status: 'deleted' } };
    if (method === 'DELETE' && path.startsWith('/v1/entities/')) return { body: { status: 'deleted' } };
    return undefined;
  };
}

test('E2E run cleanup', { concurrency: true, timeout: 30_000 }, async (t) => {
  await Promise.all([
    ...[
      ['MEMORY_API_KEY', { MEMORY_API_KEY: '' }, /MEMORY_API_KEY is required/],
      ['MEMORY_ENDPOINT', { MEMORY_ENDPOINT: '' }, /MEMORY_ENDPOINT is required/],
      ['GITHUB_RUN_ID', { GITHUB_RUN_ID: '' }, /GITHUB_RUN_ID must be a run number/],
      ['a numeric GITHUB_RUN_ID', { GITHUB_RUN_ID: '*' }, /GITHUB_RUN_ID must be a run number/],
    ].map(([name, env, message]) => t.test(`requires ${name} before making requests`, async (t) => {
      const result = await runScript(t, workspace(), env);
      assert.equal(result.code, 1);
      assert.match(result.stderr, message);
      assert.equal(result.requests.length, 0);
    })),
    t.test("finds the run's users by their ID prefix and deletes their memory", async (t) => {
      const result = await runScript(t, workspace({ users: ['e2e-4242-1-py-a', 'e2e-4242-2-go-b'] }));
      assert.equal(result.code, 0, result.stderr);
      const query = result.requests.find((r) => isUserQuery(r.body));
      assert.deepEqual(query.body.params, { prefix: 'e2e-4242-' });
      assert.match(query.body.cypher, /STARTS WITH \$prefix/);
      assert.deepEqual(writes(result.requests), [
        'DELETE /v1/memory?userId=e2e-4242-1-py-a',
        'DELETE /v1/memory?userId=e2e-4242-2-go-b',
      ]);
      for (const request of result.requests) {
        assert.equal(request.headers.authorization, 'Bearer test-workspace-key');
      }
      assert.match(result.stdout, /Deleted the memory of 2 users with IDs starting e2e-4242-/);
    }),
    t.test("deletes the shared entities tagged with the run's ID", async (t) => {
      const result = await runScript(t, workspace({ entities: ['ent-1', 'ent-2'] }));
      assert.equal(result.code, 0, result.stderr);
      const query = result.requests.find((r) => isEntityQuery(r.body));
      assert.deepEqual(query.body.params, { tag: ':4242:' });
      assert.deepEqual(writes(result.requests), ['DELETE /v1/entities/ent-1', 'DELETE /v1/entities/ent-2']);
      assert.match(result.stdout, /Deleted 2 shared entities tagged with run 4242/);
    }),
    t.test('repeats the memory delete until NAMS reports it complete', async (t) => {
      const answers = [{ status: 'incomplete' }, { status: 'incomplete' }, { status: 'deleted' }];
      const base = workspace({ users: ['e2e-4242-1-ts-a'] });
      const result = await runScript(t, (method, path, body) => (
        method === 'DELETE' && path.startsWith('/v1/memory?') ? { body: answers.shift() } : base(method, path, body)
      ));
      assert.equal(result.code, 0, result.stderr);
      assert.equal(writes(result.requests).length, 3);
    }),
    t.test('reads every page of the user query', async (t) => {
      const base = workspace();
      const result = await runScript(t, (method, path, body) => {
        if (path === '/v1/query' && isUserQuery(body)) {
          return body.offset === 1000
            ? page([{ userId: 'e2e-4242-1-r-b' }])
            : page([{ userId: 'e2e-4242-1-r-a' }], 1000);
        }
        return base(method, path, body);
      });
      assert.equal(result.code, 0, result.stderr);
      assert.deepEqual(writes(result.requests), [
        'DELETE /v1/memory?userId=e2e-4242-1-r-a',
        'DELETE /v1/memory?userId=e2e-4242-1-r-b',
      ]);
    }),
    t.test('treats an entity that is already gone as deleted', async (t) => {
      const base = workspace({ entities: ['gone'] });
      const result = await runScript(t, (method, path, body) => (
        method === 'DELETE' ? { status: 404, body: { error: 'not found' } } : base(method, path, body)
      ));
      assert.equal(result.code, 0, result.stderr);
    }),
    t.test('reports an API error without exposing the key', async (t) => {
      const result = await runScript(t, () => ({ status: 403, body: { error: 'rejected test-workspace-key' } }));
      assert.equal(result.code, 1);
      assert.match(result.stderr, /POST \/query failed: HTTP 403/);
      assert.match(result.stderr, /rejected \[REDACTED\]/);
      assert.doesNotMatch(result.stderr, /test-workspace-key/);
    }),
  ]);
});
