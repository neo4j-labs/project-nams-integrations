// Decides whether the Claude workflow runs, and on what. Its gate job runs it at
// the root of a checkout of main:
//   node .github/scripts/claude-gate.js
// GitHub Actions sets GITHUB_EVENT_NAME, GITHUB_EVENT_PATH, GITHUB_REF,
// GITHUB_REPOSITORY, GITHUB_API_URL and GITHUB_OUTPUT. The workflow passes
// GH_TOKEN, a read-only workflow token, and APP_SLUG once the nams-sdk-sync
// App is set up.
//
// It writes the outputs that the later jobs read: `mode` is `chunk`, `fix` or
// empty, and `reply` is the reason a PR was refused, for the person who asked.
const { appendFileSync, readFileSync } = require('node:fs');
const { LANGUAGES, isEntry } = require('./check-coverage');

const API_URL = (process.env.GITHUB_API_URL || 'https://api.github.com').replace(/\/+$/, '');
const TOKEN = process.env.GH_TOKEN?.trim();
const REPOSITORY = process.env.GITHUB_REPOSITORY;
const APP_SLUG = process.env.APP_SLUG?.trim() || '';

const BOT_BRANCH_PREFIX = 'bot/nams-spec-';
const SYNC_LABEL = 'nams-sync';
const CHUNK_BRANCH_PREFIX = 'claude/nams-sync-';
const MANIFEST = 'contract/coverage.json';
const SOURCE = 'contract/nams-source.json';
const NAMS = 'https://github.com/neo4j-labs/project-nams';
const WORKFLOW_BOT = { login: 'github-actions[bot]', id: 41898282 };
const WRITE = new Set(['admin', 'write']);
const MAX_PAGES = 50;
// The operations reach Claude's prompt and the PR body.
const OPERATION = /^(GET|PUT|POST|DELETE|OPTIONS|HEAD|PATCH|TRACE) \/[A-Za-z0-9._~{}/:@-]*$/;
// The action's own trigger: the phrase in any case, after a space or at the
// start, before punctuation, a space or the end.
const MENTION = /(^|\s)@claude([\s.,!?;:]|$)/i;

async function request(path, { optional = false, raw = false } = {}) {
  const response = await fetch(`${API_URL}${path}`, {
    headers: {
      Authorization: `Bearer ${TOKEN}`,
      Accept: raw ? 'application/vnd.github.raw+json' : 'application/vnd.github+json',
      'X-GitHub-Api-Version': '2022-11-28',
    },
    signal: AbortSignal.timeout(30_000),
  });
  if (optional && response.status === 404) return undefined;
  if (!response.ok) {
    const detail = (await response.text()).replaceAll(TOKEN, '[REDACTED]').trim().slice(0, 2_000);
    throw new Error(`GET ${path} failed: HTTP ${response.status} ${response.statusText}${detail ? `: ${detail}` : ''}`);
  }
  return raw ? response.text() : response.json();
}

async function every(path) {
  const items = [];
  for (let page = 1; page <= MAX_PAGES; page++) {
    const batch = await request(`${path}?per_page=100&page=${page}`);
    items.push(...batch);
    if (batch.length < 100) return items;
  }
  throw new Error(`${path} has more than ${MAX_PAGES * 100} items.`);
}

async function jsonAt(path, ref) {
  return JSON.parse(await request(`/repos/${REPOSITORY}/contents/${path}?ref=${ref}`, { raw: true }));
}

// Maintain is reported as write, and triage as read.
async function permissionOf(login) {
  const result = await request(`/repos/${REPOSITORY}/collaborators/${encodeURIComponent(login)}/permission`, { optional: true });
  return result?.permission ?? 'none';
}

const appBot = () => (APP_SLUG ? `${APP_SLUG}[bot]` : undefined);
const trustedBots = () => [WORKFLOW_BOT.login, ...(APP_SLUG ? [appBot()] : [])];

// A deleted fork has no head repository.
function isFromRepository(pull, repository) {
  return pull.head.repo?.id === repository.id;
}

// Before this repository has the App's ID, its slug is taken to be its name.
function isBotPull(pull, repository) {
  return pull.user?.type === 'Bot'
    && pull.user.login === `${APP_SLUG || 'nams-sdk-sync'}[bot]`
    && isFromRepository(pull, repository)
    && pull.base.ref === repository.default_branch
    && pull.head.ref.startsWith(BOT_BRANCH_PREFIX)
    && pull.labels.some((label) => label.name === SYNC_LABEL);
}

// The operations that the bot PR made pending in a language, and that main
// still has pending there.
function newlyPending(before, after, current) {
  return Object.keys(after).sort().flatMap((operation) => {
    const entry = after[operation];
    if (!isEntry(entry) || 'excluded' in entry) return [];
    const languages = LANGUAGES.filter((language) => entry[language] === 'pending'
      && before[operation]?.[language] !== 'pending'
      && current[operation]?.[language] === 'pending');
    return languages.length ? [{ operation, languages }] : [];
  });
}

function checkContract(manifest, source) {
  if (!Object.keys(manifest).every((operation) => OPERATION.test(operation))) {
    throw new Error(`${MANIFEST} has an operation that is not METHOD /path.`);
  }
  if (!/^[0-9a-f]{40}$/.test(source.commit || '')) throw new Error(`${SOURCE} has no NAMS commit SHA.`);
  if ('pullRequest' in source && !Number.isInteger(source.pullRequest)) {
    throw new Error(`${SOURCE} has a NAMS PR that is not a number.`);
  }
}

function chunkBody(pull, source, list) {
  const commit = `[\`${source.commit.slice(0, 7)}\`](${NAMS}/commit/${source.commit})`;
  const from = source.pullRequest
    ? `from [neo4j-labs/project-nams#${source.pullRequest}](${NAMS}/pull/${source.pullRequest})`
    : 'from a push to NAMS `development` with no PR';
  return [
    `Maps the operations that #${pull.number} added to \`${MANIFEST}\` as \`pending\`, in each language where `
      + `\`main\` still has them \`pending\`. #${pull.number} pinned the NAMS spec at ${commit}, ${from}.`,
    '',
    '### Operations',
    '',
    list,
  ].join('\n');
}

async function chunkFor(pull) {
  const comparison = await request(`/repos/${REPOSITORY}/compare/${pull.base.sha}...${pull.head.sha}`);
  const before = await jsonAt(MANIFEST, comparison.merge_base_commit.sha);
  const after = await jsonAt(MANIFEST, pull.head.sha);
  const source = await jsonAt(SOURCE, pull.head.sha);
  checkContract(after, source);
  const current = JSON.parse(readFileSync(MANIFEST, 'utf8'));
  const operations = newlyPending(before, after, current);
  if (!operations.length) return { skip: `#${pull.number} added no operation that is still pending.` };

  const branch = `${CHUNK_BRANCH_PREFIX}${pull.number}`;
  if (await request(`/repos/${REPOSITORY}/git/ref/heads/${branch}`, { optional: true })) {
    return { skip: `${branch} exists: a chunk run for #${pull.number} has pushed it. Delete the branch to run again.` };
  }
  const list = operations.map(({ operation, languages }) => `- \`${operation}\`: ${languages.join(', ')}`).join('\n');
  return {
    mode: 'chunk',
    'bot-pr': pull.number,
    branch,
    'nams-pr': source.pullRequest ?? '',
    'nams-commit': source.commit,
    operations: list,
    'pr-title': `Map the operations that #${pull.number} added`,
    'pr-body': chunkBody(pull, source, list),
  };
}

// The PR that the push made by merging it, found from GitHub, not from the
// commit message.
async function decidePush(event) {
  const pulls = await request(`/repos/${REPOSITORY}/commits/${event.after}/pulls`);
  const merged = pulls.find((pull) => pull.merged_at && pull.merge_commit_sha === event.after);
  if (!merged) return { skip: `${event.after.slice(0, 7)} is not the merge of a PR.` };
  if (!isBotPull(merged, event.repository)) return { skip: `#${merged.number} is not a bot PR.` };
  return chunkFor(merged);
}

// A person asked for this run, so what would skip a push fails it.
async function decideDispatch(event) {
  const main = event.repository.default_branch;
  if (process.env.GITHUB_REF !== `refs/heads/${main}`) {
    throw new Error(`The Claude workflow runs only from ${main}, not ${process.env.GITHUB_REF}.`);
  }
  const number = event.inputs?.['bot-pr'];
  if (!/^[1-9][0-9]*$/.test(number || '')) throw new Error('bot-pr must be the number of a merged bot PR.');
  const pull = await request(`/repos/${REPOSITORY}/pulls/${number}`);
  if (!isBotPull(pull, event.repository)) throw new Error(`#${number} is not a bot PR.`);
  if (!pull.merged_at) throw new Error(`#${number} is not merged.`);
  const decision = await chunkFor(pull);
  if (decision.skip) throw new Error(decision.skip);
  return decision;
}

function pullProblem(pull, repository) {
  const main = repository.default_branch;
  if (pull.state !== 'open') return `#${pull.number} is ${pull.state}.`;
  if (!isFromRepository(pull, repository)) return `#${pull.number} is from a fork, and Claude never works on a fork's code.`;
  if (pull.head.ref === main) return `#${pull.number} is from ${main}, and Claude never pushes to ${main}.`;
  if (pull.head.ref.startsWith(BOT_BRANCH_PREFIX) || pull.labels.some((label) => label.name === SYNC_LABEL)) {
    return `#${pull.number} is a bot PR, which a person fixes.`;
  }
  return undefined;
}

// The author wrote the title and body that Claude reads.
async function authorProblem(pull) {
  const { user } = pull;
  const who = `${user.login}, who opened #${pull.number},`;
  if (user.type === 'Bot') {
    return trustedBots().includes(user.login) ? undefined : `${who} is not the nams-sdk-sync App or the workflow bot.`;
  }
  const permission = await permissionOf(user.login);
  return WRITE.has(permission) ? undefined : `${who} has the ${permission} permission; Claude works on a PR by someone with write access.`;
}

// The action passes every comment and review of the PR to Claude, unless
// include_comments_by_actor names whose it passes.
async function trustedCommenters(number, commenter) {
  const threads = await Promise.all([
    every(`/repos/${REPOSITORY}/issues/${number}/comments`),
    every(`/repos/${REPOSITORY}/pulls/${number}/comments`),
    every(`/repos/${REPOSITORY}/pulls/${number}/reviews`),
  ]);
  const authors = new Map(threads.flat().filter((item) => item.user).map((item) => [item.user.login, item.user]));
  const trusted = new Set([commenter]);
  for (const [login, user] of authors) {
    if (user.type === 'Bot' ? trustedBots().includes(login) : WRITE.has(await permissionOf(login))) trusted.add(login);
  }
  return [...trusted].sort();
}

async function decideComment(event) {
  const { action, issue, comment } = event;
  if (action !== 'created') return { skip: 'only a new comment starts Claude.' };
  if (!issue.pull_request) return { skip: `#${issue.number} is an issue, not a PR.` };
  if (!MENTION.test(comment.body || '')) return { skip: 'the comment does not mention @claude.' };
  if (comment.user.type !== 'User') return { skip: `${comment.user.login} is an App, and an App cannot start Claude.` };
  const permission = await permissionOf(comment.user.login);
  if (!WRITE.has(permission)) {
    return { skip: `${comment.user.login} has the ${permission} permission; @claude needs write or admin.` };
  }

  const pull = await request(`/repos/${REPOSITORY}/pulls/${issue.number}`);
  const problem = pullProblem(pull, event.repository) || await authorProblem(pull);
  if (problem) return { skip: problem, reply: `Claude did not start: ${problem}` };
  return {
    mode: 'fix',
    pr: pull.number,
    'head-ref': pull.head.ref,
    'head-sha': pull.head.sha,
    commenters: (await trustedCommenters(pull.number, comment.user.login)).join(','),
  };
}

const DECIDE = { push: decidePush, workflow_dispatch: decideDispatch, issue_comment: decideComment };

// Claude's commits carry the name of the bot whose token pushes them.
async function commitIdentity() {
  if (!APP_SLUG) return WORKFLOW_BOT;
  const user = await request(`/users/${encodeURIComponent(appBot())}`);
  return { login: user.login, id: user.id };
}

function writeOutputs(outputs) {
  const lines = Object.entries(outputs).map(([name, value]) => {
    const text = String(value ?? '');
    if (!text.includes('\n')) return `${name}=${text}\n`;
    const delimiter = `EOF_${name.toUpperCase().replace(/-/g, '_')}`;
    if (text.split('\n').includes(delimiter)) throw new Error(`The ${name} output holds its delimiter.`);
    return `${name}<<${delimiter}\n${text}\n${delimiter}\n`;
  });
  appendFileSync(process.env.GITHUB_OUTPUT, lines.join(''));
}

async function main() {
  if (!TOKEN) throw new Error('GH_TOKEN is required.');
  if (!REPOSITORY) throw new Error('GITHUB_REPOSITORY is required.');
  const decide = DECIDE[process.env.GITHUB_EVENT_NAME];
  if (!decide) throw new Error(`The Claude workflow does not run on ${process.env.GITHUB_EVENT_NAME}.`);
  const decision = await decide(JSON.parse(readFileSync(process.env.GITHUB_EVENT_PATH, 'utf8')));
  if (decision.skip) {
    console.log(`::notice title=Claude::${decision.skip}`);
    writeOutputs({ mode: '', ...(decision.reply ? { reply: decision.reply } : {}) });
    return;
  }
  const identity = await commitIdentity();
  writeOutputs({ ...decision, 'bot-name': identity.login, 'bot-id': identity.id });
}

main().catch((error) => {
  console.error(`claude-gate: ${error.message}`);
  process.exitCode = 1;
});
