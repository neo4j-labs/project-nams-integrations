const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const { cpSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { dirname, join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'release-version.js');
const NAMS_PEER = '@neo4j-labs/nams';

const KEEP_A_CHANGELOG = [
  'sdks/typescript/CHANGELOG.md',
  'sdks/python/CHANGELOG.md',
  'sdks/go/CHANGELOG.md',
  'sdks/csharp/CHANGELOG.md',
  'sdks/java/CHANGELOG.md',
];
const PROVIDER_CHANGELOG = 'sdks/typescript/packages/vercel-ai-provider/CHANGELOG.md';
const R_NEWS = 'sdks/rlang/neo4j.nams/NEWS.md';

const literal = (text) => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

function json(value) {
  return `${JSON.stringify(value, null, 2)}\n`;
}

function versionFiles(version, peer = `~${version.replace(/\.\d+$/, '.0')}`) {
  return {
    'sdks/typescript/package.json': json({ name: '@neo4j-labs/nams', version }),
    'sdks/typescript/package-lock.json': json({
      name: '@neo4j-labs/nams', version, lockfileVersion: 3, packages: { '': { name: '@neo4j-labs/nams', version } },
    }),
    'sdks/typescript/src/version.ts': `/** Package version. */\nexport const VERSION = "${version}";\n`,
    'sdks/typescript/packages/vercel-ai-provider/package.json': json({
      name: '@neo4j-labs/nams-ai-provider', version, peerDependencies: { ai: '^7.0.0', [NAMS_PEER]: peer },
    }),
    'sdks/typescript/packages/vercel-ai-provider/package-lock.json': json({
      name: '@neo4j-labs/nams-ai-provider',
      version,
      lockfileVersion: 3,
      packages: {
        '': { name: '@neo4j-labs/nams-ai-provider', version, peerDependencies: { ai: '^7.0.0', [NAMS_PEER]: peer } },
        '../..': { name: '@neo4j-labs/nams', version },
      },
    }),
    'sdks/python/pyproject.toml': `[project]\nname = "neo4j-nams"\nversion = "${version}"\n\n[project.optional-dependencies]\nlanggraph = ["langgraph>=0.2.0"]\n`,
    'sdks/python/neo4j_nams/__init__.py': `"""NAMS client."""\n\n__version__ = "${version}"\n`,
    'sdks/csharp/src/Neo4j.Nams/Neo4j.Nams.csproj': `<Project Sdk="Microsoft.NET.Sdk">\n  <PropertyGroup>\n    <PackageId>Neo4j.Nams</PackageId>\n    <Version>${version}</Version>\n  </PropertyGroup>\n</Project>\n`,
    'sdks/rlang/neo4j.nams/DESCRIPTION': `Package: neo4j.nams\nVersion: ${version}\nLicense: Apache License (>= 2)\n`,
    'sdks/java/pom.xml': `<project>\n  <version>\${revision}</version>\n  <properties>\n    <revision>${version}</revision>\n  </properties>\n</project>\n`,
    ...Object.fromEntries(KEEP_A_CHANGELOG.map((path) => [path, `# Changelog\n\n## [Unreleased]\n\n## [${version}] - 2026-12-08\n`])),
    [PROVIDER_CHANGELOG]: `# Changelog\n\n## Unreleased\n\n## ${version} - 2026-12-08\n`,
    [R_NEWS]: `# neo4j.nams ${version}\n`,
  };
}

function packages(version, { peer, overrides = {} } = {}) {
  const files = { ...versionFiles(version, peer), ...overrides };
  const root = mkdtempSync(join(tmpdir(), 'release-version-'));
  for (const [path, text] of Object.entries(files)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), text);
  }
  return root;
}

function run(root, ...args) {
  return spawnSync(process.execPath, [script, ...args, '--root', root], { encoding: 'utf8' });
}

test('check passes when every package carries the version of the tag', () => {
  const result = run(packages('0.7.0'), 'check', 'v0.7.0');
  assert.equal(result.status, 0, result.stderr);
});

test('check fails and names each file that carries another version', () => {
  const root = packages('0.7.0', {
    overrides: {
      'sdks/python/neo4j_nams/__init__.py': '__version__ = "0.1.0"\n',
      'sdks/rlang/neo4j.nams/DESCRIPTION': 'Package: neo4j.nams\nVersion: 0.2.0\n',
    },
  });
  const result = run(root, 'check', 'v0.7.0');
  assert.equal(result.status, 1);
  assert.match(result.stderr, /sdks\/python\/neo4j_nams\/__init__\.py: __version__ is 0\.1\.0/);
  assert.match(result.stderr, /sdks\/rlang\/neo4j\.nams\/DESCRIPTION: Version is 0\.2\.0/);
  assert.doesNotMatch(result.stderr, /pyproject/);
});

test('check fails and names each changelog that has no heading for the version of the tag', () => {
  const root = packages('1.0.0', {
    overrides: {
      [KEEP_A_CHANGELOG[3]]: '# Changelog\n\n## [Unreleased]\n\n- A change.\n\n## [0.7.0] - 2026-12-01\n',
      [PROVIDER_CHANGELOG]: '# Changelog\n\n## Unreleased\n\n## 1.0.1 - 2026-12-08\n',
      [R_NEWS]: '# neo4j.nams (development version)\n\n* A feature.\n',
    },
  });
  const result = run(root, 'check', 'v1.0.0');
  assert.equal(result.status, 1);
  for (const path of [KEEP_A_CHANGELOG[3], PROVIDER_CHANGELOG, R_NEWS]) {
    assert.match(result.stderr, new RegExp(`${literal(path)}: no heading for 1\\.0\\.0`), path);
  }
  assert.equal(result.stderr.match(/no heading/g).length, 3);
});

test('check rejects a tag that is not vX.Y.Z', () => {
  const root = packages('0.7.0');
  for (const tag of ['0.7.0', 'v0.7', 'v0.7.0-rc.1', 'typescript-v0.7.0']) {
    const result = run(root, 'check', tag);
    assert.equal(result.status, 1, tag);
    assert.match(result.stderr, /is not a release tag vX\.Y\.Z/, tag);
  }
});

test('check fails when the provider does not accept @neo4j-labs/nams at the tag version', () => {
  for (const peer of ['~0.6.0', '~0.7.2', '^0.7.0', '>=0.7.0']) {
    const result = run(packages('0.7.1', { peer }), 'check', 'v0.7.1');
    assert.equal(result.status, 1, peer);
    assert.match(result.stderr, new RegExp(`package\\.json: peerDependencies\\["@neo4j-labs/nams"\\] is ${literal(peer)}, which does not accept 0\\.7\\.1; use ~0\\.7\\.0`), peer);
    assert.match(result.stderr, /package-lock\.json: packages\[""\]\.peerDependencies\["@neo4j-labs\/nams"\]/, peer);
  }
  assert.equal(run(packages('0.7.1', { peer: '~0.7.0' }), 'check', 'v0.7.1').status, 0);
});

const REPO = join(__dirname, '..', '..');
const CHANGELOGS = [...KEEP_A_CHANGELOG, PROVIDER_CHANGELOG, R_NEWS];
const VERSION_FILES = Object.keys(versionFiles('0.0.0')).filter((path) => !CHANGELOGS.includes(path));

const R_DEVELOPMENT = '# neo4j.nams (development version)';

function copyOfRepoVersionFiles() {
  const root = mkdtempSync(join(tmpdir(), 'release-version-repo-'));
  for (const path of [...VERSION_FILES, ...CHANGELOGS]) cpSync(join(REPO, path), join(root, path));
  // From a release until the next R change, NEWS.md has no development heading.
  const news = readFileSync(join(root, R_NEWS), 'utf8');
  if (!news.split('\n').includes(R_DEVELOPMENT)) writeFileSync(join(root, R_NEWS), `${R_DEVELOPMENT}\n\n${news}`);
  return root;
}

test('set writes the version to every file of the repository, so that check passes', () => {
  const root = copyOfRepoVersionFiles();
  const changelogs = Object.fromEntries(CHANGELOGS.map((path) => [path, readFileSync(join(root, path), 'utf8')]));
  const result = run(root, 'set', '9.8.7');
  assert.equal(result.status, 0, result.stderr);
  const checked = run(root, 'check', 'v9.8.7');
  assert.equal(checked.status, 0, checked.stderr);

  for (const path of VERSION_FILES) {
    const before = readFileSync(join(REPO, path), 'utf8').split('\n');
    const after = readFileSync(join(root, path), 'utf8').split('\n');
    assert.equal(after.length, before.length, path);
    const changed = after.filter((line, index) => line !== before[index]);
    assert.ok(changed.length > 0, `${path} is unchanged`);
    for (const line of changed) assert.match(line, /9\.8\.7|~9\.8\.0/, `${path}: ${line}`);
  }

  const unreleased = {
    ...Object.fromEntries(KEEP_A_CHANGELOG.map((path) => [path, '## [Unreleased]\n'])),
    [PROVIDER_CHANGELOG]: '## Unreleased\n',
    [R_NEWS]: `${R_DEVELOPMENT}\n`,
  };
  for (const path of CHANGELOGS) {
    const before = changelogs[path];
    const after = readFileSync(join(root, path), 'utf8');
    const released = /^#+ (?:neo4j\.nams )?\[?9\.8\.7\]?.*\n/m.exec(after);
    assert.ok(released, `${path} has no 9.8.7 heading`);
    assert.equal(
      after.slice(released.index + released[0].length),
      before.slice(before.indexOf(unreleased[path]) + unreleased[path].length),
      `${path}: the entries move under the 9.8.7 heading`,
    );
  }
});

function unreleasedChangelogs() {
  return {
    ...Object.fromEntries(KEEP_A_CHANGELOG.map((path) => [
      path, '# Changelog\n\n## [Unreleased]\n\n### Added\n\n- A change.\n\n## 0.6.0 — 2026-10-22\n',
    ])),
    [PROVIDER_CHANGELOG]: '# Changelog\n\n## Unreleased\n\n### Fixed\n\n- A fix.\n\n## 0.5.0 — 2026-10-27\n',
    [R_NEWS]: '# neo4j.nams (development version)\n\n## New features\n\n* A feature.\n',
  };
}

function today() {
  return new Date().toISOString().slice(0, 10);
}

test('set turns each unreleased heading into the version heading, with a new unreleased heading above', () => {
  const root = packages('0.7.0', { overrides: unreleasedChangelogs() });
  const before = today();
  const result = run(root, 'set', '1.0.0');
  assert.equal(result.status, 0, result.stderr);
  const date = [before, today()].find((day) => readFileSync(join(root, PROVIDER_CHANGELOG), 'utf8').includes(day));

  for (const path of KEEP_A_CHANGELOG) {
    assert.equal(
      readFileSync(join(root, path), 'utf8'),
      `# Changelog\n\n## [Unreleased]\n\n## [1.0.0] - ${date}\n\n### Added\n\n- A change.\n\n## 0.6.0 — 2026-10-22\n`,
      path,
    );
  }
  assert.equal(
    readFileSync(join(root, PROVIDER_CHANGELOG), 'utf8'),
    `# Changelog\n\n## Unreleased\n\n## 1.0.0 - ${date}\n\n### Fixed\n\n- A fix.\n\n## 0.5.0 — 2026-10-27\n`,
  );
  assert.equal(readFileSync(join(root, R_NEWS), 'utf8'), '# neo4j.nams 1.0.0\n\n## New features\n\n* A feature.\n');
});

test('set fails and names the changelog that has no unreleased heading, and writes nothing', () => {
  for (const path of [...KEEP_A_CHANGELOG, PROVIDER_CHANGELOG, R_NEWS]) {
    const changelogs = { ...unreleasedChangelogs(), [path]: '# Changelog\n\n## [0.7.0] - 2026-12-08\n' };
    const root = packages('0.7.0', { overrides: changelogs });
    const result = run(root, 'set', '1.0.0');
    assert.equal(result.status, 1, path);
    assert.match(result.stderr, new RegExp(`${literal(path)}: no .*heading`), path);
    assert.match(readFileSync(join(root, 'sdks/python/neo4j_nams/__init__.py'), 'utf8'), /0\.7\.0/, path);
    for (const [other, text] of Object.entries(changelogs)) assert.equal(readFileSync(join(root, other), 'utf8'), text, other);
  }
});

test('set fails and names the changelog that already has a heading for the version', () => {
  const released = {
    [KEEP_A_CHANGELOG[2]]: '# Changelog\n\n## [Unreleased]\n\n## [1.0.0] - 2026-12-01\n',
    [PROVIDER_CHANGELOG]: '# Changelog\n\n## Unreleased\n\n## 1.0.0 - 2026-12-01\n',
    [R_NEWS]: '# neo4j.nams (development version)\n\n# neo4j.nams 1.0.0\n',
  };
  for (const [path, text] of Object.entries(released)) {
    const root = packages('0.7.0', { overrides: { ...unreleasedChangelogs(), [path]: text } });
    const result = run(root, 'set', '1.0.0');
    assert.equal(result.status, 1, path);
    assert.match(result.stderr, new RegExp(`${literal(path)}: .*1\\.0\\.0`), path);
  }
});

test('set rejects a version that is not X.Y.Z', () => {
  const result = run(packages('0.7.0'), 'set', 'v0.8.0');
  assert.equal(result.status, 1);
  assert.match(result.stderr, /is not a version X\.Y\.Z/);
});
