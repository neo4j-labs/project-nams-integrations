const { spawnSync } = require('node:child_process');
const { readFileSync, realpathSync } = require('node:fs');
const { join, relative } = require('node:path');

const GO_DIR = 'sdks/go';
const WORKFLOW = '.github/workflows/client-tests.yml';
const BLOCKED = 'Commit blocked: fix the issues above and commit again. Never use --no-verify.';
const RERUN = `run it in ${GO_DIR} and correct what it reports.`;

function run(command, args, cwd = process.cwd()) {
  return spawnSync(command, args, { cwd, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
}

const sentence = (text) => (/[.!?]$/.test(text) ? text : `${text}.`);
const oneLine = (text) => text.trim().replace(/\s*\n\s*/g, ' ');

// golangci-lint repeats its error after "The command is terminated due to an error:".
function failure(command, result) {
  const output = result.error ? result.error.message
    : oneLine((result.stderr || result.stdout).replace(/^The command is terminated due to an error:.*$/m, ''));
  return { path: GO_DIR, text: `${command} failed: ${sentence(output)}`, fix: RERUN };
}

function pinnedVersion() {
  const workflow = readFileSync(join(process.cwd(), WORKFLOW), 'utf8');
  const match = workflow.match(/golangci-lint-action@.*\n(?:(?![ \t]*- )[ \t]+.*\n)*?[ \t]+version:[ \t]*['"]?(v\d+\.\d+\.\d+)/);
  if (!match) throw new Error(`${WORKFLOW} pins no golangci-lint version.`);
  return match[1];
}

function versionProblem() {
  const pinned = pinnedVersion();
  const version = run('golangci-lint', ['version', '--short']);
  const found = version.error ? null : version.stdout.trim().replace(/^v/, '');
  if (found === pinned.slice(1)) return null;
  const install = `curl -sSfL https://golangci-lint.run/install.sh | sh -s -- -b "$(go env GOPATH)/bin" ${pinned}`;
  const installed = found ? `golangci-lint ${found} is installed` : 'golangci-lint is not installed';
  return `${installed}. The hook needs ${pinned}, the version that CI pins. Install it: ${install}`;
}

// The gofmt of the toolchain that the module selects, as CI's setup-go installs it,
// not whichever gofmt is first on PATH.
function gofmtIssues(staged) {
  const goroot = run('go', ['env', 'GOROOT'], GO_DIR);
  if (goroot.status !== 0) return [failure('go env GOROOT', goroot)];
  const diff = run(join(goroot.stdout.trim(), 'bin', 'gofmt'), ['-d', ...staged]);
  if (diff.error) return [failure('gofmt', diff)];
  return diff.stdout.split(/^diff .*\n/m).filter(Boolean).map((file) => {
    const [, path] = file.match(/^\+\+\+ (.+)$/m);
    // A hunk starts with up to three unchanged lines.
    const [, start, context] = file.match(/^@@ -(\d+)(?:,\d+)? .*\n((?: .*\n)*)/m);
    return {
      path,
      line: Number(start) + context.split('\n').length - 1,
      text: 'the file is not formatted as gofmt formats it.',
      fix: `run gofmt -w ${path}.`,
    };
  });
}

// A compile error is reported in whichever file it is, because the commit
// does not build.
function lintIssues(staged) {
  const lint = run('golangci-lint', [
    'run', '--output.json.path=stdout', '--show-stats=false', '--path-mode=abs',
    '--max-issues-per-linter=0', '--max-same-issues=0', '--uniq-by-line=false',
    '--allow-serial-runners', './...',
  ], GO_DIR);
  if (lint.status !== 0 && lint.status !== 1) return [failure('golangci-lint run', lint)];
  // golangci-lint reports real paths.
  const root = realpathSync(process.cwd());
  return (JSON.parse(lint.stdout).Issues || [])
    .map((issue) => {
      const compile = issue.FromLinter === 'typecheck';
      const suggested = issue.SuggestedFixes?.[0]?.Message;
      return {
        path: relative(root, issue.Pos.Filename),
        line: issue.Pos.Line,
        compile,
        linter: issue.FromLinter,
        message: oneLine(issue.Text),
        text: `${oneLine(issue.Text)} (${issue.FromLinter}).`,
        fix: compile ? 'change the staged code so that the module compiles.'
          : suggested ? sentence(suggested)
            : `change the code so that ${issue.FromLinter} passes, without a //nolint comment.`,
      };
    })
    .filter((issue) => issue.compile || staged.includes(issue.path));
}

// go vet reports a package once per build variant, and golangci-lint's govet
// repeats vet's findings with the analyzer's name in front.
function vetIssues(staged, lint) {
  const vet = run('go', ['vet', './...'], GO_DIR);
  if (vet.status === 0) return [];
  const findings = [...(vet.stderr || '').matchAll(/^(?:vet: )?(?:\.\/)?(.+\.go):(\d+):\d+: (.*)$/gm)];
  if (!findings.length) return [failure('go vet ./...', vet)];
  const govet = lint.filter((issue) => issue.linter === 'govet');
  const seen = new Set();
  const issues = [];
  for (const [, file, line, message] of findings) {
    const path = join(GO_DIR, file);
    const key = `${path}:${line}: ${message}`;
    const repeated = seen.has(key) || govet.some((issue) => issue.path === path
      && issue.line === Number(line) && issue.message.endsWith(`: ${message}`));
    seen.add(key);
    if (repeated || !staged.includes(path)) continue;
    issues.push({ path, line: Number(line), text: `${message} (go vet).`, fix: 'change the code so that go vet passes.' });
  }
  return issues;
}

function byLocation(a, b) {
  if (a.path !== b.path) return a.path < b.path ? -1 : 1;
  return (a.line || 0) - (b.line || 0);
}

function main() {
  const staged = process.argv.slice(2);
  const problem = versionProblem();
  let lines;
  if (problem) {
    lines = [problem];
  } else {
    const lint = lintIssues(staged);
    lines = [...gofmtIssues(staged), ...vetIssues(staged, lint), ...lint]
      .sort(byLocation)
      .map((issue) => `${issue.path}${issue.line ? `:${issue.line}` : ''}: ${issue.text} Fix: ${issue.fix}`);
  }
  if (lines.length) {
    console.log([...lines, BLOCKED].join('\n'));
    process.exitCode = 1;
  }
}

main();
