// Run with Node.js 20+: node .github/scripts/update-tck-pin.js [--dry-run]
// The workflow passes GH_TOKEN, and TOKEN_SOURCE=app when that token is the
// GitHub App's. GitHub Actions sets GITHUB_REPOSITORY and GITHUB_API_URL.
// API: https://docs.github.com/en/rest/git
const { readFileSync } = require('node:fs');

const TCK_REPOSITORY = 'neo4j-labs/agent-memory-tck';
const TCK_BRANCH = 'main';
const PIN_FILE = '.github/tck-ref';
const BOT_BRANCH = 'bot/tck-pin';
const BASE_BRANCH = 'main';

const API_URL = (process.env.GITHUB_API_URL || 'https://api.github.com').replace(/\/+$/, '');
const TOKEN = process.env.GH_TOKEN?.trim();
const REPOSITORY = process.env.GITHUB_REPOSITORY;
const STARTS_CI = process.env.TOKEN_SOURCE === 'app';
const DRY_RUN = process.argv.includes('--dry-run');

const CI_NOTE = [
  '> [!NOTE]',
  '> The workflow\'s `GITHUB_TOKEN` opens and updates this PR, so CI does not start by itself.',
  '> To start CI, close this PR and reopen it.',
  '> CI starts by itself once the repository has the `nams-sdk-sync` GitHub App:',
  '> the variable `SDK_SYNC_APP_ID` and the secret `SDK_SYNC_APP_PRIVATE_KEY`.',
];

async function request(path, { method = 'GET', body, optional = false } = {}) {
  const response = await fetch(`${API_URL}${path}`, {
    method,
    headers: {
      Authorization: `Bearer ${TOKEN}`,
      Accept: 'application/vnd.github+json',
      'X-GitHub-Api-Version': '2022-11-28',
      ...(body ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(30_000),
  });
  if (optional && response.status === 404) return undefined;
  if (!response.ok) {
    const detail = (await response.text()).replaceAll(TOKEN, '[REDACTED]').trim().slice(0, 2_000);
    throw new Error(`${method} ${path} failed: HTTP ${response.status} ${response.statusText}`
      + (detail ? `: ${detail}` : ''));
  }
  return response.json();
}

const shortSha = (sha) => sha.slice(0, 7);
const subject = (message) => message.split('\n', 1)[0];
const plural = (count, noun) => `${count} ${noun}${count === 1 ? '' : 's'}`;
const pinTitle = (sha) => `Update the TCK pin to ${shortSha(sha)}`;

// Inside a code span, GitHub links no `#123` reference and notifies no @mention.
function codeSpan(text) {
  const longestRun = Math.max(0, ...(text.match(/`+/g) || []).map((run) => run.length));
  const fence = '`'.repeat(longestRun + 1);
  const padding = text.startsWith('`') || text.endsWith('`') ? ' ' : '';
  return `${fence}${padding}${text}${padding}${fence}`;
}

const commitLink = (commit) => `[\`${shortSha(commit.sha)}\`](${commit.html_url})`;

function pullBody(comparison, head) {
  const unlisted = comparison.total_commits - comparison.commits.length;
  return [
    `Moves the TCK pin in \`${PIN_FILE}\` from ${commitLink(comparison.base_commit)} to ${commitLink(head)}, `
      + `the head of \`${TCK_REPOSITORY}\` \`${TCK_BRANCH}\`.`,
    '',
    `### TCK commits (${comparison.total_commits})`,
    '',
    ...comparison.commits.map((c) => `- ${commitLink(c)} ${codeSpan(subject(c.commit.message))}`),
    ...(unlisted > 0
      ? ['', `The oldest ${unlisted === 1 ? 'commit is' : `${plural(unlisted, 'commit')} are`} not listed here.`]
      : []),
    '',
    `[Compare the commits](${comparison.html_url})`,
    ...(STARTS_CI ? [] : ['', ...CI_NOTE]),
  ].join('\n');
}

async function pinOnCommit(sha) {
  const file = await request(`/repos/${REPOSITORY}/contents/${PIN_FILE}?ref=${sha}`);
  return Buffer.from(file.content, file.encoding).toString('utf8').trim();
}

// One commit on top of the base branch, so a newer pin replaces the older one.
async function pushPin(headSha) {
  const base = await request(`/repos/${REPOSITORY}/commits/${BASE_BRANCH}`);
  const branch = await request(`/repos/${REPOSITORY}/git/ref/heads/${BOT_BRANCH}`, { optional: true });
  if (DRY_RUN) {
    console.log(`Would ${branch ? 'force-push' : 'create'} ${BOT_BRANCH}: one commit on ${BASE_BRANCH} `
      + `(${shortSha(base.sha)}) that sets ${PIN_FILE} to ${headSha}.`);
    return;
  }

  const tree = await request(`/repos/${REPOSITORY}/git/trees`, { method: 'POST', body: {
    base_tree: base.commit.tree.sha,
    tree: [{ path: PIN_FILE, mode: '100644', type: 'blob', content: `${headSha}\n` }],
  } });
  const commit = await request(`/repos/${REPOSITORY}/git/commits`, { method: 'POST', body: {
    message: pinTitle(headSha),
    tree: tree.sha,
    parents: [base.sha],
  } });
  if (branch) {
    await request(`/repos/${REPOSITORY}/git/refs/heads/${BOT_BRANCH}`, { method: 'PATCH', body: {
      sha: commit.sha, force: true,
    } });
  } else {
    await request(`/repos/${REPOSITORY}/git/refs`, { method: 'POST', body: {
      ref: `refs/heads/${BOT_BRANCH}`, sha: commit.sha,
    } });
  }
  console.log(`${branch ? 'Force-pushed' : 'Created'} ${BOT_BRANCH} at ${commit.sha}.`);
}

// Returns false when the branch has commits that the bot did not make.
async function updateBranch(openPull, headSha) {
  if (!openPull) {
    await pushPin(headSha);
    return true;
  }
  if (await pinOnCommit(openPull.head.sha) === headSha) {
    console.log(`${BOT_BRANCH} already pins ${headSha}.`);
    return true;
  }
  const { ahead_by: aheadBy } = await request(
    `/repos/${REPOSITORY}/compare/${BASE_BRANCH}...${openPull.head.sha}`,
  );
  const others = aheadBy - 1;
  if (others > 0) {
    console.log(`::warning::${BOT_BRANCH} has ${plural(others, 'commit')} that the bot did not make, `
      + `so the bot leaves ${openPull.html_url} as it is. Merge or close it, and the next run pins ${headSha}.`);
    return false;
  }
  await pushPin(headSha);
  return true;
}

async function updatePull(openPull, title, body) {
  if (DRY_RUN) {
    console.log(openPull
      ? `Would update ${openPull.html_url}:`
      : `Would open a PR from ${BOT_BRANCH} to ${BASE_BRANCH}:`);
    console.log(`\n${title}\n\n${body}`);
    return;
  }
  const pull = openPull
    ? await request(`/repos/${REPOSITORY}/pulls/${openPull.number}`, { method: 'PATCH', body: { title, body } })
    : await request(`/repos/${REPOSITORY}/pulls`, { method: 'POST', body: {
      title, head: BOT_BRANCH, base: BASE_BRANCH, body,
    } });
  console.log(`${openPull ? 'Updated' : 'Opened'} ${pull.html_url}.`);
}

async function main() {
  if (!TOKEN) throw new Error('GH_TOKEN is required.');
  if (!REPOSITORY) throw new Error('GITHUB_REPOSITORY is required.');
  const pin = readFileSync(PIN_FILE, 'utf8').trim();
  if (!/^[0-9a-f]{40}$/.test(pin)) throw new Error(`${PIN_FILE} must hold one full commit SHA.`);
  const head = await request(`/repos/${TCK_REPOSITORY}/commits/${TCK_BRANCH}`);
  console.log(`TCK pin: ${pin}. ${TCK_REPOSITORY} ${TCK_BRANCH}: ${head.sha}.`);
  if (head.sha === pin) {
    console.log('The TCK pin is current.');
    return;
  }
  const comparison = await request(`/repos/${TCK_REPOSITORY}/compare/${pin}...${head.sha}`);
  if (comparison.status !== 'ahead') {
    throw new Error(`${TCK_REPOSITORY} ${TCK_BRANCH} (${head.sha}) does not descend from the pin (${pin}): `
      + `${comparison.status}. Choose the pin by hand.`);
  }
  console.log(`${plural(comparison.total_commits, 'new TCK commit')}.`);

  const query = new URLSearchParams({
    state: 'open', head: `${REPOSITORY.split('/')[0]}:${BOT_BRANCH}`, base: BASE_BRANCH,
  });
  const [openPull] = await request(`/repos/${REPOSITORY}/pulls?${query}`);
  if (!await updateBranch(openPull, head.sha)) return;
  await updatePull(openPull, pinTitle(head.sha), pullBody(comparison, head));
}

main().catch((error) => {
  console.error(`TCK pin update failed: ${error.message}`);
  process.exitCode = 1;
});
