// Gives each e2e job a key to its own NAMS dev workspace for one run. Run with
// Node.js 22 or later (the mint, revoke and sweep jobs use the runner's Node):
//
//   node .github/scripts/e2e-workspace.js mint
//     With the admin key, for each job in E2E_JOBS: finds or creates the
//     workspace sdk-e2e-<job>, provisions it when it is not active, and
//     creates the workspace key sdk-e2e-<run id>-<run attempt>-<job>. The step
//     outputs are <job>-key-id and <job>-key, the key encrypted with
//     E2E_KEY_PASSPHRASE.
//   node .github/scripts/e2e-workspace.js unlock
//     In a test job: decrypts E2E_KEY, masks it, and exports it as
//     MEMORY_API_KEY to the later steps.
//   node .github/scripts/e2e-workspace.js wipe
//     In a test job: deletes all memory of the job's workspace.
//   node .github/scripts/e2e-workspace.js reset-ontology
//     In the ontology job: puts the workspace's ontology back to the one that
//     a new workspace starts with.
//   node .github/scripts/e2e-workspace.js revoke
//     With the admin key: revokes the keys E2E_KEY_IDS. It never fails.
//   node .github/scripts/e2e-workspace.js sweep [--dry-run]
//     With the admin key: revokes the CI keys that a run left behind.
//
// MEMORY_ENDPOINT is the NAMS dev API, with /v1. There is no default endpoint,
// so nothing here reaches production by accident.
// API: <MEMORY_ENDPOINT without /v1>/openapi.json
const { appendFileSync } = require('node:fs');
const { createCipheriv, createDecipheriv, randomBytes, scryptSync } = require('node:crypto');

const REQUEST_TIMEOUT_MS = 30_000;
// NAMS answers a provision or wipe call within its 55 s request budget, and
// CloudFront and the load balancer close the connection at 60 s.
const LONG_CALL_TIMEOUT_MS = 90_000;
// Usually about a minute, occasionally two or three (POST /v1/workspace/provision).
const PROVISION_TIME_LIMIT_MINUTES = 5;
// What one run leaves takes one call (DELETE /v1/memory/all).
const WIPE_TIME_LIMIT_MINUTES = 10;
// The system ontology that NAMS binds to a new workspace.
const DEFAULT_ONTOLOGY = 'nams-default';

// Only CI creates keys with labels like this, so the sweep revokes no other
// key of the account.
const CI_KEY_LABEL = /^sdk-e2e-(\d+)-(\d+)-([a-z0-9-]+)$/;
// Longer than the longest job timeout in e2e.yml, with a margin. A key that a
// queued job still needs can be older; the sweep asks GitHub for that.
const SWEEP_MIN_AGE_MINUTES = 90;
// IDs from NAMS go into step outputs, headers, URL paths and the log, where a
// newline would start another output or a workflow command.
const PLAIN_ID = /^[A-Za-z0-9_-]+$/;

function required(env, name) {
  const value = (env[name] ?? '').trim();
  if (!value) throw new Error(`${name} is required.`);
  return value;
}

class ApiError extends Error {
  constructor(method, path, status, body, clean) {
    const reason = [body?.error, body?.message].filter((part) => typeof part === 'string').join(': ');
    super(clean(`${method} ${path} failed: HTTP ${status}${reason ? `: ${reason}` : ''}`));
    this.status = status;
    this.body = body;
  }
}

const isPlainId = (id) => typeof id === 'string' && PLAIN_ID.test(id);
const shown = (id) => (isPlainId(id) ? id : JSON.stringify(id));

function plainId(id, noun, name) {
  if (!isPlainId(id)) throw new Error(`NAMS returned the ${noun} ID ${JSON.stringify(id)} for ${name}, which is not plain text.`);
  return id;
}

function connect(baseUrl, token, accept = {}) {
  const base = baseUrl.replace(/\/+$/, '');
  // The answer's text goes on one line, so that it cannot start a workflow command.
  const clean = (text) => text.replaceAll(token, '[REDACTED]').replace(/\s+/g, ' ').slice(0, 1_000);
  return async function request(method, path, { body, workspaceId, timeoutMs = REQUEST_TIMEOUT_MS } = {}) {
    const headers = { Authorization: `Bearer ${token}`, Accept: 'application/json', ...accept };
    if (workspaceId) headers['X-Workspace-Id'] = workspaceId;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const response = await fetch(`${base}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(timeoutMs),
    });
    const answer = await response.json().catch(() => ({}));
    if (!response.ok) throw new ApiError(method, path, response.status, answer, clean);
    return { status: response.status, body: answer };
  };
}

const nams = (env, key) => connect(required(env, 'MEMORY_ENDPOINT'), key);

function runLabel(env, job) {
  const label = `sdk-e2e-${env.GITHUB_RUN_ID ?? ''}-${env.GITHUB_RUN_ATTEMPT ?? ''}-${job ?? ''}`;
  if (!CI_KEY_LABEL.test(label)) {
    throw new Error(`${label} is not a label that the E2E sweep revokes. GITHUB_RUN_ID and `
      + 'GITHUB_RUN_ATTEMPT must be numbers, and a job ID only lowercase letters, digits and hyphens.');
  }
  return label;
}

function parseLabel(label) {
  const [, run, attempt, job] = CI_KEY_LABEL.exec(label) ?? [];
  return { run, attempt, job };
}

// AES-256-GCM with a key derived from the passphrase. The label is
// authenticated, so a key cannot be handed to another job or run attempt.
function encrypt(plaintext, passphrase, label) {
  const salt = randomBytes(16);
  const iv = randomBytes(12);
  const cipher = createCipheriv('aes-256-gcm', scryptSync(passphrase, salt, 32), iv);
  cipher.setAAD(Buffer.from(label));
  const ciphertext = Buffer.concat([cipher.update(plaintext, 'utf8'), cipher.final()]);
  return ['v1', label, ...[salt, iv, cipher.getAuthTag(), ciphertext].map((b) => b.toString('base64url'))].join('.');
}

function decrypt(encrypted, passphrase, label) {
  const [version, keyLabel, ...parts] = encrypted.split('.');
  if (version !== 'v1' || parts.length !== 4) throw new Error('E2E_KEY is not a key that mint encrypted.');
  if (keyLabel !== label) {
    throw new Error(`E2E_KEY holds the key for ${keyLabel}, and this job is ${label}.${rerunHint(keyLabel, label)}`);
  }
  const [salt, iv, tag, ciphertext] = parts.map((part) => Buffer.from(part, 'base64url'));
  try {
    const decipher = createDecipheriv('aes-256-gcm', scryptSync(passphrase, salt, 32), iv);
    decipher.setAAD(Buffer.from(label));
    decipher.setAuthTag(tag);
    return Buffer.concat([decipher.update(ciphertext), decipher.final()]).toString('utf8');
  } catch {
    throw new Error('Could not decrypt E2E_KEY with E2E_KEY_PASSPHRASE.');
  }
}

// "Re-run failed jobs" passes on the outputs of the earlier attempt's mint
// job, whose keys that attempt's revoke job has revoked.
function rerunHint(keyLabel, label) {
  const minted = parseLabel(keyLabel);
  const wanted = parseLabel(label);
  if (minted.run !== wanted.run || minted.job !== wanted.job) return '';
  return ` The revoke job of run attempt ${minted.attempt} has revoked it: re-run all jobs, not only the failed ones.`;
}

// Writes a workflow command. Its message is escaped, so that it stays one annotation.
function annotate(stdout, level, title, message) {
  const escaped = message.replaceAll('%', '%25').replaceAll('\r', '%0D').replaceAll('\n', '%0A');
  stdout.write(`::${level} title=${title}::${escaped}\n`);
}

// The ID of the workspace that NAMS created, or of the one that already holds
// the name, for example because another run created it meanwhile.
async function createWorkspace(request, name, stdout) {
  let id;
  try {
    id = (await request('POST', '/workspaces', { body: { name } })).body.id;
    stdout.write(`Created workspace ${name} (${shown(id)}).\n`);
  } catch (error) {
    if (error.status !== 409 || error.body?.error !== 'name_taken') throw error;
    id = error.body.existing_workspace_id;
    if (id === undefined) {
      throw new Error('NAMS says the name is taken, but no workspace of the account has it; '
        + 'a deleted workspace may still hold it.');
    }
    stdout.write(`Workspace ${name} (${shown(id)}) already exists.\n`);
  }
  return plainId(id, 'workspace', name);
}

async function provision(request, workspace, stdout) {
  stdout.write(`${workspace.name} is ${workspace.status ?? 'not provisioned'}; provisioning it.\n`);
  const deadline = Date.now() + PROVISION_TIME_LIMIT_MINUTES * 60_000;
  while (Date.now() < deadline) {
    const answer = await request('POST', '/workspace/provision', {
      workspaceId: workspace.id, timeoutMs: LONG_CALL_TIMEOUT_MS,
    });
    if (answer.status !== 202) return;
    stdout.write(`The database of ${workspace.name} is still starting (HTTP 202); calling provision again.\n`);
  }
  throw new Error(`the workspace ${workspace.id} was not provisioned within `
    + `${PROVISION_TIME_LIMIT_MINUTES} minutes; NAMS still answered 202.`);
}

// The job's workspace, active. Dev archives a workspace that has been idle
// for a while, and provisioning gives it a new, empty database.
async function readyWorkspace(request, workspaces, name, stdout) {
  let workspace = workspaces.find((w) => w.name === name && w.role === 'owner');
  if (workspace) {
    plainId(workspace.id, 'workspace', name);
    stdout.write(`Found workspace ${name} (${workspace.id}).\n`);
  } else {
    workspace = { name, id: await createWorkspace(request, name, stdout) };
  }
  if (workspace.status !== 'active') await provision(request, workspace, stdout);
  return workspace;
}

async function mintOne(request, env, { job, label, workspaces, passphrase, stdout }) {
  const workspace = await readyWorkspace(request, workspaces, `sdk-e2e-${job}`, stdout);
  const key = (await request('POST', '/auth/api-keys', {
    body: { label, category: 'workspace', workspaceId: workspace.id },
  })).body;
  plainId(key.id, 'key', label);
  // First, so that revoke finds the key even when the rest fails.
  appendFileSync(env.GITHUB_OUTPUT, `${job}-key-id=${key.id}\n`);
  if (typeof key.key !== 'string' || !/^\S+$/.test(key.key)) {
    throw new Error(`POST /auth/api-keys returned key ${key.id} without a usable key.`);
  }
  appendFileSync(env.GITHUB_OUTPUT, `${job}-key=${encrypt(key.key, passphrase, label)}\n`);
  stdout.write(`Created workspace key ${label} (${key.id}).\n`);
}

// Tries every job, so that one workspace that will not provision stops only
// its own job.
async function mint(env, { stdout, stderr }) {
  const request = nams(env, required(env, 'MEMORY_ADMIN_API_KEY'));
  const passphrase = required(env, 'E2E_KEY_PASSPHRASE');
  const jobs = (env.E2E_JOBS ?? '').split(/\s+/).filter(Boolean).map((job) => ({ job, label: runLabel(env, job) }));
  if (jobs.length === 0) {
    stdout.write('No e2e job runs, so there is no key to mint.\n');
    return 0;
  }
  const { workspaces } = (await request('GET', '/users/me/workspaces')).body;
  let failures = 0;
  for (const { job, label } of jobs) {
    try {
      await mintOne(request, env, { job, label, workspaces, passphrase, stdout });
    } catch (error) {
      failures += 1;
      stderr.write(`E2E mint failed for sdk-e2e-${job}: ${error.message}\n`);
    }
  }
  return failures > 0 ? 1 : 0;
}

function unlock(env, { stdout }) {
  const label = runLabel(env, env.GITHUB_JOB);
  const key = decrypt(required(env, 'E2E_KEY'), required(env, 'E2E_KEY_PASSPHRASE'), label);
  if (!/^\S+$/.test(key)) throw new Error('E2E_KEY does not hold a usable key.');
  // The runner masks a value only from the line that registers it onwards.
  stdout.write(`::add-mask::${key}\n`);
  appendFileSync(env.GITHUB_ENV, `MEMORY_API_KEY=${key}\n`);
  stdout.write(`The next steps read the workspace key ${label} as MEMORY_API_KEY.\n`);
  return 0;
}

// Removes what earlier runs left in the job's workspace. Its ontology, keys
// and settings stay.
async function wipe(env, { stdout }) {
  const request = nams(env, required(env, 'MEMORY_API_KEY'));
  const deadline = Date.now() + WIPE_TIME_LIMIT_MINUTES * 60_000;
  let calls = 0;
  while (Date.now() < deadline) {
    calls += 1;
    const answer = await request('DELETE', '/memory/all', { timeoutMs: LONG_CALL_TIMEOUT_MS });
    if (answer.body.status === 'deleted') {
      stdout.write(`Deleted all memory of the job's workspace (${calls} calls).\n`);
      return 0;
    }
  }
  throw new Error(`The memory of the job's workspace was not deleted within ${WIPE_TIME_LIMIT_MINUTES} minutes `
    + `(${calls} calls); NAMS still answered incomplete.`);
}

// Activates the newest nams-default version, which NAMS binds to a new
// workspace, and deletes the workspace's own ontologies, among them a clone
// that a cancelled run left active.
async function resetOntology(env, { stdout }) {
  const request = nams(env, required(env, 'MEMORY_API_KEY'));
  const { ontologies } = (await request('GET', '/ontologies')).body;
  const template = ontologies.find((o) => o.is_system && o.name === DEFAULT_ONTOLOGY);
  if (!template) throw new Error(`GET /ontologies lists no system ontology named ${DEFAULT_ONTOLOGY}.`);
  const { versions } = (await request('GET', `/ontologies/${encodeURIComponent(template.id)}`)).body;
  const newest = versions.reduce((a, b) => (b.revision > a.revision ? b : a));
  await request('POST', '/ontologies/active', { body: { version_id: newest.id } });
  stdout.write(`Activated ${DEFAULT_ONTOLOGY} revision ${newest.revision} (${shown(newest.id)}).\n`);
  for (const { id, name } of ontologies.filter((o) => !o.is_system)) {
    try {
      await request('DELETE', `/ontologies/${encodeURIComponent(id)}`);
      stdout.write(`Deleted ontology ${name} (${shown(id)}).\n`);
    } catch (error) {
      if (error.status !== 404) throw error;
      stdout.write(`The ontology ${name} (${shown(id)}) was already gone.\n`);
    }
  }
  return 0;
}

// NAMS answers 404 for a key that is already revoked.
async function revokeKey(request, id) {
  try {
    await request('DELETE', `/auth/api-keys/${encodeURIComponent(id)}`);
    return {};
  } catch (error) {
    return error.status === 404 ? { gone: true } : { error };
  }
}

const revoked = ({ gone }, name) => (gone ? `The workspace key ${name} was already gone.\n` : `Revoked workspace key ${name}.\n`);

// Never fails the run: what it cannot revoke becomes a warning, and the sweep
// revokes it later.
async function revoke(env, { stdout }) {
  const ids = (env.E2E_KEY_IDS ?? '').split(/\s+/).filter(Boolean);
  const leftBehind = (message) => annotate(stdout, 'warning', 'E2E key left behind', message);
  if (ids.length === 0) {
    stdout.write('Mint created no key, so there is none to revoke.\n');
    return 0;
  }
  let request;
  try {
    request = nams(env, required(env, 'MEMORY_ADMIN_API_KEY'));
  } catch (error) {
    leftBehind(`Could not revoke workspace keys ${ids.map(shown).join(', ')}: ${error.message} `
      + 'The E2E Sweep revokes them later.');
    return 0;
  }
  for (const id of ids) {
    if (!isPlainId(id)) {
      leftBehind(`Could not revoke workspace key ${shown(id)}: it is not plain text.`);
      continue;
    }
    const outcome = await revokeKey(request, id);
    if (outcome.error) {
      leftBehind(`Could not revoke workspace key ${id}: ${outcome.error.message}. The E2E Sweep revokes it later.`);
    } else {
      stdout.write(revoked(outcome, id));
    }
  }
  return 0;
}

function minutesSince(timestamp) {
  // A zone name such as [UTC] after the offset is not ISO 8601.
  const time = Date.parse(String(timestamp ?? '').replace(/\[[^\]]*\]$/, ''));
  return Number.isNaN(time) ? undefined : Math.floor((Date.now() - time) / 60_000);
}

// Why the sweep keeps a CI key created at that time, or undefined.
function tooYoung(createdAt) {
  const age = minutesSince(createdAt);
  if (age === undefined) return 'NAMS gave no creation time';
  if (age < SWEEP_MIN_AGE_MINUTES) {
    return `created ${age} min ago, and the sweep revokes keys created more than ${SWEEP_MIN_AGE_MINUTES} min ago`;
  }
  return undefined;
}

// The status of a run attempt of this repository: GitHub reports it as
// completed only after the attempt's revoke job. Undefined when GitHub has no
// such run attempt. One lookup per run attempt.
function runAttempts(env) {
  const repository = required(env, 'GITHUB_REPOSITORY');
  const request = connect(required(env, 'GITHUB_API_URL'), required(env, 'GITHUB_TOKEN'), {
    Accept: 'application/vnd.github+json', 'X-GitHub-Api-Version': '2022-11-28',
  });
  const known = new Map();
  async function lookUp(run, attempt) {
    try {
      return { status: String((await request('GET', `/repos/${repository}/actions/runs/${run}/attempts/${attempt}`)).body.status) };
    } catch (error) {
      return error.status === 404 ? {} : { error };
    }
  }
  return (run, attempt) => {
    const key = `${run}-${attempt}`;
    if (!known.has(key)) known.set(key, lookUp(run, attempt));
    return known.get(key);
  };
}

// Revokes only keys with a CI label that are bound to a workspace (never an
// admin key), old enough, and whose run attempt has completed.
async function sweep(env, { stdout }, { dryRun }) {
  const request = nams(env, required(env, 'MEMORY_ADMIN_API_KEY'));
  const runAttempt = runAttempts(env);
  stdout.write(`${dryRun ? 'Dry run: lists' : 'Revokes'} the CI workspace keys created more than `
    + `${SWEEP_MIN_AGE_MINUTES} min ago whose run attempt has completed.\n`);
  const { keys } = (await request('GET', '/auth/api-keys')).body;
  let failures = 0;
  for (const { id, label, workspaceId, revokedAt, createdAt } of keys) {
    if (!CI_KEY_LABEL.test(label) || !workspaceId || revokedAt) continue;
    if (!isPlainId(id)) {
      stdout.write(`Kept workspace key ${label}: NAMS gave the ID ${JSON.stringify(id)}, which is not plain text.\n`);
      continue;
    }
    const name = `${label} (${id})`;
    const young = tooYoung(createdAt);
    if (young) {
      stdout.write(`Kept workspace key ${name}: ${young}.\n`);
      continue;
    }
    const { run, attempt } = parseLabel(label);
    const { status, error } = await runAttempt(run, attempt);
    if (error) {
      failures += 1;
      annotate(stdout, 'error', 'E2E sweep', `Could not look up run ${run}, attempt ${attempt} of workspace key ${name}: ${error.message}`);
    } else if (status !== undefined && status !== 'completed') {
      stdout.write(`Kept workspace key ${name}: run ${run}, attempt ${attempt} is ${status}.\n`);
    } else if (dryRun) {
      stdout.write(`Would revoke workspace key ${name}.\n`);
    } else {
      const outcome = await revokeKey(request, id);
      if (outcome.error) {
        failures += 1;
        annotate(stdout, 'error', 'E2E sweep', `Could not revoke workspace key ${name}: ${outcome.error.message}`);
      } else {
        stdout.write(revoked(outcome, name));
      }
    }
  }
  return failures > 0 ? 1 : 0;
}

const COMMANDS = {
  mint,
  unlock,
  wipe,
  'reset-ontology': resetOntology,
  revoke,
  sweep: (env, io, argv) => sweep(env, io, { dryRun: argv.includes('--dry-run') }),
};

async function main(argv, { env, stdout, stderr }) {
  const [command, ...rest] = argv;
  if (!Object.hasOwn(COMMANDS, command ?? '')) {
    stderr.write(`Usage: node .github/scripts/e2e-workspace.js ${Object.keys(COMMANDS).join(' | ')} [--dry-run]\n`);
    return 2;
  }
  try {
    return await COMMANDS[command](env, { stdout, stderr }, rest);
  } catch (error) {
    stderr.write(`E2E ${command} failed: ${error.message}\n`);
    return 1;
  }
}

module.exports = { main };

if (require.main === module) {
  main(process.argv.slice(2), process).then((code) => { process.exitCode = code; });
}
