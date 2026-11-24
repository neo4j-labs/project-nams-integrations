const assert = require('node:assert/strict');
const { readdirSync, readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');

const workflows = join(__dirname, '..', 'workflows');

// e2e-admin lets only main deploy; e2e-admin-pr waits for a reviewer.
const ADMIN_ENVIRONMENTS = new Set([
  'e2e-admin',
  'e2e-admin-pr',
  "${{ github.event_name == 'pull_request' && 'e2e-admin-pr' || 'e2e-admin' }}",
]);
const READS_ADMIN_KEY = /\bsecrets\.MEMORY_ADMIN_API_KEY\b/;
const NAMES_ADMIN_ENVIRONMENT = /\be2e-admin(?:-pr)?\b/;
const FETCHES_CODE = /\bgit\b.*\b(?:clone|fetch|pull|checkout|switch|worktree|sparse-checkout)\b|\bgh\b.*\b(?:clone|checkout)\b/;

// The part before `jobs:`, and each job, as written, without comment lines.
function workflowParts() {
  return readdirSync(workflows).filter((file) => /\.ya?ml$/.test(file)).flatMap((file) => {
    const text = readFileSync(join(workflows, file), 'utf8').replace(/^[ \t]*#.*\n/gm, '');
    const [header, body = ''] = text.split(/^jobs:[ \t]*$/m);
    const jobs = body.split(/^ {2}(?=[\w-]+:[ \t]*$)/m).slice(1)
      .map((block) => ({ name: `${file} ${block.split(':')[0]}`, text: block }));
    return [{ name: `${file} outside its jobs`, text: header, header: true }, ...jobs];
  });
}

const environment = (job) => job.text.match(/^ {4}environment:[ \t]*(.*?)[ \t]*$/m)?.[1] ?? '';
const steps = (job) => job.text.split(/^ {6}- /m).slice(1);
const inputs = (step) => Object.fromEntries([...step.matchAll(/^ {10}([\w-]+):[ \t]*(.*?)[ \t]*$/gm)]
  .map(([, name, value]) => [name, value.replace(/^(['"])(.*)\1$/, '$2')]));

test('a job that reads the admin key declares e2e-admin or e2e-admin-pr', () => {
  const readers = workflowParts().filter((part) => READS_ADMIN_KEY.test(part.text));
  assert.ok(readers.length >= 3, `only ${readers.map((r) => r.name).join(', ')} read the admin key`);
  const problems = readers
    .filter((part) => part.header || !ADMIN_ENVIRONMENTS.has(environment(part)))
    .map((part) => `${part.name} reads the admin key in environment "${environment(part)}"`);
  assert.deepEqual(problems, []);
});

// A job in either environment can read the key, so it runs only the scripts of
// the default branch: an approval then covers no more than the workflow diff.
test('a job that can read the admin key checks out only the default branch\'s scripts', () => {
  const holders = workflowParts().filter((part) => !part.header
    && (READS_ADMIN_KEY.test(part.text) || NAMES_ADMIN_ENVIRONMENT.test(environment(part))));
  assert.ok(holders.length >= 3);
  const problems = [];
  for (const job of holders) {
    for (const step of steps(job)) {
      if (!/^\s*uses: actions\/checkout@/m.test(step)) {
        if (FETCHES_CODE.test(step)) problems.push(`${job.name} fetches code in a run step`);
        continue;
      }
      const given = inputs(step);
      if (given.ref !== 'main' || given.repository !== undefined || given['sparse-checkout'] !== '.github/scripts'
        || given['sparse-checkout-cone-mode'] !== 'false') {
        problems.push(`${job.name} checks out with ${JSON.stringify(given)}, not main's .github/scripts alone`);
      }
    }
  }
  assert.deepEqual(problems, []);
});
