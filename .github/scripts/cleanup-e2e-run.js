// Run with Node.js 20+: node .github/scripts/cleanup-e2e-run.js
// Deletes what one run of the e2e workflow stored in the shared NAMS dev
// workspace, and nothing that another run, PR or person stored:
//   - the memory of each user whose ID starts with e2e-<GITHUB_RUN_ID>-. The
//     workflow sets MEMORY_E2E_USER_ID to e2e-<run id>-<attempt>-<sdk>, and
//     each suite appends a random part to it for every user it creates.
//   - the shared entities (no user) whose description carries the run's
//     provenance tag, [tck:<sdk>:<GITHUB_RUN_ID>:<test>].
// GitHub Actions passes MEMORY_ENDPOINT (with /v1), MEMORY_API_KEY and GITHUB_RUN_ID.
// API: <MEMORY_ENDPOINT without /v1>/openapi.json
const ENDPOINT = (process.env.MEMORY_ENDPOINT || '').trim().replace(/\/+$/, '');
const API_KEY = process.env.MEMORY_API_KEY?.trim();
const RUN_ID = process.env.GITHUB_RUN_ID?.trim();
// DELETE /memory removes a large user in batches and answers "incomplete" until done.
const MAX_MEMORY_DELETES = 30;

const USERS_QUERY = 'MATCH (n) WHERE n.userId STARTS WITH $prefix '
  + 'RETURN DISTINCT n.userId AS userId ORDER BY userId';
const ENTITIES_QUERY = "MATCH (e:Entity) WHERE e.description STARTS WITH '[tck:' "
  + 'AND e.description CONTAINS $tag RETURN e.id AS id ORDER BY id';

async function request(path, { method = 'GET', body, allowNotFound = false } = {}) {
  const response = await fetch(`${ENDPOINT}${path}`, {
    method,
    headers: {
      Authorization: `Bearer ${API_KEY}`,
      Accept: 'application/json',
      ...(body ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(30_000),
  });
  if (allowNotFound && response.status === 404) return undefined;
  if (!response.ok) {
    const detail = (await response.text()).replaceAll(API_KEY, '[REDACTED]').trim().slice(0, 2_000);
    throw new Error(
      `${method} ${path.split('?')[0]} failed: HTTP ${response.status} ${response.statusText}`
      + (detail ? `: ${detail}` : ''),
    );
  }
  return response.json();
}

// The query console is read-only and pages at 1000 rows.
async function queryColumn(cypher, params, column) {
  const values = [];
  let offset = 0;
  while (offset !== undefined) {
    const page = await request('/query', { method: 'POST', body: { cypher, params, offset } });
    for (const row of page.rows || []) values.push(row[column]);
    offset = page.hasMore ? page.nextOffset : undefined;
  }
  return values;
}

async function deleteUserMemory(userId) {
  for (let call = 1; call <= MAX_MEMORY_DELETES; call++) {
    const result = await request(`/memory?userId=${encodeURIComponent(userId)}`, { method: 'DELETE' });
    if (result.status !== 'incomplete') return;
  }
  throw new Error(`The memory of ${userId} was still incomplete after ${MAX_MEMORY_DELETES} deletes.`);
}

async function main() {
  if (!API_KEY) throw new Error('MEMORY_API_KEY is required.');
  if (!ENDPOINT) throw new Error('MEMORY_ENDPOINT is required.');
  if (!/^[0-9]+$/.test(RUN_ID || '')) throw new Error('GITHUB_RUN_ID must be a run number.');

  const prefix = `e2e-${RUN_ID}-`;
  const users = await queryColumn(USERS_QUERY, { prefix }, 'userId');
  for (const userId of users) await deleteUserMemory(userId);
  console.log(`Deleted the memory of ${users.length} users with IDs starting ${prefix}`);

  const entities = await queryColumn(ENTITIES_QUERY, { tag: `:${RUN_ID}:` }, 'id');
  for (const id of entities) {
    await request(`/entities/${encodeURIComponent(id)}`, { method: 'DELETE', allowNotFound: true });
  }
  console.log(`Deleted ${entities.length} shared entities tagged with run ${RUN_ID}`);
}

main().catch((error) => {
  console.error(`E2E cleanup failed: ${error.message}`);
  process.exitCode = 1;
});
