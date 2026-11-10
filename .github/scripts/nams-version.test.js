const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { once } = require('node:events');
const { mkdtemp, readFile } = require('node:fs/promises');
const { createServer } = require('node:http');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'nams-version.js');
const VERSION = {
  version: '2.2.0', released: '2026-11-09', commit: 'c46cdf0f8e6c', environment: 'development',
};

async function runScript(t, response, env = {}) {
  const requests = [];
  const server = createServer((request, res) => {
    requests.push({ method: request.method, path: request.url, headers: request.headers });
    res.writeHead(response.status || 200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(response.body));
  });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  const summary = join(await mkdtemp(join(tmpdir(), 'nams-version-')), 'summary.md');
  const child = spawn(process.execPath, [script], {
    env: {
      ...process.env,
      MEMORY_ENDPOINT: `http://127.0.0.1:${server.address().port}/v1/`,
      MEMORY_API_KEY: 'test-workspace-key',
      GITHUB_STEP_SUMMARY: summary,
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
  const written = await readFile(summary, 'utf8').catch(() => '');
  return { code, stdout, stderr, requests, summary: written };
}

test('NAMS version log', { concurrency: true, timeout: 30_000 }, async (t) => {
  await Promise.all([
    t.test('logs the version and commit of the service it calls, without a key', async (t) => {
      const result = await runScript(t, { body: VERSION });
      assert.equal(result.code, 0, result.stderr);
      assert.deepEqual(result.requests.map((r) => `${r.method} ${r.path}`), ['GET /v1/version']);
      assert.equal(result.requests[0].headers.authorization, undefined);
      assert.match(result.stdout, /NAMS 2\.2\.0 \(development\), commit c46cdf0f8e6c/);
      assert.match(result.summary, /NAMS 2\.2\.0 \(development\), commit `c46cdf0f8e6c`/);
    }),
    t.test('requires the endpoint instead of falling back to production', async (t) => {
      const result = await runScript(t, { body: VERSION }, { MEMORY_ENDPOINT: '' });
      assert.equal(result.code, 1);
      assert.match(result.stderr, /MEMORY_ENDPOINT is required/);
      assert.equal(result.requests.length, 0);
    }),
    t.test('fails when the service does not answer with a version', async (t) => {
      const result = await runScript(t, { status: 503, body: { error: 'unavailable' } });
      assert.equal(result.code, 1);
      assert.match(result.stderr, /GET \/version failed: HTTP 503/);
    }),
    t.test('fails when the answer has no commit', async (t) => {
      const result = await runScript(t, { body: { version: '2.2.0' } });
      assert.equal(result.code, 1);
      assert.match(result.stderr, /no version or commit/);
    }),
  ]);
});
