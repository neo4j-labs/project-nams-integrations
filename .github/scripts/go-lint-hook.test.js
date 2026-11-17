const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const { chmodSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'go-lint-hook.js');
const root = realpathSync(join(__dirname, '..', '..'));
const pinned = readFileSync(join(root, '.github/workflows/client-tests.yml'), 'utf8')
  .match(/golangci-lint-action@.*\n\s+with:\n\s+version: (v\d+\.\d+\.\d+)/)[1];
const install = `curl -sSfL https://golangci-lint.run/install.sh | sh -s -- -b "$(go env GOPATH)/bin" ${pinned}`;
const blocked = 'Commit blocked: fix the issues above and commit again. Never use --no-verify.';

// Stand-ins for go, gofmt and golangci-lint that print the output the real
// tools printed for the same code.
function fakeTools(t, tools) {
  const dir = mkdtempSync(join(tmpdir(), 'go-lint-hook-'));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const bin = join(dir, 'bin');
  mkdirSync(bin);
  const fake = (name, body) => {
    writeFileSync(join(bin, name), `#!/bin/sh\n${body}\n`);
    chmodSync(join(bin, name), 0o755);
  };
  const out = (name, text) => {
    writeFileSync(join(dir, name), text);
    return `cat '${join(dir, name)}'`;
  };
  const go = tools.go || {};
  fake('go', [
    `if [ "$1" = env ]; then echo '${dir}'; exit 0; fi`,
    `${out('vet.out', go.vet || '')} >&2`,
    `exit ${go.vetCode || 0}`,
  ].join('\n'));
  fake('gofmt', `${out('gofmt.out', tools.gofmt || '')}\nexit 0`);
  if (tools.golangci) {
    const lint = tools.golangci;
    fake('golangci-lint', [
      `if [ "$1" = version ]; then echo '${lint.version || pinned.slice(1)}'; exit 0; fi`,
      out('lint.json', JSON.stringify({ Issues: lint.issues || [] })),
      `${out('lint.err', lint.stderr || '')} >&2`,
      `exit ${lint.code ?? (lint.issues?.length ? 1 : 0)}`,
    ].join('\n'));
  }
  return bin;
}

function hook(t, tools, staged) {
  const bin = fakeTools(t, tools);
  const result = spawnSync(process.execPath, [script, ...staged], {
    cwd: root,
    env: { ...process.env, PATH: `${bin}:/usr/bin:/bin` },
    encoding: 'utf8',
  });
  return { code: result.status, output: result.stdout + result.stderr };
}

test('Go lint hook', async (t) => {
  await t.test('blocks with the install command when golangci-lint is missing', (t) => {
    const result = hook(t, {}, ['sdks/go/nams/client.go']);
    assert.equal(result.code, 1);
    assert.equal(result.output, [
      `golangci-lint is not installed. The hook needs ${pinned}, the version that CI pins. Install it: ${install}`,
      blocked,
      '',
    ].join('\n'));
  });

  await t.test('blocks with the install command when golangci-lint is not the version that CI pins', (t) => {
    const result = hook(t, { golangci: { version: '2.11.4' } }, ['sdks/go/nams/client.go']);
    assert.equal(result.code, 1);
    assert.equal(result.output, [
      `golangci-lint 2.11.4 is installed. The hook needs ${pinned}, the version that CI pins. Install it: ${install}`,
      blocked,
      '',
    ].join('\n'));
  });

  await t.test('says nothing when the staged Go files are clean', (t) => {
    const result = hook(t, { golangci: {} }, ['sdks/go/nams/client.go']);
    assert.deepEqual(result, { code: 0, output: '' });
  });

  await t.test('reports a file that gofmt would change at its first changed line', (t) => {
    const gofmt = [
      'diff sdks/go/nams/client.go.orig sdks/go/nams/client.go',
      '--- sdks/go/nams/client.go.orig',
      '+++ sdks/go/nams/client.go',
      '@@ -9,7 +9,7 @@',
      ' var errBad = errors.New("bad")',
      ' ',
      ' func badErrcheck() {',
      '-  os.Remove("x")',
      '+\tos.Remove("x")',
      ' }',
      ' ',
      ' func badErrorlint(err error) bool {',
      '@@ -30,4 +30,4 @@',
      '-func  later() {}',
      '+func later() {}',
      '',
    ].join('\n');
    const result = hook(t, { gofmt, golangci: {} }, ['sdks/go/nams/client.go', 'sdks/go/nams/types.go']);
    assert.equal(result.code, 1);
    assert.equal(result.output, [
      'sdks/go/nams/client.go:12: the file is not formatted as gofmt formats it. Fix: run gofmt -w sdks/go/nams/client.go.',
      blocked,
      '',
    ].join('\n'));
  });

  await t.test('reports the linters\' issues in the staged files, with the fix a linter suggests', (t) => {
    const issue = (linter, file, line, text, fix) => ({
      FromLinter: linter,
      Text: text,
      Pos: { Filename: join(root, 'sdks/go', file), Line: line, Column: 1 },
      ...(fix && { SuggestedFixes: [{ Message: fix, TextEdits: [] }] }),
    });
    const issues = [
      issue('errorlint', 'nams/client.go', 16, 'comparing with == will fail on wrapped errors. Use errors.Is to check for a specific error', 'Use errors.Is() to compare errors'),
      issue('revive', 'nams/client.go', 19, 'exported: exported function BadNoDoc should have comment or be unexported'),
      issue('testifylint', 'nams/client_test.go', 10, 'empty: use assert.Empty', 'Replace `Equal` with `Empty`'),
      issue('unused', 'nams/types.go', 9, 'var errBad is unused'),
    ];
    const result = hook(t, { golangci: { issues } }, ['sdks/go/nams/client.go', 'sdks/go/nams/client_test.go']);
    assert.equal(result.code, 1);
    assert.equal(result.output, [
      'sdks/go/nams/client.go:16: comparing with == will fail on wrapped errors. Use errors.Is to check for a specific error (errorlint). Fix: Use errors.Is() to compare errors.',
      'sdks/go/nams/client.go:19: exported: exported function BadNoDoc should have comment or be unexported (revive). Fix: change the code so that revive passes, without a //nolint comment.',
      'sdks/go/nams/client_test.go:10: empty: use assert.Empty (testifylint). Fix: Replace `Equal` with `Empty`.',
      blocked,
      '',
    ].join('\n'));
  });

  await t.test('reports go vet\'s findings in the staged files once', (t) => {
    const vet = [
      '# github.com/neo4j-labs/project-nams-integrations/sdks/go/nams',
      'nams/client.go:4:9: undefined: undefinedThing',
      'nams/types.go:7:2: undefined: otherThing',
      '# github.com/neo4j-labs/project-nams-integrations/sdks/go/nams [github.com/neo4j-labs/project-nams-integrations/sdks/go/nams.test]',
      'nams/client.go:4:9: undefined: undefinedThing',
      '# [github.com/neo4j-labs/project-nams-integrations/sdks/go/nams]',
      'nams/client.go:20:9: fmt.Sprintf format %d has arg "x" of wrong type string',
      '',
    ].join('\n');
    const govet = {
      FromLinter: 'govet',
      Text: 'printf: fmt.Sprintf format %d has arg "x" of wrong type string',
      Pos: { Filename: join(root, 'sdks/go/nams/client.go'), Line: 20, Column: 22 },
    };
    const result = hook(t, { go: { vet, vetCode: 1 }, golangci: { issues: [govet] } }, ['sdks/go/nams/client.go']);
    assert.equal(result.code, 1);
    assert.equal(result.output, [
      'sdks/go/nams/client.go:4: undefined: undefinedThing (go vet). Fix: change the code so that go vet passes.',
      'sdks/go/nams/client.go:20: printf: fmt.Sprintf format %d has arg "x" of wrong type string (govet). Fix: change the code so that govet passes, without a //nolint comment.',
      blocked,
      '',
    ].join('\n'));
  });

  await t.test('reports a compile error in any file, since the commit does not build', (t) => {
    const typecheck = {
      FromLinter: 'typecheck',
      Text: 'could not import github.com/neo4j-labs/project-nams-integrations/sdks/go/nams (-: # github.com/neo4j-labs/project-nams-integrations/sdks/go/nams\nnams/client.go:4:9: undefined: undefinedThing)',
      Pos: { Filename: join(root, 'sdks/go/conformance/main.go'), Line: 23, Column: 2 },
    };
    const result = hook(t, { golangci: { issues: [typecheck] } }, ['sdks/go/nams/client.go']);
    assert.equal(result.code, 1);
    assert.equal(result.output, [
      'sdks/go/conformance/main.go:23: could not import github.com/neo4j-labs/project-nams-integrations/sdks/go/nams (-: # github.com/neo4j-labs/project-nams-integrations/sdks/go/nams nams/client.go:4:9: undefined: undefinedThing) (typecheck). Fix: change the staged code so that the module compiles.',
      blocked,
      '',
    ].join('\n'));
  });

  await t.test('blocks with the error when a tool cannot check the code', (t) => {
    const stderr = [
      "Error: unknown linters: 'nosuchlinter', run 'golangci-lint help linters' to see the list of supported linters",
      "The command is terminated due to an error: unknown linters: 'nosuchlinter', run 'golangci-lint help linters' to see the list of supported linters",
      '',
    ].join('\n');
    const go = { vet: 'go: errors parsing go.mod:\ngo.mod:3: unknown directive: nonsense\n', vetCode: 1 };
    const result = hook(t, { go, golangci: { code: 3, stderr } }, ['sdks/go/nams/client.go']);
    assert.equal(result.code, 1);
    assert.equal(result.output, [
      'sdks/go: go vet ./... failed: go: errors parsing go.mod: go.mod:3: unknown directive: nonsense. Fix: run it in sdks/go and correct what it reports.',
      "sdks/go: golangci-lint run failed: Error: unknown linters: 'nosuchlinter', run 'golangci-lint help linters' to see the list of supported linters. Fix: run it in sdks/go and correct what it reports.",
      blocked,
      '',
    ].join('\n'));
  });
});
