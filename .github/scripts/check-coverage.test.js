const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const { mkdtempSync, readFileSync, writeFileSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'check-coverage.js');
const LANGUAGES = ['typescript', 'python', 'go', 'csharp', 'r', 'java'];

function spec(overrides = {}) {
  return {
    openapi: '3.0.3',
    info: { title: 'NAMS Memory API', version: '2.2.0' },
    paths: {
      '/v1/conversations': {
        get: { summary: 'List conversations' },
        post: { summary: 'Create a conversation' },
      },
      '/v1/conversations/{id}': {
        parameters: [{ name: 'id', in: 'path' }],
        get: { summary: 'Get a conversation' },
      },
      '/v1/version': { get: { summary: 'Version' } },
    },
    ...overrides,
  };
}

function mapped(method) {
  return Object.fromEntries(LANGUAGES.map((language) => [language, method]));
}

function manifest() {
  return {
    'GET /v1/conversations': {
      typescript: 'shortTerm.listConversations',
      python: 'short_term.list_conversations',
      go: 'ShortTerm.ListConversations',
      csharp: 'ShortTerm.ListConversationsAsync',
      r: 'short_term$list_conversations',
      java: 'shortTerm().listConversations',
    },
    'GET /v1/conversations/{id}': { ...mapped('pending'), typescript: 'shortTerm.getConversationMetadata' },
    'GET /v1/version': { excluded: 'System endpoint.' },
    'POST /v1/conversations': mapped('pending'),
  };
}

function check({ specValue = spec(), manifestValue = manifest(), manifestText, source = {} } = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'check-coverage-'));
  const specText = typeof specValue === 'string' ? specValue : `${JSON.stringify(specValue, null, 2)}\n`;
  writeFileSync(join(dir, 'nams-openapi.json'), specText);
  writeFileSync(join(dir, 'coverage.json'), manifestText ?? `${JSON.stringify(manifestValue, null, 2)}\n`);
  writeFileSync(join(dir, 'nams-source.json'), JSON.stringify({
    repository: 'neo4j-labs/project-nams',
    commit: '468cd444d238992eff57dda355e37063ffdb80e7',
    pullRequest: 477,
    infoVersion: '2.2.0',
    sha256: createHash('sha256').update(specText).digest('hex'),
    ...source,
  }, null, 2));
  const summary = join(dir, 'summary.md');
  const result = spawnSync(process.execPath, [script, dir], {
    encoding: 'utf8',
    env: { ...process.env, GITHUB_STEP_SUMMARY: summary },
  });
  let summaryText = '';
  try {
    summaryText = readFileSync(summary, 'utf8');
  } catch {
    // The check writes no summary when it fails before the report.
  }
  return { ...result, summary: summaryText };
}

function assertFails(result, pattern) {
  assert.equal(result.status, 1, `the check passed:\n${result.stdout}`);
  assert.match(result.stderr, pattern);
}

test('passes a contract whose manifest covers each operation of the pinned spec', () => {
  const { status, stderr } = check();
  assert.equal(status, 0, stderr);
});

test('reports the mapped and pending count of each language and the pending operations', () => {
  const { status, summary } = check();
  assert.equal(status, 0);
  assert.match(summary, /NAMS 2\.2\.0 at `468cd44` \(neo4j-labs\/project-nams#477\): 4 operations, 1 excluded/);
  assert.match(summary, /\| typescript \| 2 \| 1 \|/);
  assert.match(summary, /\| java \| 1 \| 2 \|/);
  assert.match(summary, /\| `GET \/v1\/conversations\/\{id\}` \| python, go, csharp, r, java \|/);
  assert.match(summary, /\| `POST \/v1\/conversations` \| all \|/);
  assert.doesNotMatch(summary, /`GET \/v1\/conversations` \|/);
});

test('reports a pinned spec that no NAMS PR made', () => {
  const { status, stderr, summary } = check({ source: { pullRequest: undefined } });
  assert.equal(status, 0, stderr);
  assert.match(summary, /NAMS 2\.2\.0 at `468cd44` \(neo4j-labs\/project-nams, no PR\): 4 operations/);
});

test('fails when an operation of the pinned spec has no entry', () => {
  const entries = manifest();
  delete entries['POST /v1/conversations'];
  assertFails(check({ manifestValue: entries }), /POST \/v1\/conversations: the pinned spec has this operation, and coverage\.json has no entry for it/);
});

test('fails when an entry names an operation that the pinned spec does not have', () => {
  const entries = { ...manifest(), 'GET /v1/sessions': mapped('pending') };
  const sorted = Object.fromEntries(Object.entries(entries).sort(([a], [b]) => (a < b ? -1 : 1)));
  assertFails(check({ manifestValue: sorted }), /GET \/v1\/sessions: the pinned spec has no such operation/);
});

test('fails when an entry has a missing, unknown or empty language', () => {
  const missing = manifest();
  delete missing['POST /v1/conversations'].r;
  assertFails(check({ manifestValue: missing }), /POST \/v1\/conversations: no value for r/);

  const unknown = manifest();
  unknown['POST /v1/conversations'] = { ...mapped('pending'), rust: 'pending' };
  assertFails(check({ manifestValue: unknown }), /POST \/v1\/conversations: unknown language rust/);

  const empty = manifest();
  empty['POST /v1/conversations'].go = '';
  assertFails(check({ manifestValue: empty }), /POST \/v1\/conversations: go must be an SDK method or "pending"/);
});

test('fails when an entry is not an object', () => {
  const entries = { ...manifest(), 'POST /v1/conversations': 'pending' };
  assertFails(check({ manifestValue: entries }), /POST \/v1\/conversations: an entry is an object/);
});

test('fails when an excluded entry has no reason, or also names languages', () => {
  for (const excluded of ['', '  ', null, true]) {
    const entries = { ...manifest(), 'GET /v1/version': { excluded } };
    assertFails(check({ manifestValue: entries }), /GET \/v1\/version: "excluded" needs a reason/);
  }
  const both = { ...manifest(), 'GET /v1/version': { excluded: 'System endpoint.', typescript: 'pending' } };
  assertFails(check({ manifestValue: both }), /GET \/v1\/version: an excluded entry has no languages/);
});

test('fails when the pinned spec is not OpenAPI 3.0.x', () => {
  for (const version of [{ openapi: undefined, swagger: '2.0' }, { openapi: '3.1.0' }]) {
    assertFails(check({ specValue: spec(version) }), /nams-openapi\.json must be OpenAPI 3\.0\.x/);
  }
});

test('fails when the SHA-256 in nams-source.json does not match the pinned spec', () => {
  const sha256 = '0'.repeat(64);
  assertFails(check({ source: { sha256 } }), /nams-source\.json records sha256 0{64}, and nams-openapi\.json has [0-9a-f]{64}/);
});

test('fails when nams-source.json records another info.version than the pinned spec', () => {
  assertFails(check({ source: { infoVersion: '2.1.0' } }), /nams-source\.json records info\.version 2\.1\.0, and nams-openapi\.json has 2\.2\.0/);
});

test('fails when coverage.json is not sorted in its canonical form', () => {
  const entries = manifest();
  const unsorted = { 'POST /v1/conversations': entries['POST /v1/conversations'], ...entries };
  assertFails(check({ manifestValue: unsorted }), /coverage\.json is not in canonical form/);

  const reordered = manifest();
  const { typescript, ...rest } = reordered['POST /v1/conversations'];
  reordered['POST /v1/conversations'] = { ...rest, typescript };
  assertFails(check({ manifestValue: reordered }), /coverage\.json is not in canonical form/);
});

test('reports every problem in one run', () => {
  const entries = manifest();
  delete entries['POST /v1/conversations'];
  entries['GET /v1/version'] = { excluded: '' };
  const result = check({ manifestValue: entries, source: { sha256: '0'.repeat(64) } });
  assertFails(result, /POST \/v1\/conversations/);
  assert.match(result.stderr, /GET \/v1\/version/);
  assert.match(result.stderr, /sha256/);
});
