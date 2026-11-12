const assert = require('node:assert/strict');
const { execFile, spawnSync } = require('node:child_process');
const { mkdtempSync, readFileSync, writeFileSync } = require('node:fs');
const { createServer } = require('node:http');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'production-gate.js');
const LANGUAGES = ['typescript', 'python', 'go', 'csharp', 'r', 'java'];

function swagger(paths, basePath = '/') {
  return { swagger: '2.0', info: { title: 'NAMS Memory API', version: '2.1.0' }, basePath, paths };
}

function openapi(paths, servers = [{ url: 'https://memory.neo4jlabs.com/' }]) {
  return { openapi: '3.0.3', info: { title: 'NAMS Memory API', version: '2.3.0' }, servers, paths };
}

function mapped(method) {
  return Object.fromEntries(LANGUAGES.map((language) => [language, method]));
}

function gate({ specValue, manifestValue }) {
  const dir = mkdtempSync(join(tmpdir(), 'production-gate-'));
  const specPath = join(dir, 'openapi.json');
  const coveragePath = join(dir, 'coverage.json');
  writeFileSync(specPath, typeof specValue === 'string' ? specValue : JSON.stringify(specValue));
  writeFileSync(coveragePath, `${JSON.stringify(manifestValue, null, 2)}\n`);
  const summaryPath = join(dir, 'summary.md');
  writeFileSync(summaryPath, '');
  const result = spawnSync(process.execPath, [script, '--spec', specPath, '--coverage', coveragePath], {
    encoding: 'utf8',
    env: { ...process.env, GITHUB_STEP_SUMMARY: summaryPath },
  });
  return { ...result, summaryPath };
}

async function gateOverHttp({ status = 200, body, manifestValue }) {
  const server = createServer((request, response) => {
    response.writeHead(status, { 'Content-Type': 'application/json' });
    response.end(body);
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const dir = mkdtempSync(join(tmpdir(), 'production-gate-'));
  const coveragePath = join(dir, 'coverage.json');
  writeFileSync(coveragePath, JSON.stringify(manifestValue));
  const url = `http://127.0.0.1:${server.address().port}/openapi.json`;
  try {
    return await new Promise((resolve) => {
      execFile(process.execPath, [script, '--spec', url, '--coverage', coveragePath], (error, stdout, stderr) => {
        resolve({ status: error ? error.code : 0, stdout, stderr });
      });
    });
  } finally {
    server.close();
  }
}

test('passes when production has every mapped operation of a Swagger 2.0 spec', () => {
  const result = gate({
    specValue: swagger({ '/v1/conversations': { get: {}, post: {} } }),
    manifestValue: {
      'GET /v1/conversations': mapped('shortTerm.listConversations'),
      'POST /v1/conversations': mapped('pending'),
    },
  });
  assert.equal(result.status, 0, result.stderr);
});

test('prefixes each Swagger 2.0 path with the basePath', () => {
  const manifestValue = { 'GET /v1/conversations': mapped('shortTerm.listConversations') };
  assert.equal(gate({ specValue: swagger({ '/conversations': { get: {} } }, '/v1'), manifestValue }).status, 0);
  assert.equal(gate({ specValue: swagger({ '/v1/conversations': { get: {} } }, '/v1/'), manifestValue }).status, 1);
});

test('prefixes each OpenAPI 3 path with the path of the first server URL', () => {
  const manifestValue = { 'GET /v1/conversations': mapped('shortTerm.listConversations') };
  for (const specValue of [
    openapi({ '/v1/conversations': { get: {} } }),
    openapi({ '/v1/conversations': { get: {} } }, []),
    openapi({ '/conversations': { get: {} } }, [{ url: 'https://memory.neo4jlabs.com/v1' }]),
    openapi({ '/conversations': { get: {} } }, [{ url: '/v1/' }]),
  ]) {
    const result = gate({ specValue, manifestValue });
    assert.equal(result.status, 0, `${JSON.stringify(specValue.servers)}: ${result.stderr}`);
  }
  const result = gate({ specValue: openapi({ '/v1/conversations': { get: {} } }, [{ url: 'https://memory.neo4jlabs.com/api' }]), manifestValue });
  assert.equal(result.status, 1);
});

test('matches a path whose parameters production names differently', () => {
  const result = gate({
    specValue: swagger({ '/v1/entities/{entityId}': { get: {} } }),
    manifestValue: { 'GET /v1/entities/{id}': mapped('longTerm.getEntity') },
  });
  assert.equal(result.status, 0, result.stderr);
});

test('fetches the production spec when --spec is a URL', async () => {
  const result = await gateOverHttp({
    body: JSON.stringify(swagger({ '/v1/conversations': { get: {} } })),
    manifestValue: { 'DELETE /v1/memory': mapped('deleteUserMemory') },
  });
  assert.equal(result.status, 1);
  assert.match(result.stderr, /DELETE \/v1\/memory/);
});

test('fails when production does not serve its spec', async () => {
  const result = await gateOverHttp({ status: 503, body: '{}', manifestValue: {} });
  assert.equal(result.status, 1);
  assert.match(result.stderr, /HTTP 503/);
});

test('fails on a spec that is neither Swagger 2.0 nor OpenAPI 3', () => {
  const result = gate({ specValue: { openapi: '4.0.0', paths: {} }, manifestValue: {} });
  assert.equal(result.status, 1);
  assert.match(result.stderr, /neither Swagger 2\.0 nor OpenAPI 3/);
});

test('writes the result to the job summary', () => {
  const passing = gate({
    specValue: swagger({ '/v1/conversations': { get: {}, post: {} } }),
    manifestValue: { 'GET /v1/conversations': mapped('shortTerm.listConversations') },
  });
  assert.match(readFileSync(passing.summaryPath, 'utf8'), /Swagger 2\.0 spec with 2 operations\. Production has all 1 mapped operation/);

  const failing = gate({
    specValue: openapi({ '/v1/conversations': { get: {} } }),
    manifestValue: { 'DELETE /v1/memory': { ...mapped('pending'), java: 'deleteUserMemory' } },
  });
  const summary = readFileSync(failing.summaryPath, 'utf8');
  assert.match(summary, /OpenAPI 3\.0\.3 spec with 1 operations/);
  assert.match(summary, /\| `DELETE \/v1\/memory` \| java: deleteUserMemory \|/);
});

test('fails and names an operation that a language maps and production does not have', () => {
  const result = gate({
    specValue: swagger({ '/v1/conversations': { get: {} } }),
    manifestValue: {
      'GET /v1/conversations': mapped('shortTerm.listConversations'),
      'DELETE /v1/memory': { ...mapped('pending'), java: 'deleteUserMemory' },
    },
  });
  assert.equal(result.status, 1);
  assert.match(result.stderr, /DELETE \/v1\/memory/);
  assert.match(result.stderr, /java: deleteUserMemory/);
  assert.doesNotMatch(result.stderr, /GET \/v1\/conversations/);
});
