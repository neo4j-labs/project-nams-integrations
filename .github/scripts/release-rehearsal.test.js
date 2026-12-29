const assert = require('node:assert/strict');
const { readdirSync, readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');

const workflows = join(__dirname, '..', 'workflows');

const DISPATCH_ON_MAIN = {
  github: { event_name: 'workflow_dispatch', ref: 'refs/heads/main', ref_name: 'main', ref_type: 'branch' },
};
const STATUSES = [
  { success: true, failure: false, cancelled: false },
  { success: false, failure: true, cancelled: false },
  { success: false, failure: false, cancelled: true },
];
// A command that publishes: publish.sh without its dry run, or one that is not in
// publish.sh.
const PUBLISHES = new RegExp([
  /\bpublish\.sh[ \t]+[\w-]+(?![\w-]|[ \t]+--dry-run\b)/,
  /\bgit\b[^\n]*\bpush\b[^\n]*(?:--tags|--follow-tags|refs\/tags\/)/,
  /\bgit\/(?:refs|tags)\b/,
  /\bgh\b[^\n]*\brelease\b[^\n]*\b(?:create|upload|edit|delete)\b/,
  /\b(?:npm|pnpm|yarn)\b[^\n]*\bpublish\b/,
  /\btwine\b[^\n]*\bupload\b/,
  /\bnuget\b[^\n]*\bpush\b/,
  /\bjreleaser:/,
  /\buses:[ \t]*pypa\/gh-action-pypi-publish@/,
].map(({ source }) => source).join('|'));

// A GitHub Actions expression, evaluated as far as `if:` needs: literals,
// comparison, `!`, `&&`, `||`, the status functions and the string functions.
// A context that the run decides (needs, steps, vars) throws, unless the given
// context has it or the rest of the condition decides without it: the test
// cannot tell whether such a condition holds.
function evaluate(source, context, status) {
  const tokens = [];
  const pattern = /\s*(?:'((?:[^']|'')*)'|(\d+(?:\.\d+)?)\b|(==|!=|<=|>=|&&|\|\||[!()<>,.[\]])|([A-Za-z_][\w-]*))/y;
  const text = source.trim().replace(/^\$\{\{([\s\S]*)\}\}$/, '$1').trim();
  while (pattern.lastIndex < text.length) {
    const start = pattern.lastIndex;
    const match = pattern.exec(text);
    if (!match) throw new Error(`cannot read ${JSON.stringify(text.slice(start))}`);
    const [, string, number, operator, name] = match;
    if (string !== undefined) tokens.push({ value: string.replace(/''/g, "'") });
    else if (number !== undefined) tokens.push({ value: Number(number) });
    else tokens.push({ op: operator ?? name });
    if (/^\s*$/.test(text.slice(pattern.lastIndex))) break;
  }
  let at = 0;
  let parsing = 0;
  const peek = () => tokens[at]?.op;
  const take = (op) => {
    if (peek() !== op) throw new Error(`expected ${op} in ${text}`);
    at += 1;
  };
  const truthy = (value) => value !== false && value !== null && value !== '' && value !== 0;
  const parseOnly = (operand) => {
    parsing += 1;
    operand();
    parsing -= 1;
  };
  const fold = (value) => (typeof value === 'string' ? value.toLowerCase() : value);
  const FUNCTIONS = {
    success: () => status.success,
    failure: () => status.failure,
    cancelled: () => status.cancelled,
    always: () => true,
    startswith: (a, b) => fold(String(a)).startsWith(fold(String(b))),
    endswith: (a, b) => fold(String(a)).endsWith(fold(String(b))),
    contains: (a, b) => fold(String(a)).includes(fold(String(b))),
  };

  function primary() {
    const token = tokens[at++];
    if (!token) throw new Error(`unexpected end of ${text}`);
    if ('value' in token) return token.value;
    if (token.op === '(') {
      const value = or();
      take(')');
      return value;
    }
    const name = token.op.toLowerCase();
    if (name === 'true' || name === 'false') return name === 'true';
    if (name === 'null') return null;
    if (peek() === '(') {
      take('(');
      const args = [];
      while (peek() !== ')') {
        args.push(or());
        if (peek() === ',') take(',');
      }
      take(')');
      if (!FUNCTIONS[name]) throw new Error(`cannot evaluate ${token.op}() in ${text}`);
      return FUNCTIONS[name](...args);
    }
    const path = [token.op];
    while (peek() === '.') {
      take('.');
      path.push(tokens[at++].op);
    }
    const value = path.reduce((node, key) => node?.[key], context);
    if (value === undefined && !parsing) throw new Error(`cannot know ${path.join('.')} in ${text}`);
    return value;
  }
  function not() {
    if (peek() === '!') {
      take('!');
      return !truthy(not());
    }
    return primary();
  }
  function compare() {
    const left = not();
    if (peek() === '==' || peek() === '!=') {
      const op = tokens[at++].op;
      const equal = fold(left) === fold(not());
      return op === '==' ? equal : !equal;
    }
    return left;
  }
  function and() {
    let value = compare();
    while (peek() === '&&') {
      take('&&');
      if (truthy(value)) value = compare();
      else parseOnly(compare);
    }
    return value;
  }
  function or() {
    let value = and();
    while (peek() === '||') {
      take('||');
      if (truthy(value)) parseOnly(and);
      else value = and();
    }
    return value;
  }
  const value = or();
  if (at !== tokens.length) throw new Error(`cannot read ${text}`);
  return truthy(value);
}

// True when some job status makes the condition hold; a step or job without
// `if:` runs.
function canRun(condition) {
  if (condition === undefined) return true;
  return STATUSES.some((status) => evaluate(condition, DISPATCH_ON_MAIN, status));
}

function condition(text, indent) {
  const match = new RegExp(`^ {${indent}}if:[ \\t]*(.*)$((?:\\n {${indent + 2},}.*)*)`, 'm').exec(text);
  if (!match) return undefined;
  const [, inline, folded] = match;
  return /^[|>]/.test(inline) ? folded.replace(/\s+/g, ' ') : inline;
}

function needs(job) {
  const [, inline = '', nested = ''] = job.match(/^ {4}needs:[ \t]*(.*)$((?:\n {6}.*)*)/m) ?? [];
  return `${inline}${nested}`.match(/\w[\w-]*/g) ?? [];
}

function environment(job) {
  const [, inline = '', nested = ''] = job.match(/^ {4}environment:[ \t]*(.*?)[ \t]*$((?:\n {6}.*)*)/m) ?? [];
  return (inline || nested.match(/^ {6}name:[ \t]*(.*?)[ \t]*$/m)?.[1] || '').replace(/^(['"])(.*)\1$/, '$2');
}

// Each workflow that can be dispatched, with its jobs as written, without
// comment lines.
function dispatchedWorkflows() {
  return readdirSync(workflows).filter((file) => /\.ya?ml$/.test(file)).flatMap((file) => {
    const text = readFileSync(join(workflows, file), 'utf8').replace(/^[ \t]*#.*\n/gm, '');
    const [header, body = ''] = text.split(/^jobs:[ \t]*$/m);
    if (!/^ {2}workflow_dispatch:|^on:.*\bworkflow_dispatch\b/m.test(header)) return [];
    const jobs = body.split(/^ {2}(?=[\w-]+:[ \t]*$)/m).slice(1).map((block) => ({
      id: block.split(':')[0],
      name: `${file} ${block.split(':')[0]}`,
      needs: needs(block),
      if: condition(block, 4),
      environment: environment(block),
      steps: block.split(/^ {6}- /m).slice(1).map((step) => ({ text: step, if: condition(`        ${step}`, 8) })),
    }));
    return [{ file, jobs }];
  });
}

function runsOnDispatch(name, conditionText) {
  try {
    return canRun(conditionText);
  } catch (error) {
    throw new Error(`${name}: ${error.message}`);
  }
}

const release = () => dispatchedWorkflows().find((workflow) => workflow.file === 'release.yml');

const TAG_PUSH = { event_name: 'push', ref: 'refs/tags/v1.0.0', ref_name: 'v1.0.0', ref_type: 'tag' };

const releaseJobs = release()?.jobs ?? [];

// The result of each job of a release.yml run. A job that runs succeeds, unless
// `outcomes` names another result for it.
function releaseRun({ github = TAG_PUSH, nugetUser = 'nuget-account', outcomes = {} } = {}) {
  const results = {};
  for (const job of releaseJobs) {
    const needed = job.needs.map((id) => results[id]);
    const status = {
      success: needed.every((result) => result === 'success'),
      failure: needed.includes('failure'),
      cancelled: false,
    };
    const text = job.if ?? 'true';
    // GitHub adds `success() &&` to a condition that calls no status function.
    const ready = status.success || /\b(?:success|failure|cancelled|always)\s*\(/.test(text);
    const context = {
      github,
      vars: { NUGET_USER: nugetUser },
      needs: Object.fromEntries(job.needs.map((id) => [id, { result: results[id] }])),
    };
    results[job.id] = ready && evaluate(text, context, status) ? outcomes[job.id] ?? 'success' : 'skipped';
  }
  return results;
}

test('release.yml can be dispatched', () => {
  assert.ok(release(), 'release.yml has no workflow_dispatch trigger');
});

test('on workflow_dispatch, no job in the release environment and no step that publishes runs', () => {
  const jobs = dispatchedWorkflows().flatMap((workflow) => workflow.jobs);
  const inRelease = jobs.filter((job) => job.environment === 'release' || /'release'/.test(job.environment));
  const publishers = jobs.filter((job) => job.steps.some((step) => PUBLISHES.test(step.text)));
  assert.ok(inRelease.length >= 7, `only ${inRelease.map((job) => job.name).join(', ')} are in release`);
  assert.ok(publishers.length >= 6, `only ${publishers.map((job) => job.name).join(', ')} publish`);
  const problems = [];
  for (const job of inRelease) {
    if (runsOnDispatch(job.name, job.if)) problems.push(`${job.name} runs in the release environment`);
  }
  for (const job of publishers) {
    if (!runsOnDispatch(job.name, job.if)) continue;
    for (const step of job.steps.filter((s) => PUBLISHES.test(s.text))) {
      if (runsOnDispatch(job.name, step.if)) problems.push(`${job.name} publishes in: ${step.text.split('\n')[0]}`);
    }
  }
  assert.deepEqual(problems, []);
});

test('on workflow_dispatch, release.yml runs every job outside the release environment', () => {
  const skipped = release().jobs
    .filter((job) => job.environment !== 'release')
    .filter((job) => !evaluate(job.if ?? 'true', DISPATCH_ON_MAIN, STATUSES[0]))
    .map((job) => job.name);
  assert.deepEqual(skipped, []);
});

const PREFLIGHT = 'preflight';
const publishJobs = releaseJobs.filter((job) => job.environment === 'release' && job.id !== PREFLIGHT);
const LOGIN = /\buses:[ \t]*NuGet\/login@/;
const CHECKOUT = /\buses:[ \t]*actions\/checkout@/;
const USES = /\buses:/;
// gh-action-pypi-publish has no dry run. It uploads the files of dist/.
const PYPI = /\buses:[ \t]*pypa\/gh-action-pypi-publish@/;
const PYPI_REHEARSAL = /\brun: pipx run twine check --strict dist\/\*$/m;

// What the steps of a job do. A YAML alias is the step that it names.
function commands(job) {
  const anchors = Object.fromEntries(releaseJobs.flatMap((other) => other.steps)
    .map(({ text }) => /^&([\w-]+)\s+([\s\S]*)$/.exec(text)).filter(Boolean).map(([, name, text]) => [name, text]));
  return job.steps.map(({ text }) => {
    const alias = /^\*([\w-]+)\s*$/.exec(text);
    if (alias && !anchors[alias[1]]) throw new Error(`${job.name}: no step is anchored as ${alias[1]}`);
    return (alias ? anchors[alias[1]] : text.replace(/^&[\w-]+\s+/, '')).trim();
  });
}

test('a publish job and its rehearsal have the same steps, tools and artifacts', () => {
  assert.ok(publishJobs.length >= 6, `only ${publishJobs.map((job) => job.id).join(', ')} publish`);
  const problems = [];
  for (const job of publishJobs) {
    const id = `rehearse-${job.id.replace(/^publish-/, '')}`;
    const rehearsal = releaseJobs.find((other) => other.id === id);
    if (!rehearsal || rehearsal.environment) {
      problems.push(`${job.id} has no ${id} outside the release environment`);
      continue;
    }
    const published = commands(job);
    const rehearsed = commands(rehearsal);
    for (const command of published) {
      if (LOGIN.test(command) || rehearsed.includes(command)) continue;
      const target = /^[ \t]*run: \.github\/scripts\/publish\.sh ([\w-]+)$/m.exec(command)?.[1];
      const counterpart = (CHECKOUT.test(command) && CHECKOUT)
        || (PYPI.test(command) && PYPI_REHEARSAL)
        || (target && new RegExp(`\\.github/scripts/publish\\.sh ${target} --dry-run$`, 'm'));
      if (!counterpart || !rehearsed.some((other) => counterpart.test(other))) problems.push(`${id} does not run: ${command}`);
    }
    for (const action of rehearsed.filter((command) => USES.test(command))) {
      if (published.includes(action) || (CHECKOUT.test(action) && published.some((command) => CHECKOUT.test(command)))) continue;
      problems.push(`${job.id} does not run: ${action}`);
    }
  }
  assert.deepEqual(problems, []);
});

test('a release publishes nothing when a check, a build, a rehearsal or the preflight fails', () => {
  const before = releaseJobs.map((job) => job.id).filter((id) => !publishJobs.some((job) => job.id === id));
  assert.ok(before.includes(PREFLIGHT), 'release.yml has no preflight');
  const published = before.flatMap((id) => ['failure', 'cancelled'].flatMap((result) => {
    const results = releaseRun({ outcomes: { [id]: result } });
    return publishJobs.filter((job) => results[job.id] !== 'skipped').map((job) => `${job.id} runs after ${id}: ${result}`);
  }));
  assert.deepEqual(published, []);
});

test('the preflight publishes nothing, and uses every login of the publish jobs', () => {
  const secrets = (text) => [...text.matchAll(/\bsecrets\.(\w+)/g)].map(([, name]) => name);
  const preflight = commands(releaseJobs.find((job) => job.id === PREFLIGHT));
  assert.deepEqual(preflight.filter((command) => PUBLISHES.test(command)), []);
  const checked = preflight.flatMap(secrets);
  const unchecked = publishJobs.flatMap(commands).flatMap(secrets).filter((name) => !checked.includes(name));
  assert.deepEqual(unchecked, []);
  for (const login of [/check-login\.js npm /, /check-login\.js pypi /, /check-login\.js central /, LOGIN]) {
    assert.ok(preflight.some((command) => login.test(command)), `the preflight has no step like ${login}`);
  }
});

test('publish-nuget runs only on a tag push with NUGET_USER set', () => {
  assert.equal(releaseRun()['publish-nuget'], 'success');
  assert.equal(releaseRun({ nugetUser: '' })['publish-nuget'], 'skipped');
  assert.equal(releaseRun({ github: DISPATCH_ON_MAIN.github })['publish-nuget'], 'skipped');
});

test('the GitHub Release needs every job but a skipped publish-nuget to succeed', () => {
  const released = (outcomes) => releaseRun({ outcomes })['github-release'] === 'success';
  assert.ok(released({}), 'not released when every job succeeds');
  assert.ok(released({ 'publish-nuget': 'skipped' }), 'not released when publish-nuget is skipped');
  assert.equal(releaseRun({ nugetUser: '' })['github-release'], 'success');

  const blocking = releaseJobs.map((job) => job.id).filter((id) => id !== 'github-release');
  const ignored = blocking.flatMap((id) => ['failure', 'cancelled', 'skipped'].map((result) => [id, result]))
    .filter(([id, result]) => id !== 'publish-nuget' || result !== 'skipped')
    .filter(([id, result]) => released({ [id]: result }))
    .map(([id, result]) => `${id}: ${result}`);
  assert.deepEqual(ignored, []);
});

test('the condition reader runs a job unless its condition excludes a dispatch on main', () => {
  for (const [text, expected] of [
    [undefined, true],
    ["github.event_name == 'push'", false],
    ["${{ github.event_name != 'workflow_dispatch' }}", false],
    ["github.event_name == 'WORKFLOW_DISPATCH'", true],
    ["startsWith(github.ref, 'refs/tags/')", false],
    ["always() && github.event_name == 'push'", false],
    ["failure() || github.event_name == 'push'", true],
    ["!cancelled() && (github.ref_type == 'tag' || github.event_name == 'release')", false],
    ["github.event_name == 'workflow_dispatch' && github.ref == 'refs/heads/main'", true],
  ]) {
    assert.equal(canRun(text), expected, String(text));
  }
  assert.throws(() => canRun("needs.check.outputs.version != ''"), /cannot know needs\.check\.outputs\.version/);
});
