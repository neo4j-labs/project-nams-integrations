const assert = require('node:assert/strict');
const { execFile } = require('node:child_process');
const { mkdtempSync, writeFileSync } = require('node:fs');
const { createServer } = require('node:http');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'release-notes.js');

const SOURCE = {
  repository: 'neo4j-labs/project-nams',
  commit: '468cd444d238992eff57dda355e37063ffdb80e7',
  pullRequest: 477,
  infoVersion: '2.2.0',
  sha256: '12000a03827541809a03ed09577872a55b735078c9f72af039119e3802e45d85',
};

const PRODUCTION = {
  version: '2.2.0',
  released: '2026-11-09',
  commit: 'dc1e9e12d49b30152299fc7f999962b71d951076',
  environment: 'production',
};

async function notes(tag, { status = 200, body = JSON.stringify(PRODUCTION), flags = [] } = {}) {
  const server = createServer((request, response) => {
    response.writeHead(request.url === '/v1/version' ? status : 404, { 'Content-Type': 'application/json' });
    response.end(body);
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const dir = mkdtempSync(join(tmpdir(), 'release-notes-'));
  const sourcePath = join(dir, 'nams-source.json');
  writeFileSync(sourcePath, JSON.stringify(SOURCE));
  const args = [script, tag, '--endpoint', `http://127.0.0.1:${server.address().port}`, '--source', sourcePath, ...flags];
  try {
    return await new Promise((resolve) => {
      execFile(process.execPath, args, (error, stdout, stderr) => resolve({ status: error ? error.code : 0, stdout, stderr }));
    });
  } finally {
    server.close();
  }
}

test('states the NAMS version that production runs and the NAMS commit of the pinned spec', async () => {
  const result = await notes('v0.7.0');
  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stdout, /NAMS 2\.2\.0 \(commit `dc1e9e1`, released 2026-11-09\)/);
  assert.match(result.stdout, /pinned spec of NAMS commit `468cd444d238992eff57dda355e37063ffdb80e7` \(`info\.version` 2\.2\.0\)/);
  assert.doesNotMatch(result.stdout, /project-nams(?!-integrations)|#477/);
});

test('lists where each SDK is published at the version of the tag', async () => {
  const { stdout } = await notes('v0.7.0');
  for (const line of [
    '| TypeScript | [`@neo4j-labs/nams` 0.7.0](https://www.npmjs.com/package/@neo4j-labs/nams/v/0.7.0) |',
    '| Vercel AI SDK provider | [`@neo4j-labs/nams-ai-provider` 0.7.0](https://www.npmjs.com/package/@neo4j-labs/nams-ai-provider/v/0.7.0) |',
    '| Python | [`neo4j-nams` 0.7.0](https://pypi.org/project/neo4j-nams/0.7.0/) |',
    '| C# | [`Neo4j.Nams` 0.7.0](https://www.nuget.org/packages/Neo4j.Nams/0.7.0) |',
    '| Java | [`com.neo4jlabs:neo4j-nams` 0.7.0](https://central.sonatype.com/artifact/com.neo4jlabs/neo4j-nams/0.7.0) |',
    '| Go | `go get github.com/neo4j-labs/project-nams-integrations/sdks/go@v0.7.0` |',
    '| R | `neo4j.nams_0.7.0.tar.gz`, attached to this release |',
  ]) {
    assert.ok(stdout.includes(line), `missing: ${line}\n${stdout}`);
  }
});

test('names no NuGet package when the release has none', async () => {
  const { status, stdout, stderr } = await notes('v0.7.0', { flags: ['--without-nuget'] });
  assert.equal(status, 0, stderr);
  assert.ok(stdout.includes('| C# | Not on nuget.org yet |'), stdout);
  assert.doesNotMatch(stdout, /nuget\.org\/packages|nupkg/);
  assert.ok(stdout.includes('| Python | [`neo4j-nams` 0.7.0]'), stdout);
});

test('fails when production does not report its version', async () => {
  const unavailable = await notes('v0.7.0', { status: 503 });
  assert.equal(unavailable.status, 1);
  assert.match(unavailable.stderr, /HTTP 503/);

  const incomplete = await notes('v0.7.0', { body: JSON.stringify({ version: '2.2.0' }) });
  assert.equal(incomplete.status, 1);
  assert.match(incomplete.stderr, /no version or commit/);
});

test('rejects a tag that is not vX.Y.Z', async () => {
  const result = await notes('typescript-v0.7.0');
  assert.equal(result.status, 1);
  assert.match(result.stderr, /is not a release tag vX\.Y\.Z/);
});
