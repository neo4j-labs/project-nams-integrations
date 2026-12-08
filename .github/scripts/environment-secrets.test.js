const assert = require('node:assert/strict');
const { readdirSync, readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');

const workflows = join(__dirname, '..', 'workflows');

// A repository secret reaches every job of every workflow, including one that a
// same-repo PR adds, so each of these is a secret of its environments alone.
// e2e-admin lets only main deploy and e2e-admin-pr waits for a reviewer;
// release lets only v* tags deploy and waits for a reviewer.
const E2E_ADMIN_BY_EVENT = "${{ github.event_name == 'pull_request' && 'e2e-admin-pr' || 'e2e-admin' }}";
const RELEASE = ['release'];
const ALLOWED_ENVIRONMENTS = {
  MEMORY_ADMIN_API_KEY: ['e2e-admin', 'e2e-admin-pr', E2E_ADMIN_BY_EVENT],
  GO_TAG_DEPLOY_KEY: RELEASE,
  GPG_PASSPHRASE: RELEASE,
  GPG_PRIVATE_KEY: RELEASE,
  GPG_PUBLIC_KEY: RELEASE,
  MAVEN_CENTRAL_PASSWORD: RELEASE,
  MAVEN_CENTRAL_USERNAME: RELEASE,
  NPM_TOKEN: RELEASE,
};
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

// `secrets: inherit`, `toJSON(secrets)` or `secrets[name]` can pass on any of them.
const readsEverySecret = (text) => /^\s*secrets:[ \t]*inherit\b/m.test(text)
  || (text.match(/\$\{\{[\s\S]*?\}\}/g) ?? []).some((expression) => /\bsecrets\b(?!\s*(?:\.|\[\s*['"]))/.test(expression));

// Secret names are case-insensitive in expressions.
function secretsRead(part) {
  if (readsEverySecret(part.text)) return Object.keys(ALLOWED_ENVIRONMENTS);
  const named = [...part.text.matchAll(/\bsecrets\s*(?:\.\s*([\w-]+)|\[\s*(['"])(.*?)\2\s*\])/gi)]
    .map(([, dotted, , quoted]) => (dotted ?? quoted).toUpperCase());
  return Object.keys(ALLOWED_ENVIRONMENTS).filter((secret) => named.includes(secret));
}

// `environment: name` or `environment:` with a `name:` beneath it.
function environment(job) {
  const [, inline = '', nested = ''] = job.text.match(/^ {4}environment:[ \t]*(.*?)[ \t]*$((?:\n {6}.*)*)/m) ?? [];
  const name = inline || nested.match(/^ {6}name:[ \t]*(.*?)[ \t]*$/m)?.[1] || '';
  return name.replace(/^(['"])(.*)\1$/, '$2');
}

const steps = (job) => job.text.split(/^ {6}- /m).slice(1);
const inputs = (step) => Object.fromEntries([...step.matchAll(/^ {10}([\w-]+):[ \t]*(.*?)[ \t]*$/gm)]
  .map(([, name, value]) => [name, value.replace(/^(['"])(.*)\1$/, '$2')]));

test('a job that reads an environment secret declares an environment that holds it', () => {
  const parts = workflowParts();
  const readers = (secret) => parts.filter((part) => secretsRead(part).includes(secret));
  assert.ok(readers('MEMORY_ADMIN_API_KEY').length >= 3,
    `only ${readers('MEMORY_ADMIN_API_KEY').map((r) => r.name).join(', ')} read the admin key`);
  for (const secret of Object.keys(ALLOWED_ENVIRONMENTS)) {
    assert.ok(readers(secret).length > 0, `no job reads ${secret}`);
  }
  const problems = parts.flatMap((part) => secretsRead(part)
    .filter((secret) => part.header || !ALLOWED_ENVIRONMENTS[secret].includes(environment(part)))
    .map((secret) => `${part.name} reads ${secret} in environment "${environment(part)}"`));
  assert.deepEqual(problems, []);
});

// A job in either environment can read the key, so it runs only the scripts of
// the default branch: an approval then covers no more than the workflow diff.
test('a job that can read the admin key checks out only the default branch\'s scripts', () => {
  const holders = workflowParts().filter((part) => !part.header
    && (secretsRead(part).includes('MEMORY_ADMIN_API_KEY') || NAMES_ADMIN_ENVIRONMENT.test(environment(part))));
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
