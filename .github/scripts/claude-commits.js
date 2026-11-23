// Checks the commits that a Claude run adds on top of a base commit, at the
// root of a git repository that has both:
//   node .github/scripts/claude-commits.js <base> <head> [--report <file>]
// The commits must form one line on top of base, and each must change only
// regular files under ALLOWED that are not agent instruction files, carry no AI
// attribution and hold nothing that looks like a credential. Otherwise it exits
// 1 and writes the problems, as a Markdown list, to --report and the job summary.
const { spawnSync } = require('node:child_process');
const { appendFileSync, writeFileSync } = require('node:fs');

const USAGE = 'usage: claude-commits.js <base> <head> [--report <file>]';
const ALLOWED = ['sdks/', 'contract/coverage.json', 'contract/fixtures/'];
// A path with one of these names as a segment is an agent instruction file:
// an AGENTS.md or a CLAUDE.md, or a file under a .agents/ or .claude/ directory.
const INSTRUCTIONS = new Set(['AGENTS.md', 'CLAUDE.md', '.agents', '.claude']);
// A deleted file has mode 000000.
const FILE_MODES = new Set(['100644', '100755', '000000']);
const MODE_NAMES = { 120000: 'a symbolic link', 160000: 'a submodule' };
const AI_ATTRIBUTION = [
  /^co-authored-by:.*\b(claude|anthropic)\b/im,
  /generated (with|by) \[?claude/i,
  /noreply@anthropic\.com/i,
  /\u{1F916}/u,
];
const AI_IDENTITY = /\b(claude|anthropic)\b/i;
const CREDENTIALS = [
  /\bgh[pousr]_[A-Za-z0-9]{36,}/,
  /\bgithub_pat_[A-Za-z0-9_]{22,}/,
  /\b(AKIA|ASIA)[0-9A-Z]{16}\b/,
  /-----BEGIN [A-Z ]*PRIVATE KEY-----/,
];
const holdsCredential = (text) => CREDENTIALS.some((pattern) => pattern.test(text));

// Hooks, fsmonitor and signature checks would run programs that a checkout
// which Claude changed can name.
function git(args) {
  const safe = ['-c', 'core.hooksPath=/dev/null', '-c', 'core.fsmonitor=false', '-c', 'log.showSignature=false'];
  const result = spawnSync('git', [...safe, ...args], {
    encoding: 'utf8',
    maxBuffer: 256 * 1024 * 1024,
  });
  if (result.error) throw result.error;
  return result;
}

function output(args) {
  const result = git(args);
  if (result.status !== 0) throw new Error(`git ${args.join(' ')} failed: ${result.stderr.trim()}`);
  return result.stdout;
}

// Inside a code span, GitHub links no `#123` reference and notifies no @mention.
function codeSpan(text) {
  const longestRun = Math.max(0, ...(text.match(/`+/g) || []).map((run) => run.length));
  const fence = '`'.repeat(longestRun + 1);
  const padding = text.startsWith('`') || text.endsWith('`') ? ' ' : '';
  return `${fence}${padding}${text}${padding}${fence}`;
}

const isAllowed = (path) => ALLOWED.some((allowed) => (allowed.endsWith('/') ? path.startsWith(allowed) : path === allowed));
const isInstructions = (path) => path.split('/').some((segment) => INSTRUCTIONS.has(segment));

// --raw -z prints ":<old mode> <new mode> <old sha> <new sha> <status>\0<path>\0" for each file.
function changedFiles(commit) {
  const fields = output(['diff-tree', '--no-commit-id', '-r', '-z', '--raw', '--no-renames', commit]).split('\0');
  const files = [];
  for (let i = 0; i + 1 < fields.length; i += 2) {
    const [, newMode] = fields[i].slice(1).split(' ');
    files.push({ path: fields[i + 1], mode: newMode });
  }
  return files;
}

function problemsOf(commit) {
  const short = codeSpan(commit.slice(0, 7));
  const problems = [];
  const parents = output(['rev-list', '--parents', '-n', '1', commit]).trim().split(' ').slice(1);
  if (parents.length > 1) problems.push(`${short} is a merge commit; Claude's commits form one line on top of the base.`);
  const [author, committer, message] = output(['show', '-s', '--format=%an <%ae>%x00%cn <%ce>%x00%B', commit]).split('\0');
  if (AI_ATTRIBUTION.some((pattern) => pattern.test(message)) || AI_IDENTITY.test(author) || AI_IDENTITY.test(committer)) {
    problems.push(`${short} carries AI attribution in its author, committer or message.`);
  }
  const added = output(['show', '--format=', '--no-color', '--no-ext-diff', '--no-textconv', '--unified=0', commit])
    .split('\n').filter((line) => line.startsWith('+') && !line.startsWith('+++'));
  if (holdsCredential(message) || added.some(holdsCredential)) {
    problems.push(`${short} holds what looks like a credential, in its message or an added line.`);
  }
  for (const { path, mode } of changedFiles(commit)) {
    if (isInstructions(path)) {
      problems.push(`${short} changes ${codeSpan(path)}, an agent instruction file, which Claude follows and may not change.`);
    } else if (!isAllowed(path)) {
      problems.push(`${short} changes ${codeSpan(path)}, outside the paths that Claude may change.`);
    }
    if (!FILE_MODES.has(mode)) {
      problems.push(`${short} adds ${codeSpan(path)} as ${MODE_NAMES[mode] || `mode ${mode}`}, not a file.`);
    }
  }
  return problems;
}

function parseArgs(argv) {
  const [base, head, ...rest] = argv;
  if (!base || !head || base.startsWith('--') || head.startsWith('--')) throw new Error(USAGE);
  const options = { base, head };
  while (rest.length) {
    const flag = rest.shift();
    if (flag !== '--report' || !rest.length) throw new Error(`unknown option ${flag}; ${USAGE}`);
    options.report = rest.shift();
  }
  return options;
}

function descends(base, head) {
  const { status, stderr } = git(['merge-base', '--is-ancestor', base, head]);
  if (status > 1) throw new Error(`git merge-base --is-ancestor ${base} ${head} failed: ${stderr.trim()}`);
  return status === 0;
}

function has(commit) {
  return git(['cat-file', '-e', `${commit}^{commit}`]).status === 0;
}

function main() {
  const { base, head, report } = parseArgs(process.argv.slice(2));
  const short = codeSpan(base.slice(0, 7));
  if (!has(base)) {
    return fail(report, short, [`The repository does not have ${short}, the commit that the check starts from: the branch was rewritten.`]);
  }
  const commits = output(['rev-list', '--reverse', `${base}..${head}`]).split('\n').filter(Boolean);
  const problems = [
    ...(descends(base, head) ? [] : [`${codeSpan(head)} does not descend from the base, so it would rewrite the branch.`]),
    ...commits.flatMap(problemsOf),
  ];
  if (!problems.length) {
    console.log(`${commits.length} commit(s) on top of ${base.slice(0, 7)}: none breaks the rules.`);
    return;
  }
  fail(report, short, problems);
}

function fail(report, short, problems) {
  const text = [
    `The commits on top of ${short} break the Claude workflow's rules. `
      + `A commit may change only ${ALLOWED.map(codeSpan).join(', ')}, and no agent instruction file.`,
    '',
    ...problems.map((problem) => `- ${problem}`),
    '',
  ].join('\n');
  console.log(text);
  if (report) writeFileSync(report, text);
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, `### Commit check\n\n${text}`);
  process.exitCode = 1;
}

try {
  main();
} catch (error) {
  console.error(`claude-commits: ${error.message}`);
  process.exitCode = 1;
}
