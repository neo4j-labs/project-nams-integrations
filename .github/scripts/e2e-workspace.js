// Gives each e2e job a NAMS dev workspace of its own. Run with Node.js 24:
//
//   node .github/scripts/e2e-workspace.js setup
//     Creates sdk-e2e-<run id>-<run attempt>-<job>, provisions it and creates
//     a workspace key for it. Later steps of the job get the key as
//     MEMORY_API_KEY; the step outputs are workspace-id and key-id.
//   node .github/scripts/e2e-workspace.js teardown
//     Revokes E2E_KEY_ID and deletes E2E_WORKSPACE_ID. It never fails.
//   node .github/scripts/e2e-workspace.js sweep [--dry-run]
//     Removes the CI workspaces and keys that a lost runner left behind.
//
// GitHub Actions passes MEMORY_ENDPOINT (the NAMS dev API, with /v1) and
// MEMORY_ADMIN_API_KEY, an account-wide admin key. There is no default
// endpoint, so nothing here reaches production by accident.
// API: <MEMORY_ENDPOINT without /v1>/openapi.json
const { appendFileSync } = require('node:fs');

const REQUEST_TIMEOUT_MS = 30_000;
// NAMS answers a provision call within its 55 s request budget, and CloudFront
// and the load balancer close the connection at 60 s.
const PROVISION_CALL_TIMEOUT_MS = 90_000;
// Usually about a minute, occasionally two or three (POST /v1/workspace/provision).
const PROVISION_TIME_LIMIT_MINUTES = 5;

// Only CI creates workspaces with names like this, so the sweep deletes no
// other workspace of the account.
const CI_WORKSPACE_NAME = /^sdk-e2e-\d+-\d+-[a-z0-9-]+$/;
// Longer than the longest job timeout in e2e.yml, with a margin, so that the
// sweep never deletes a workspace that a running job still uses.
const SWEEP_MIN_AGE_MINUTES = 90;
// IDs from NAMS go into step outputs, headers, URL paths and the log, where a
// newline would start another output or a workflow command.
const PLAIN_ID = /^[A-Za-z0-9_-]+$/;

function workspaceName(env) {
  const name = `sdk-e2e-${env.GITHUB_RUN_ID ?? ''}-${env.GITHUB_RUN_ATTEMPT ?? ''}-${env.GITHUB_JOB ?? ''}`;
  if (!CI_WORKSPACE_NAME.test(name)) {
    throw new Error(`${name} is not a name that the E2E sweep deletes. GITHUB_RUN_ID and `
      + 'GITHUB_RUN_ATTEMPT must be numbers, and the job ID only lowercase letters, digits and hyphens.');
  }
  return name;
}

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

const isGone = (error) => error instanceof ApiError && error.status === 404;

const isPlainId = (id) => typeof id === 'string' && PLAIN_ID.test(id);

function plainId(id, noun, name) {
  if (!isPlainId(id)) throw new Error(`NAMS returned the ${noun} ID ${JSON.stringify(id)} for ${name}, which is not plain text.`);
  return id;
}

function client(env) {
  const endpoint = required(env, 'MEMORY_ENDPOINT').replace(/\/+$/, '');
  const adminKey = required(env, 'MEMORY_ADMIN_API_KEY');
  // NAMS's text goes on one line, so that it cannot start a workflow command.
  const clean = (text) => text.replaceAll(adminKey, '[REDACTED]').replace(/\s+/g, ' ').slice(0, 1_000);
  return async function request(method, path, { body, workspaceId, timeoutMs = REQUEST_TIMEOUT_MS } = {}) {
    const headers = { Authorization: `Bearer ${adminKey}`, Accept: 'application/json' };
    if (workspaceId) headers['X-Workspace-Id'] = workspaceId;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const response = await fetch(`${endpoint}${path}`, {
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

async function createWorkspace(request, name) {
  try {
    return (await request('POST', '/workspaces', { body: { name } })).body;
  } catch (error) {
    if (error.body?.error !== 'workspace_limit_reached') throw error;
    const { current, limit } = error.body;
    const counts = Number.isInteger(current) && Number.isInteger(limit) ? ` (${current} of ${limit})` : '';
    throw new Error(`NAMS refused to create ${name}: the account is at its limit of managed workspaces${counts}. `
      + 'The E2E Sweep workflow deletes CI workspaces that were left behind; '
      + 'the other workspaces of the account count towards the limit too.');
  }
}

async function provision(request, workspace, stdout) {
  const deadline = Date.now() + PROVISION_TIME_LIMIT_MINUTES * 60_000;
  while (Date.now() < deadline) {
    const answer = await request('POST', '/workspace/provision', {
      workspaceId: workspace.id, timeoutMs: PROVISION_CALL_TIMEOUT_MS,
    });
    if (answer.status !== 202) return answer.body;
    stdout.write(`The database of ${workspace.name} is still starting (HTTP 202); calling provision again.\n`);
  }
  throw new Error(`Workspace ${workspace.name} (${workspace.id}) was not provisioned within `
    + `${PROVISION_TIME_LIMIT_MINUTES} minutes; NAMS still answered 202.`);
}

async function setup(env, { stdout }) {
  const request = client(env);
  const name = workspaceName(env);
  const workspace = { name, id: plainId((await createWorkspace(request, name)).id, 'workspace', name) };
  appendFileSync(env.GITHUB_OUTPUT, `workspace-id=${workspace.id}\n`);
  stdout.write(`Created workspace ${name} (${workspace.id}).\n`);

  await provision(request, workspace, stdout);
  stdout.write(`Provisioned ${name}.\n`);

  const key = (await request('POST', '/auth/api-keys', {
    body: { label: name, category: 'workspace', workspaceId: workspace.id },
  })).body;
  if (typeof key.key !== 'string' || !/^\S+$/.test(key.key)) {
    throw new Error(`POST /auth/api-keys returned no usable key for ${name}.`);
  }
  plainId(key.id, 'key', name);
  // The runner masks a value only from the line that registers it onwards.
  stdout.write(`::add-mask::${key.key}\n`);
  appendFileSync(env.GITHUB_OUTPUT, `key-id=${key.id}\n`);
  appendFileSync(env.GITHUB_ENV, `MEMORY_API_KEY=${key.key}\n`);
  stdout.write(`Created workspace key ${key.id}; the next steps read it as MEMORY_API_KEY.\n`);
  return 0;
}

// Writes a workflow command. Its message is escaped, so that it stays one annotation.
function annotate(stdout, level, title, message) {
  const escaped = message.replaceAll('%', '%25').replaceAll('\r', '%0D').replaceAll('\n', '%0A');
  stdout.write(`::${level} title=${title}::${escaped}\n`);
}

const KINDS = {
  key: {
    noun: 'workspace key',
    verb: 'revoke',
    past: 'Revoked',
    later: 'The E2E sweep revokes it later.',
    remove: (request, id) => request('DELETE', `/auth/api-keys/${encodeURIComponent(id)}`),
  },
  workspace: {
    noun: 'workspace',
    verb: 'delete',
    past: 'Deleted',
    later: 'The E2E sweep deletes it later.',
    remove: (request, id) => request('DELETE', '/workspace', { workspaceId: id }),
  },
};

// Removes one key or workspace, and logs what happened. NAMS answers 404 for
// one that is already gone. Returns the error when it could not remove it.
async function remove(request, stdout, kind, id, label) {
  const { noun, past } = KINDS[kind];
  try {
    await KINDS[kind].remove(request, id);
    stdout.write(`${past} ${noun} ${label}.\n`);
  } catch (error) {
    if (!isGone(error)) return error;
    stdout.write(`The ${noun} ${label} was already gone.\n`);
  }
  return undefined;
}

// Never fails the job: what it cannot remove becomes a warning, and the sweep
// removes it later.
async function teardown(env, { stdout }) {
  const ids = { key: (env.E2E_KEY_ID ?? '').trim(), workspace: (env.E2E_WORKSPACE_ID ?? '').trim() };
  const request = ids.key || ids.workspace ? client(env) : undefined;
  for (const kind of ['key', 'workspace']) {
    const { noun, verb, later } = KINDS[kind];
    const id = ids[kind];
    if (!id) {
      stdout.write(`No ${noun} was created, so there is none to ${verb}.\n`);
      continue;
    }
    const error = await remove(request, stdout, kind, id, id);
    if (error) {
      annotate(stdout, 'warning', 'E2E workspace left behind', `Could not ${verb} ${noun} ${id}: ${error.message}. ${later}`);
    }
  }
  return 0;
}

function minutesSince(timestamp) {
  // A zone name such as [UTC] after the offset is not ISO 8601.
  const time = Date.parse(String(timestamp ?? '').replace(/\[[^\]]*\]$/, ''));
  return Number.isNaN(time) ? undefined : Math.floor((Date.now() - time) / 60_000);
}

// Why the sweep keeps something CI created at that time, or undefined.
function reasonToKeep(createdAt) {
  const age = minutesSince(createdAt);
  if (age === undefined) return 'NAMS gave no creation time';
  if (age < SWEEP_MIN_AGE_MINUTES) {
    return `created ${age} min ago, and the sweep removes what CI created more than `
      + `${SWEEP_MIN_AGE_MINUTES} min ago`;
  }
  return undefined;
}

function list(answer, field, path) {
  const items = answer.body[field];
  if (!Array.isArray(items)) throw new Error(`GET ${path} returned no ${field} list.`);
  return items;
}

async function sweep(env, { stdout }, { dryRun }) {
  const request = client(env);
  stdout.write(`${dryRun ? 'Dry run: lists' : 'Removes'} the CI workspaces and workspace keys created `
    + `more than ${SWEEP_MIN_AGE_MINUTES} min ago.\n`);
  let failures = 0;
  async function sweepOne(kind, id, label, createdAt) {
    const { noun, verb } = KINDS[kind];
    const keep = reasonToKeep(createdAt);
    if (keep) {
      stdout.write(`Kept ${noun} ${label}: ${keep}.\n`);
    } else if (dryRun) {
      stdout.write(`Would ${verb} ${noun} ${label}.\n`);
    } else {
      const error = await remove(request, stdout, kind, id, label);
      if (error) {
        failures += 1;
        annotate(stdout, 'error', 'E2E sweep', `Could not ${verb} ${noun} ${label}: ${error.message}`);
      }
    }
  }

  const workspaces = list(await request('GET', '/users/me/workspaces'), 'workspaces', '/users/me/workspaces');
  for (const { id, name, role } of workspaces) {
    if (!CI_WORKSPACE_NAME.test(name)) continue;
    if (!isPlainId(id)) {
      stdout.write(`Kept workspace ${name}: NAMS gave the ID ${JSON.stringify(id)}, which is not plain text.\n`);
      continue;
    }
    if (role !== 'owner') {
      stdout.write(`Kept workspace ${name} (${id}): the account is not its owner.\n`);
      continue;
    }
    let details;
    try {
      details = (await request('GET', '/workspace', { workspaceId: id })).body;
    } catch (error) {
      if (isGone(error)) {
        stdout.write(`The workspace ${name} (${id}) was already gone.\n`);
      } else {
        failures += 1;
        annotate(stdout, 'error', 'E2E sweep', `Could not look up workspace ${name} (${id}): ${error.message}`);
      }
      continue;
    }
    await sweepOne('workspace', id, `${name} (${id})`, details.createdAt);
  }

  // Deleting a workspace leaves its keys, and a lost runner never revoked them.
  const keys = list(await request('GET', '/auth/api-keys'), 'keys', '/auth/api-keys');
  for (const { id, label, workspaceId, revokedAt, createdAt } of keys) {
    if (!CI_WORKSPACE_NAME.test(label) || !workspaceId || revokedAt) continue;
    if (!isPlainId(id)) {
      stdout.write(`Kept workspace key ${label}: NAMS gave the ID ${JSON.stringify(id)}, which is not plain text.\n`);
      continue;
    }
    await sweepOne('key', id, `${label} (${id})`, createdAt);
  }
  return failures > 0 ? 1 : 0;
}

async function main(argv, { env, stdout, stderr }) {
  const [command] = argv;
  try {
    if (command === 'setup') return await setup(env, { stdout });
    if (command === 'teardown') return await teardown(env, { stdout });
    if (command === 'sweep') return await sweep(env, { stdout }, { dryRun: argv.includes('--dry-run') });
  } catch (error) {
    stderr.write(`E2E workspace ${command} failed: ${error.message}\n`);
    return 1;
  }
  stderr.write('Usage: node .github/scripts/e2e-workspace.js setup | teardown | sweep [--dry-run]\n');
  return 2;
}

module.exports = { main };

if (require.main === module) {
  main(process.argv.slice(2), process).then((code) => { process.exitCode = code; });
}
