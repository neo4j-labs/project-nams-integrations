// Run with Node.js 20+: node .github/scripts/nams-version.js
// Logs the version and commit of the NAMS service at MEMORY_ENDPOINT (with
// /v1), and adds them to the job summary, so each e2e result names the
// deployment it ran against. /version needs no key.
const { appendFileSync } = require('node:fs');

const ENDPOINT = (process.env.MEMORY_ENDPOINT || '').trim().replace(/\/+$/, '');

async function main() {
  if (!ENDPOINT) throw new Error('MEMORY_ENDPOINT is required.');
  const response = await fetch(`${ENDPOINT}/version`, {
    headers: { Accept: 'application/json' },
    signal: AbortSignal.timeout(10_000),
  });
  if (!response.ok) {
    throw new Error(`GET /version failed: HTTP ${response.status} ${response.statusText}`);
  }
  const { version, commit, environment } = await response.json();
  if (!version || !commit) throw new Error('GET /version returned no version or commit.');

  const where = environment ? ` (${environment})` : '';
  console.log(`NAMS ${version}${where}, commit ${commit}`);
  if (process.env.GITHUB_STEP_SUMMARY) {
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, `NAMS ${version}${where}, commit \`${commit}\`\n`);
  }
}

main().catch((error) => {
  console.error(`NAMS version check failed: ${error.message}`);
  process.exitCode = 1;
});
