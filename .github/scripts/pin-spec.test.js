const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const { mkdtempSync, readFileSync, writeFileSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'pin-spec.js');
const DEV = 'nams.dev.example.test';
const COMMIT = '468cd444d238992eff57dda355e37063ffdb80e7';

function generatedSpec(overrides = {}) {
  return {
    openapi: '3.0.3',
    info: { title: 'NAMS Memory API', version: '2.2.0' },
    servers: [{ url: `https://${DEV}/` }],
    paths: {
      '/v1/auth/refresh': {
        post: { description: `**Auth service base URL:** \`https://${DEV}\`\n\nRefresh.` },
      },
    },
    ...overrides,
  };
}

function pin(spec, args = ['--commit', COMMIT, '--pr', '477']) {
  const dir = mkdtempSync(join(tmpdir(), 'pin-spec-'));
  const input = join(dir, 'openapi.json');
  writeFileSync(input, typeof spec === 'string' ? spec : JSON.stringify(spec, null, 2));
  const out = join(dir, 'contract');
  const result = spawnSync(process.execPath, [script, input, ...args, '--out', out], { encoding: 'utf8' });
  return { ...result, out };
}

test('pins the spec with the production host in place of the host it names', () => {
  const { status, stderr, out } = pin(generatedSpec());
  assert.equal(status, 0, stderr);

  const text = readFileSync(join(out, 'nams-openapi.json'), 'utf8');
  assert.ok(!text.includes(DEV), 'the pinned spec still names the generated host');
  const spec = JSON.parse(text);
  assert.deepEqual(spec.servers, [{ url: 'https://memory.neo4jlabs.com/' }]);
  assert.match(spec.paths['/v1/auth/refresh'].post.description, /`https:\/\/memory\.neo4jlabs\.com`/);
});

test('records the NAMS commit, PR, info.version and the SHA-256 of the pinned file', () => {
  const { status, stderr, out } = pin(generatedSpec());
  assert.equal(status, 0, stderr);

  const bytes = readFileSync(join(out, 'nams-openapi.json'));
  const source = JSON.parse(readFileSync(join(out, 'nams-source.json'), 'utf8'));
  assert.deepEqual(source, {
    repository: 'neo4j-labs/project-nams',
    commit: COMMIT,
    pullRequest: 477,
    infoVersion: '2.2.0',
    sha256: createHash('sha256').update(bytes).digest('hex'),
  });
});

test('writes the same bytes when the generated spec is unchanged', () => {
  const first = pin(generatedSpec());
  const second = pin(generatedSpec());
  assert.equal(
    readFileSync(join(first.out, 'nams-openapi.json'), 'utf8'),
    readFileSync(join(second.out, 'nams-openapi.json'), 'utf8'),
  );
});

test('refuses a spec that is not OpenAPI 3.0.x', () => {
  for (const version of [{ swagger: '2.0', openapi: undefined }, { openapi: '3.1.0' }]) {
    const { status, stderr } = pin(generatedSpec(version));
    assert.equal(status, 1);
    assert.match(stderr, /OpenAPI 3\.0\.x/);
  }
});

test('refuses to run without the NAMS commit and PR', () => {
  for (const args of [['--pr', '477'], ['--commit', COMMIT], ['--commit', 'main', '--pr', '477'], ['--commit', COMMIT, '--pr', 'x']]) {
    const { status, stderr } = pin(generatedSpec(), args);
    assert.equal(status, 1, `accepted ${args.join(' ')}`);
    assert.match(stderr, /--commit|--pr/);
  }
});
