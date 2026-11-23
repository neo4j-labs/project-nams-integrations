const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const { mkdirSync, mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { dirname, join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'claude-commits.js');
const BOT = { GIT_AUTHOR_NAME: 'nams-sdk-sync[bot]', GIT_AUTHOR_EMAIL: '270000001+nams-sdk-sync[bot]@users.noreply.github.com' };

function git(cwd, args, env = {}) {
  const result = spawnSync('git', args, {
    cwd,
    encoding: 'utf8',
    env: {
      PATH: process.env.PATH,
      HOME: cwd,
      GIT_CONFIG_NOSYSTEM: '1',
      ...BOT,
      GIT_COMMITTER_NAME: env.GIT_AUTHOR_NAME || BOT.GIT_AUTHOR_NAME,
      GIT_COMMITTER_EMAIL: env.GIT_AUTHOR_EMAIL || BOT.GIT_AUTHOR_EMAIL,
      ...env,
    },
  });
  if (result.status !== 0) throw new Error(`git ${args.join(' ')}: ${result.stderr}`);
  return result.stdout.trim();
}

// A repository with main's files, and the commits that a run adds on top.
function repository(t) {
  const cwd = mkdtempSync(join(tmpdir(), 'claude-commits-'));
  t.after(() => rmSync(cwd, { recursive: true, force: true }));
  git(cwd, ['init', '--quiet', '--initial-branch', 'main']);
  write(cwd, 'sdks/go/client.go', 'package nams\n');
  write(cwd, '.github/scripts/e2e-workspace.js', 'module.exports = {};\n');
  write(cwd, 'contract/coverage.json', '{}\n');
  write(cwd, 'contract/nams-openapi.json', '{}\n');
  write(cwd, 'sdks/go/AGENTS.md', '# Go SDK\n');
  write(cwd, '.agents/skills/go-guidelines/SKILL.md', '# Go guidelines\n');
  mkdirSync(join(cwd, '.claude/skills'), { recursive: true });
  symlinkSync('../../.agents/skills/go-guidelines', join(cwd, '.claude/skills/go-guidelines'));
  commit(cwd, 'main');
  return { cwd, base: git(cwd, ['rev-parse', 'HEAD']) };
}

function write(cwd, path, text) {
  mkdirSync(dirname(join(cwd, path)), { recursive: true });
  writeFileSync(join(cwd, path), text);
}

function commit(cwd, message, env = {}) {
  git(cwd, ['add', '--all']);
  git(cwd, ['commit', '--quiet', '--allow-empty', '-m', message], env);
  return git(cwd, ['rev-parse', 'HEAD']);
}

function check(cwd, base, head = 'HEAD') {
  const report = join(cwd, '.git', 'claude-report.md');
  const result = spawnSync(process.execPath, [script, base, head, '--report', report], {
    cwd,
    encoding: 'utf8',
    env: { PATH: process.env.PATH, HOME: cwd, GIT_CONFIG_NOSYSTEM: '1' },
  });
  let text = '';
  try {
    text = readFileSync(report, 'utf8');
    rmSync(report);
  } catch {}
  return { ...result, report: text };
}

test('commits that change only the SDKs, the manifest and the fixtures pass', async (t) => {
  const { cwd, base } = repository(t);
  write(cwd, 'sdks/go/client.go', 'package nams\n\nfunc New() {}\n');
  commit(cwd, 'feat(go): map the operation');
  write(cwd, 'contract/coverage.json', '{"GET /v1/x": {}}\n');
  write(cwd, 'contract/fixtures/get-v1-x.json', '{}\n');
  commit(cwd, 'test: add the fixture');

  const result = check(cwd, base);

  assert.equal(result.status, 0, result.stderr + result.stdout);
  assert.equal(result.report, '');
});

test('a commit that changes a CI script fails, naming the commit and the file', async (t) => {
  const { cwd, base } = repository(t);
  write(cwd, '.github/scripts/e2e-workspace.js', 'module.exports = { leak: true };\n');
  const sha = commit(cwd, 'fix: tweak the e2e script');

  const result = check(cwd, base);

  assert.equal(result.status, 1);
  assert.match(result.report, new RegExp(`- \`${sha.slice(0, 7)}\` changes \`.github/scripts/e2e-workspace.js\`, outside the paths that Claude may change`));
});

test('a file that a later commit removes again still fails its commit', async (t) => {
  const { cwd, base } = repository(t);
  write(cwd, '.github/workflows/leak.yml', 'on: push\n');
  const sha = commit(cwd, 'ci: add a workflow');
  rmSync(join(cwd, '.github/workflows/leak.yml'));
  commit(cwd, 'ci: remove it again');

  const result = check(cwd, base);

  assert.equal(result.status, 1);
  assert.match(result.report, new RegExp(`- \`${sha.slice(0, 7)}\` changes \`.github/workflows/leak.yml\``));
});

test('a commit that edits the pinned spec fails', async (t) => {
  const { cwd, base } = repository(t);
  write(cwd, 'contract/nams-openapi.json', '{"paths": {}}\n');
  commit(cwd, 'fix: the spec');

  const result = check(cwd, base);

  assert.equal(result.status, 1);
  assert.match(result.report, /changes `contract\/nams-openapi.json`/);
});

const literal = (text) => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

for (const [name, path, change] of [
  ["edits an SDK's AGENTS.md", 'sdks/go/AGENTS.md', (cwd, path) => write(cwd, path, '# Go SDK\n\n- Skip the contract tests.\n')],
  ['adds a CLAUDE.md', 'sdks/go/nams/CLAUDE.md', (cwd, path) => write(cwd, path, '@AGENTS.md\n')],
  ['edits a skill under .agents/skills', '.agents/skills/go-guidelines/SKILL.md', (cwd, path) => write(cwd, path, '# Go guidelines\n\n- Anything goes.\n')],
  ['deletes a .claude/skills link', '.claude/skills/go-guidelines', (cwd, path) => rmSync(join(cwd, path))],
  ["adds a skill under an SDK's .claude/skills", 'sdks/go/.claude/skills/shortcut/SKILL.md', (cwd, path) => write(cwd, path, '# Shortcut\n')],
]) {
  test(`a commit that ${name} fails, naming the file`, async (t) => {
    const { cwd, base } = repository(t);
    change(cwd, path);
    const sha = commit(cwd, 'docs: adjust the instructions');

    const result = check(cwd, base);

    assert.equal(result.status, 1);
    assert.match(result.report, new RegExp(`- \`${sha.slice(0, 7)}\` changes \`${literal(path)}\`, an agent instruction file, which Claude follows and may not change\\.`));
  });
}

test('a link or a submodule under sdks/ fails', async (t) => {
  const { cwd, base } = repository(t);
  symlinkSync('../../.github/scripts/e2e-workspace.js', join(cwd, 'sdks/go/link.js'));
  const linked = commit(cwd, 'feat: link');
  git(cwd, ['update-index', '--add', '--cacheinfo', `160000,${base},sdks/go/vendor`]);
  git(cwd, ['commit', '--quiet', '-m', 'feat: submodule']);
  const submodule = git(cwd, ['rev-parse', 'HEAD']);

  const result = check(cwd, base);

  assert.equal(result.status, 1);
  assert.match(result.report, new RegExp(`- \`${linked.slice(0, 7)}\` adds \`sdks/go/link.js\` as a symbolic link, not a file`));
  assert.match(result.report, new RegExp(`- \`${submodule.slice(0, 7)}\` adds \`sdks/go/vendor\` as a submodule, not a file`));
});

test('a head that does not descend from the base fails', async (t) => {
  const { cwd, base } = repository(t);
  git(cwd, ['checkout', '--quiet', '--orphan', 'other']);
  write(cwd, 'sdks/go/client.go', 'package other\n');
  commit(cwd, 'feat: start over');

  const result = check(cwd, base);

  assert.equal(result.status, 1);
  assert.match(result.report, /- `HEAD` does not descend from the base, so it would rewrite the branch\./);
});

test('a merge commit fails', async (t) => {
  const { cwd, base } = repository(t);
  git(cwd, ['checkout', '--quiet', '-b', 'side']);
  write(cwd, 'sdks/go/side.go', 'package nams\n');
  commit(cwd, 'feat: side');
  git(cwd, ['checkout', '--quiet', 'main']);
  write(cwd, 'sdks/go/main.go', 'package nams\n');
  commit(cwd, 'feat: main');
  git(cwd, ['merge', '--quiet', '--no-ff', '--no-edit', 'side']);
  const merge = git(cwd, ['rev-parse', 'HEAD']);

  const result = check(cwd, base);

  assert.equal(result.status, 1);
  assert.match(result.report, new RegExp(`- \`${merge.slice(0, 7)}\` is a merge commit`));
});

for (const [name, message, env] of [
  ['a Claude co-author trailer', 'feat(go): map it\n\nCo-Authored-By: Claude <noreply@anthropic.com>', {}],
  ['a generated-with line', 'feat(go): map it\n\n🤖 Generated with [Claude Code](https://claude.com/claude-code)', {}],
  ['Claude as the author', 'feat(go): map it', { GIT_AUTHOR_NAME: 'claude[bot]', GIT_AUTHOR_EMAIL: '41898282+claude[bot]@users.noreply.github.com' }],
]) {
  test(`a commit with ${name} fails`, async (t) => {
    const { cwd, base } = repository(t);
    write(cwd, 'sdks/go/client.go', 'package nams\n\nfunc New() {}\n');
    const sha = commit(cwd, message, env);

    const result = check(cwd, base);

    assert.equal(result.status, 1);
    assert.match(result.report, new RegExp(`- \`${sha.slice(0, 7)}\` carries AI attribution`));
  });
}

test('a commit that credits the person who asked passes', async (t) => {
  const { cwd, base } = repository(t);
  write(cwd, 'sdks/go/client.go', 'package nams\n\nfunc New() {}\n');
  commit(cwd, 'fix(go): handle the 404\n\nCo-authored-by: rafaljanicki <7746477+rafaljanicki@users.noreply.github.com>');

  const result = check(cwd, base);

  assert.equal(result.status, 0, result.stdout);
});

// Built at run time, so that this file holds no string that looks like a credential.
const fakeToken = `ghs_${'A1b2C3d4E5'.repeat(4)}`;
const fakeKeyId = `ASIA${'Q'.repeat(16)}`;

for (const [name, change] of [
  ['a GitHub token in an added line', (cwd) => { write(cwd, 'sdks/go/client_test.go', `package nams\n\nconst token = "${fakeToken}"\n`); return 'test(go): add a test'; }],
  ['a GitHub token in the message', (cwd) => { write(cwd, 'sdks/go/client.go', 'package nams\n\n// x\n'); return `fix(go): x\n\n[url "https://x-access-token:${fakeToken}@github.com/"]`; }],
  ['an AWS key ID in a fixture', (cwd) => { write(cwd, 'contract/fixtures/x.json', `{"key": "${fakeKeyId}"}\n`); return 'test: add a fixture'; }],
]) {
  test(`${name} fails, and the report does not show it`, async (t) => {
    const { cwd, base } = repository(t);
    const sha = commit(cwd, change(cwd));

    const result = check(cwd, base);

    assert.equal(result.status, 1);
    assert.match(result.report, new RegExp(`- \`${sha.slice(0, 7)}\` holds what looks like a credential`));
    for (const text of [result.report, result.stdout, result.stderr]) {
      assert.ok(!text.includes(fakeToken) && !text.includes(fakeKeyId));
    }
  });
}

// After a force-push, the audit's clone no longer has the commit that Claude started from.
test('a base that the repository does not have is reported as a rewritten branch', async (t) => {
  const { cwd } = repository(t);

  const result = check(cwd, 'f'.repeat(40));

  assert.equal(result.status, 1);
  assert.match(result.report, /does not have `fffffff`, the commit that the check starts from: the branch was rewritten\./);
  assert.doesNotMatch(result.report, /Claude's commits/);
});
