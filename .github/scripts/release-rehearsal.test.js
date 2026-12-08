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
const PUSHES_TAG = /\bgit\b[^\n]*\bpush\b[^\n]*(?:--tags|--follow-tags|refs\/tags\/)|\bgh\b[^\n]*\brelease\b[^\n]*\bcreate\b|\bgit\/(?:refs|tags)\b/;

// A GitHub Actions expression, evaluated as far as `if:` needs: literals,
// comparison, `!`, `&&`, `||`, the status functions and the string functions.
// A context that the run decides (needs, steps, vars) throws: the test cannot
// tell whether such a condition holds.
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
  const peek = () => tokens[at]?.op;
  const take = (op) => {
    if (peek() !== op) throw new Error(`expected ${op} in ${text}`);
    at += 1;
  };
  const truthy = (value) => value !== false && value !== null && value !== '' && value !== 0;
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
    if (value === undefined) throw new Error(`cannot know ${path.join('.')} in ${text}`);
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
      const right = compare();
      value = truthy(value) ? right : value;
    }
    return value;
  }
  function or() {
    let value = and();
    while (peek() === '||') {
      take('||');
      const right = and();
      value = truthy(value) ? value : right;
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
      name: `${file} ${block.split(':')[0]}`,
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

test('release.yml can be dispatched', () => {
  assert.ok(release(), 'release.yml has no workflow_dispatch trigger');
});

test('on workflow_dispatch, no job in the release environment and no step that pushes a tag runs', () => {
  const jobs = dispatchedWorkflows().flatMap((workflow) => workflow.jobs);
  const releaseJobs = jobs.filter((job) => job.environment === 'release' || /'release'/.test(job.environment));
  const tagPushers = jobs.filter((job) => job.steps.some((step) => PUSHES_TAG.test(step.text)));
  assert.ok(releaseJobs.length >= 6, `only ${releaseJobs.map((job) => job.name).join(', ')} are in release`);
  assert.ok(tagPushers.length >= 1, 'no job pushes a tag');
  const problems = [];
  for (const job of releaseJobs) {
    if (runsOnDispatch(job.name, job.if)) problems.push(`${job.name} runs in the release environment`);
  }
  for (const job of tagPushers) {
    if (!runsOnDispatch(job.name, job.if)) continue;
    for (const step of job.steps.filter((s) => PUSHES_TAG.test(s.text))) {
      if (runsOnDispatch(job.name, step.if)) problems.push(`${job.name} pushes a tag in: ${step.text.split('\n')[0]}`);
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
