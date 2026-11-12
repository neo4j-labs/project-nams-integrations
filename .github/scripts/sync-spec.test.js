const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const { existsSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'sync-spec.js');
const DEV = 'nams.dev.example.test';
const OLD_COMMIT = '468cd444d238992eff57dda355e37063ffdb80e7';
const COMMIT = '0123456789abcdef0123456789abcdef01234567';
const LANGUAGES = ['typescript', 'python', 'go', 'csharp', 'r', 'java'];

const errorResponse = {
  content: { 'application/json': { schema: { $ref: '#/components/schemas/ErrorResponse' } } },
  description: 'Error',
};

function generatedSpec({ paths = {}, schemas = {}, version = '2.2.0' } = {}) {
  return structuredClone({
    openapi: '3.0.3',
    info: { title: 'NAMS Memory API', version },
    servers: [{ url: `https://${DEV}/` }],
    components: {
      schemas: {
        ErrorResponse: { type: 'object', properties: { error: { type: 'string' } } },
        Conversation: { type: 'object', properties: { id: { type: 'string' }, title: { type: 'string' } } },
        ...schemas,
      },
      securitySchemes: { BearerAuth: { type: 'http', scheme: 'bearer' } },
    },
    paths: {
      '/v1/conversations': {
        get: {
          description: `**Base URL:** \`https://${DEV}\`\n\nList conversations.`,
          responses: {
            200: {
              content: { 'application/json': { schema: { type: 'array', items: { $ref: '#/components/schemas/Conversation' } } } },
              description: 'OK',
            },
            500: errorResponse,
          },
          security: [{ BearerAuth: [] }],
        },
      },
      '/v1/conversations/{id}': {
        get: {
          parameters: [{ in: 'path', name: 'id', required: true, schema: { type: 'string' } }],
          responses: {
            200: { content: { 'application/json': { schema: { $ref: '#/components/schemas/Conversation' } } }, description: 'OK' },
            404: errorResponse,
          },
          security: [{ BearerAuth: [] }],
        },
      },
      '/v1/version': { get: { responses: { 200: { description: 'OK' } } } },
      ...paths,
    },
  });
}

function mapped(prefix) {
  return Object.fromEntries(LANGUAGES.map((language) => [language, `${prefix}.${language}`]));
}

function pending() {
  return Object.fromEntries(LANGUAGES.map((language) => [language, 'pending']));
}

function coverage() {
  return {
    'GET /v1/conversations': mapped('listConversations'),
    'GET /v1/conversations/{id}': mapped('getConversation'),
    'GET /v1/version': { excluded: 'System endpoint.' },
  };
}

function canonicalJson(value) {
  return `${JSON.stringify(value, null, 2)}\n`;
}

function generatedText(spec) {
  return JSON.stringify(spec, null, 2);
}

function pinnedText(spec) {
  return `${generatedText(spec).split(`https://${DEV}`).join('https://memory.neo4jlabs.com')}\n`;
}

// A checkout of this repository's main, as the NAMS sync job has it: a pinned
// spec, the source that pinned it, and a coverage manifest that passes the check.
function checkout({ spec = generatedSpec(), manifest = coverage() } = {}) {
  const root = mkdtempSync(join(tmpdir(), 'sync-spec-'));
  const contract = join(root, 'contract');
  mkdirSync(contract);
  const pinned = pinnedText(spec);
  writeFileSync(join(contract, 'nams-openapi.json'), pinned);
  writeFileSync(join(contract, 'nams-source.json'), canonicalJson({
    repository: 'neo4j-labs/project-nams',
    commit: OLD_COMMIT,
    pullRequest: 477,
    infoVersion: spec.info.version,
    sha256: createHash('sha256').update(pinned).digest('hex'),
  }));
  writeFileSync(join(contract, 'coverage.json'), canonicalJson(manifest));
  return root;
}

function contractFiles(root) {
  return Object.fromEntries(['nams-openapi.json', 'nams-source.json', 'coverage.json']
    .map((name) => [name, readFileSync(join(root, 'contract', name), 'utf8')]));
}

function sync(root, spec, args = ['--commit', COMMIT, '--pr', '480', '--body', 'body.md']) {
  const input = join(root, 'generated-openapi.json');
  writeFileSync(input, typeof spec === 'string' ? spec : generatedText(spec));
  const result = spawnSync(process.execPath, [script, input, ...args], { cwd: root, encoding: 'utf8' });
  const bodyPath = join(root, 'body.md');
  return { ...result, body: existsSync(bodyPath) ? readFileSync(bodyPath, 'utf8') : undefined };
}

test('changes nothing and writes no body when the spec has the pinned SHA-256', () => {
  const root = checkout();
  const before = contractFiles(root);

  const { status, stderr, body } = sync(root, generatedSpec());

  assert.equal(status, 0, stderr);
  assert.deepEqual(contractFiles(root), before);
  assert.equal(body, undefined);
});

function createConversation() {
  return {
    '/v1/conversations': {
      ...generatedSpec().paths['/v1/conversations'],
      post: {
        requestBody: { content: { 'application/json': { schema: { $ref: '#/components/schemas/Conversation' } } }, required: true },
        responses: { 201: { content: { 'application/json': { schema: { $ref: '#/components/schemas/Conversation' } } }, description: 'Created' } },
        security: [{ BearerAuth: [] }],
      },
    },
  };
}

test('pins a changed spec as pin-spec.js does, with the NAMS commit and PR', () => {
  const root = checkout();
  const spec = generatedSpec({ paths: createConversation(), version: '2.3.0' });

  const { status, stderr } = sync(root, spec);

  assert.equal(status, 0, stderr);
  const files = contractFiles(root);
  assert.equal(files['nams-openapi.json'], pinnedText(spec));
  assert.ok(!files['nams-openapi.json'].includes(DEV), 'the pinned spec still names the generated host');
  assert.deepEqual(JSON.parse(files['nams-source.json']), {
    repository: 'neo4j-labs/project-nams',
    commit: COMMIT,
    pullRequest: 480,
    infoVersion: '2.3.0',
    sha256: createHash('sha256').update(pinnedText(spec)).digest('hex'),
  });
});

test('adds a new operation to coverage.json as pending in all six languages', () => {
  const root = checkout();

  const { status, stderr } = sync(root, generatedSpec({ paths: createConversation() }));

  assert.equal(status, 0, stderr);
  assert.equal(contractFiles(root)['coverage.json'], canonicalJson({
    'GET /v1/conversations': mapped('listConversations'),
    'GET /v1/conversations/{id}': mapped('getConversation'),
    'GET /v1/version': { excluded: 'System endpoint.' },
    'POST /v1/conversations': pending(),
  }));
});

function withoutPaths(...paths) {
  const spec = generatedSpec();
  for (const path of paths) delete spec.paths[path];
  return spec;
}

test('removes a removed operation that no language maps from coverage.json', () => {
  const root = checkout({
    spec: generatedSpec({ paths: createConversation() }),
    manifest: { ...coverage(), 'POST /v1/conversations': pending() },
  });

  const { status, stderr } = sync(root, withoutPaths('/v1/version'));

  assert.equal(status, 0, stderr);
  assert.equal(contractFiles(root)['coverage.json'], canonicalJson({
    'GET /v1/conversations': mapped('listConversations'),
    'GET /v1/conversations/{id}': mapped('getConversation'),
  }));
});

test('keeps a removed operation that a language still maps, so the coverage check fails', () => {
  const partly = { ...pending(), typescript: 'shortTerm.getConversation' };
  const root = checkout({ manifest: { ...coverage(), 'GET /v1/conversations/{id}': partly } });

  const { status, stderr } = sync(root, withoutPaths('/v1/conversations/{id}'));

  assert.equal(status, 0, stderr);
  assert.equal(JSON.stringify(JSON.parse(contractFiles(root)['coverage.json'])['GET /v1/conversations/{id}']), JSON.stringify(partly));
  const check = spawnSync(process.execPath, [join(__dirname, 'check-coverage.js'), join(root, 'contract')], { encoding: 'utf8' });
  assert.equal(check.status, 1);
  assert.match(check.stderr, /GET \/v1\/conversations\/\{id\}: the pinned spec has no such operation/);
});

function section(body, heading) {
  const match = body.match(new RegExp(`^### ${heading}\\n([\\s\\S]*?)(?=^### |^A newer|(?![\\s\\S]))`, 'm'));
  assert.ok(match, `the body has no "### ${heading}" section:\n${body}`);
  return match[1].split('\n').filter((line) => line.startsWith('- ')).sort();
}

test('describes the NAMS commit and PR as links, and the added, changed and removed operations', () => {
  const root = checkout();
  const spec = withoutPaths('/v1/version');
  Object.assign(spec.paths, createConversation());
  spec.components.schemas.Conversation.properties.createdAt = { type: 'string', format: 'date-time' };

  const { status, stderr, body } = sync(root, spec);

  assert.equal(status, 0, stderr);
  assert.ok(body.includes(`[\`${COMMIT.slice(0, 7)}\`](https://github.com/neo4j-labs/project-nams/commit/${COMMIT})`), body);
  assert.ok(body.includes('[neo4j-labs/project-nams#480](https://github.com/neo4j-labs/project-nams/pull/480)'), body);
  assert.deepEqual(section(body, 'Added operations \\(1\\)'), ['- `POST /v1/conversations`']);
  assert.deepEqual(section(body, 'Changed operations \\(2\\)'), [
    '- `GET /v1/conversations/{id}`: responses',
    '- `GET /v1/conversations`: responses',
  ]);
  assert.deepEqual(section(body, 'Removed operations \\(1\\)'), ['- `GET /v1/version`']);
  assert.match(body, /^A newer bot PR .*replaces this one/m);
  assert.ok(!body.includes(DEV), 'the body names the generated host');
});

test('names the parameters, request and security of a changed operation', () => {
  const root = checkout({ spec: generatedSpec({ paths: createConversation() }), manifest: { ...coverage(), 'POST /v1/conversations': pending() } });
  const spec = generatedSpec({ paths: createConversation() });
  spec.paths['/v1/conversations'].get.parameters = [{ in: 'query', name: 'limit', schema: { type: 'integer' } }];
  spec.paths['/v1/conversations'].post.requestBody.required = false;
  spec.paths['/v1/conversations/{id}'].get.security = [{ ApiKeyAuth: [] }];
  spec.components.securitySchemes.ApiKeyAuth = { type: 'apiKey', in: 'header', name: 'X-API-Key' };

  const { status, stderr, body } = sync(root, spec);

  assert.equal(status, 0, stderr);
  assert.deepEqual(section(body, 'Changed operations \\(3\\)'), [
    '- `GET /v1/conversations/{id}`: security',
    '- `GET /v1/conversations`: parameters',
    '- `POST /v1/conversations`: request',
  ]);
});

test('does not count a change to descriptions, summaries or examples as a changed operation', () => {
  const root = checkout();
  const spec = generatedSpec({ version: '2.2.1' });
  const list = spec.paths['/v1/conversations'].get;
  list.description = 'Lists the conversations of the workspace.';
  list.summary = 'List conversations';
  list.responses[200].description = 'The conversations';
  spec.components.schemas.Conversation.properties.title.description = 'The title';
  spec.components.schemas.Conversation.properties.title.example = 'Planning';

  const { status, stderr, body } = sync(root, spec);

  assert.equal(status, 0, stderr);
  assert.deepEqual(section(body, 'Changed operations \\(0\\)'), []);
  assert.match(body, /NAMS 2\.2\.0 to 2\.2\.1/);
});

test('counts a schema property named description as part of the schema', () => {
  const root = checkout();
  const spec = generatedSpec();
  spec.components.schemas.Conversation.properties.description = { type: 'string' };

  const { status, stderr, body } = sync(root, spec);

  assert.equal(status, 0, stderr);
  assert.deepEqual(section(body, 'Changed operations \\(2\\)'), [
    '- `GET /v1/conversations/{id}`: responses',
    '- `GET /v1/conversations`: responses',
  ]);
});

test('reads a recursive schema', () => {
  const tree = { type: 'object', properties: { children: { type: 'array', items: { $ref: '#/components/schemas/Conversation' } } } };
  const root = checkout({ spec: generatedSpec({ schemas: { Conversation: tree } }) });
  const spec = generatedSpec({ schemas: { Conversation: { ...tree, required: ['children'] } } });

  const { status, stderr, body } = sync(root, spec);

  assert.equal(status, 0, stderr);
  assert.deepEqual(section(body, 'Changed operations \\(2\\)'), [
    '- `GET /v1/conversations/{id}`: responses',
    '- `GET /v1/conversations`: responses',
  ]);
});

test('counts a change to a security scheme as a security change of each operation that uses it', () => {
  const root = checkout();
  const spec = generatedSpec();
  spec.components.securitySchemes.BearerAuth = { type: 'apiKey', in: 'header', name: 'Authorization' };

  const { status, stderr, body } = sync(root, spec);

  assert.equal(status, 0, stderr);
  assert.deepEqual(section(body, 'Changed operations \\(2\\)'), [
    '- `GET /v1/conversations/{id}`: security',
    '- `GET /v1/conversations`: security',
  ]);
});

test('lists the removed operations that an SDK still maps, with the languages that map them', () => {
  const partly = { ...pending(), typescript: 'shortTerm.getConversation', java: 'shortTerm().getConversation' };
  const root = checkout({ manifest: { ...coverage(), 'GET /v1/conversations/{id}': partly } });

  const { status, stderr, body } = sync(root, withoutPaths('/v1/conversations/{id}', '/v1/version'));

  assert.equal(status, 0, stderr);
  assert.deepEqual(section(body, 'Removed operations \\(2\\)'), ['- `GET /v1/conversations/{id}`', '- `GET /v1/version`']);
  assert.deepEqual(section(body, 'Removed operations that an SDK still maps \\(1\\)'), [
    '- `GET /v1/conversations/{id}`: typescript `shortTerm.getConversation`, java `shortTerm().getConversation`',
  ]);
});

test('says so when no removed operation is still mapped', () => {
  const root = checkout();

  const { status, stderr, body } = sync(root, withoutPaths('/v1/version'));

  assert.equal(status, 0, stderr);
  assert.deepEqual(section(body, 'Removed operations that an SDK still maps \\(0\\)'), []);
});

test('records no PR without --pr, and says so in the body', () => {
  const root = checkout();

  const { status, stderr, body } = sync(root, withoutPaths('/v1/version'), ['--commit', COMMIT, '--body', 'body.md']);

  assert.equal(status, 0, stderr);
  const source = JSON.parse(contractFiles(root)['nams-source.json']);
  assert.equal(source.commit, COMMIT);
  assert.ok(!('pullRequest' in source), `nams-source.json records a PR: ${JSON.stringify(source)}`);
  assert.ok(body.includes(`(https://github.com/neo4j-labs/project-nams/commit/${COMMIT})`), body);
  assert.match(body, /no NAMS PR/);
  assert.ok(!body.includes('/pull/'), body);
});

test('refuses bad arguments with a clear message, and changes nothing', () => {
  const cases = [
    [['--pr', '480', '--body', 'body.md'], /--commit/],
    [['--commit', 'development', '--body', 'body.md'], /--commit/],
    [['--commit', COMMIT.toUpperCase(), '--body', 'body.md'], /--commit/],
    [['--commit', COMMIT, '--pr', 'x', '--body', 'body.md'], /--pr/],
    [['--commit', COMMIT, '--pr', '0', '--body', 'body.md'], /--pr/],
    [['--commit', COMMIT, '--body', 'body.md', '--pr'], /--pr/],
    [['--commit', COMMIT, '--pr', '--body', 'body.md'], /--pr/],
    [['--commit', COMMIT, '--pr', '480'], /--body/],
    [['--commit', COMMIT, '--body', 'body.md', '--out', 'contract'], /unknown option --out/],
    [['--commit', COMMIT, '--commit', COMMIT, '--body', 'body.md'], /--commit.*once/],
  ];
  for (const [args, pattern] of cases) {
    const root = checkout();
    const before = contractFiles(root);
    const { status, stderr, body } = sync(root, withoutPaths('/v1/version'), args);
    assert.equal(status, 1, `accepted ${args.join(' ')}`);
    assert.match(stderr, pattern, `for ${args.join(' ')}`);
    assert.deepEqual(contractFiles(root), before);
    assert.equal(body, undefined);
  }
});

test('refuses a generated spec that is missing, not JSON or not OpenAPI 3.0.x', () => {
  const root = checkout();
  const none = spawnSync(process.execPath, [script], { cwd: root, encoding: 'utf8' });
  assert.equal(none.status, 1);
  assert.match(none.stderr, /usage: sync-spec\.js <generated-spec\.json> --commit/);

  const missing = spawnSync(process.execPath, [script, 'nowhere.json', '--commit', COMMIT, '--body', 'body.md'], { cwd: root, encoding: 'utf8' });
  assert.equal(missing.status, 1);
  assert.match(missing.stderr, /^sync-spec: .*nowhere\.json/);

  for (const [spec, pattern] of [['{"openapi": ', /generated-openapi\.json is not JSON/], [{ ...generatedSpec(), openapi: undefined, swagger: '2.0' }, /OpenAPI 3\.0\.x/]]) {
    const result = sync(root, spec);
    assert.equal(result.status, 1);
    assert.match(result.stderr, pattern);
    assert.equal(result.body, undefined);
  }
});

test('refuses to run outside the root of a checkout of this repository', () => {
  const root = mkdtempSync(join(tmpdir(), 'sync-spec-'));

  const { status, stderr } = sync(root, generatedSpec());

  assert.equal(status, 1);
  assert.match(stderr, /contract\/nams-source\.json.*root of a checkout/);
});

test('prints the operation counts of a sync, and that an unchanged spec is unchanged', () => {
  const unchanged = sync(checkout(), generatedSpec());
  assert.match(unchanged.stdout, /^The spec is unchanged/m);

  const partly = { ...pending(), typescript: 'shortTerm.getConversation' };
  const root = checkout({ manifest: { ...coverage(), 'GET /v1/conversations/{id}': partly } });
  const spec = withoutPaths('/v1/conversations/{id}');
  Object.assign(spec.paths, createConversation());
  const { status, stderr, stdout } = sync(root, spec);
  assert.equal(status, 0, stderr);
  assert.match(stdout, /1 added, 0 changed, 1 removed, 1 removed and still mapped/);
});

test('reads the parameters of the path item with those of the operation', () => {
  const root = checkout();
  const moved = generatedSpec();
  const item = moved.paths['/v1/conversations/{id}'];
  item.parameters = item.get.parameters;
  delete item.get.parameters;
  moved.info.version = '2.2.1';
  const unchanged = sync(root, moved);
  assert.equal(unchanged.status, 0, unchanged.stderr);
  assert.deepEqual(section(unchanged.body, 'Changed operations \\(0\\)'), []);

  const retyped = structuredClone(moved);
  retyped.paths['/v1/conversations/{id}'].parameters[0].schema.format = 'uuid';
  const changed = sync(root, retyped);
  assert.equal(changed.status, 0, changed.stderr);
  assert.deepEqual(section(changed.body, 'Changed operations \\(1\\)'), ['- `GET /v1/conversations/{id}`: parameters']);
});
