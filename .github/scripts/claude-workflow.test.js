const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');

const workflows = join(__dirname, '..', 'workflows');
const workflow = readFileSync(join(workflows, 'claude.yml'), 'utf8');

// Each step of the file, as written: an alias step is the anchored one.
const steps = workflow.split(/^ {6}- /m).slice(1);
const step = (action) => steps.filter((text) => text.includes(`uses: ${action}@`));

test('claude.yml pins every action to a full commit SHA', () => {
  const uses = [...workflow.matchAll(/uses: (\S+)/g)].map((match) => match[1]);
  assert.ok(uses.length > 10);
  for (const action of uses) assert.match(action, /^[\w.-]+\/[\w./-]+@[0-9a-f]{40}$/, action);
});

// checkout keeps a persisted token in an includeIf file, which the action does
// not clear, so it would outlast the action's own token.
test('claude.yml keeps credentials out of every checkout', () => {
  const checkouts = step('actions/checkout');
  assert.ok(checkouts.length >= 4);
  for (const checkout of checkouts) assert.match(checkout, /persist-credentials: false/);
});

// A cache that a run on main saves, from code that Claude ran, would reach
// every workflow that restores it.
test('claude.yml saves no cache', () => {
  for (const [action, off] of [
    ['actions/setup-node', /package-manager-cache: false/],
    ['astral-sh/setup-uv', /enable-cache: false/],
    ['actions/setup-go', /cache: false/],
    ['golangci/golangci-lint-action', /skip-cache: true/],
    ['r-lib/actions/setup-r-dependencies', /cache: false/],
  ]) {
    assert.ok(step(action).length, `no ${action} step`);
    for (const text of step(action)) assert.match(text, off, action);
  }
  for (const action of ['actions/setup-java', 'actions/setup-dotnet']) {
    for (const text of step(action)) assert.doesNotMatch(text, /cache:/, action);
  }
  assert.doesNotMatch(workflow, /actions\/cache@/);
});

test('claude.yml runs Claude within the hour that its credentials last', () => {
  const [bedrock] = step('aws-actions/configure-aws-credentials');
  assert.ok(Number(bedrock.match(/role-duration-seconds: (\d+)/)[1]) <= 3600);
  for (const claude of step('anthropics/claude-code-action')) {
    assert.ok(Number(claude.match(/timeout-minutes: (\d+)/)[1]) < 60);
  }
});

test('claude.yml installs the golangci-lint version that Client Tests pins', () => {
  const pin = (text) => text.match(/golangci-lint-action@.*\n(?:(?![ \t]*- )[ \t]+.*\n)*?[ \t]+version:[ \t]*['"]?(v\d+\.\d+\.\d+)/)[1];
  assert.equal(pin(workflow), pin(readFileSync(join(workflows, 'client-tests.yml'), 'utf8')));
});

// A chunk run that changes the R package writes its man/ with roxygen, which
// Client Tests compares with what its own roxygen version writes.
test('claude.yml installs the roxygen2 version that Client Tests pins', () => {
  const pin = (text) => text.match(/^[ \t]+roxygen2@(\d+\.\d+\.\d+)$/m)?.[1];
  const pinned = pin(readFileSync(join(workflows, 'client-tests.yml'), 'utf8'));
  assert.ok(pinned);
  assert.equal(pin(workflow), pinned);
});

test('claude.yml declares every gate output that a later job reads', () => {
  const declared = new Set([...workflow.matchAll(/^ {6}([a-z-]+): \$\{\{ steps\.gate\.outputs\.\1 \}\}$/gm)].map((m) => m[1]));
  const read = new Set([...workflow.matchAll(/needs\.gate\.outputs\.([a-z-]+)/g)].map((m) => m[1]));
  assert.ok(read.size > 5);
  for (const name of read) assert.ok(declared.has(name), `gate does not declare ${name}`);
});

// In a chunk run the job pushes, so Claude's session needs no token that can.
test('claude.yml gives Claude no App token in a chunk run', () => {
  const chunk = workflow.slice(workflow.indexOf('steps: &chunk-steps'), workflow.indexOf('\n  chunk-without-app:'));
  const claude = chunk.indexOf('uses: anthropics/claude-code-action@');
  assert.ok(claude > 0);
  assert.match(chunk.slice(claude), /^[^\n]*\n(?:(?! {6}- )[^\n]*\n)*? {10}github_token: \$\{\{ github\.token \}\}\n/);
  assert.ok(chunk.indexOf('uses: actions/create-github-app-token@') > claude, 'the App token is created after Claude');
});
