const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { once } = require('node:events');
const { mkdirSync, mkdtempSync, rmSync, writeFileSync } = require('node:fs');
const { createServer } = require('node:http');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'update-tck-pin.js');
const TCK = 'neo4j-labs/agent-memory-tck';
const REPO = 'acme/integrations';
const TOKEN = 'test-sync-token';
const sha = (char) => char.repeat(40);

const tckCommitUrl = (commitSha) => `https://github.com/${TCK}/commit/${commitSha}`;
const listedCommits = (body) => body.split('\n').filter((line) => line.startsWith('- '));

// An in-memory GitHub: a linear TCK history, and the integrations repository
// with its main branch, other branches, commits made through the API, and PRs.
function fakeGitHub({
  tckHistory, tckMain = tckHistory.at(-1).sha, compareLimit = 250, failures = {}, repo = {},
}) {
  const requests = [];
  const state = {
    main: { sha: sha('1'), tree: 'main-tree' },
    branches: {},
    commits: {},
    trees: {},
    pulls: [],
    ...repo,
  };
  const tckHead = () => tckHistory.find((c) => c.sha === tckMain);
  const tckIndex = (ref) => tckHistory.findIndex((c) => c.sha === ref);
  const repoPath = `/repos/${REPO}`;
  const owner = REPO.split('/')[0];

  function commitJson(commit) {
    return { sha: commit.sha, html_url: tckCommitUrl(commit.sha), commit: { message: commit.message } };
  }

  function tckCompare(_, [, base, head]) {
    const from = tckIndex(base);
    const to = tckIndex(head);
    if (from === -1 || to === -1) return { status: 404, body: { message: 'Not Found' } };
    const commits = tckHistory.slice(from + 1, to + 1).map(commitJson);
    // Without paging, GitHub lists only the newest 250 commits of a comparison.
    return { body: {
      status: from === to ? 'identical' : from < to ? 'ahead' : 'behind',
      ahead_by: commits.length,
      total_commits: commits.length,
      html_url: `https://github.com/${TCK}/compare/${base}...${head}`,
      base_commit: commitJson(tckHistory[from]),
      commits: commits.slice(-compareLimit),
    } };
  }

  function pullJson(pull) {
    return {
      number: pull.number,
      state: pull.state,
      title: pull.title,
      body: pull.body,
      html_url: `https://github.com/${REPO}/pull/${pull.number}`,
      head: { ref: pull.head, sha: state.branches[pull.head]?.sha, label: `${owner}:${pull.head}` },
      base: { ref: pull.base },
    };
  }

  const routes = [
    ['GET', `${repoPath}/contents/.github/tck-ref`, ({ query }) => {
      const content = fileAt(query.ref, '.github/tck-ref');
      return content === undefined
        ? { status: 404, body: { message: 'Not Found' } }
        : { body: { encoding: 'base64', content: Buffer.from(content).toString('base64') } };
    }],
    ['GET', `/repos/${TCK}/commits/main`, () => ({ body: commitJson(tckHead()) })],
    ['GET', new RegExp(`^/repos/${TCK}/compare/([0-9a-f]+)\\.\\.\\.([0-9a-f]+)$`), tckCompare],
    ['GET', `${repoPath}/commits/main`, () => ({
      body: { sha: state.main.sha, commit: { tree: { sha: state.main.tree } } },
    })],
    ['GET', new RegExp(`^${repoPath}/compare/main\\.\\.\\.(.+)$`), (_, [, head]) => {
      let aheadBy = 0;
      for (let commit = head; state.commits[commit]; commit = state.commits[commit].parents[0]) aheadBy++;
      return { body: { status: 'ahead', ahead_by: aheadBy } };
    }],
    ['GET', `${repoPath}/pulls`, ({ query }) => ({
      body: state.pulls
        .filter((p) => (!query.state || p.state === query.state)
          && (!query.head || `${owner}:${p.head}` === query.head)
          && (!query.base || p.base === query.base))
        .map(pullJson),
    })],
    ['GET', new RegExp(`^${repoPath}/git/ref/heads/(.+)$`), (_, [, name]) => (state.branches[name]
      ? { body: { ref: `refs/heads/${name}`, object: { sha: state.branches[name].sha } } }
      : { status: 404, body: { message: 'Not Found' } })],
    ['POST', `${repoPath}/git/trees`, ({ body }) => {
      const treeSha = `tree-${Object.keys(state.trees).length + 1}`;
      state.trees[treeSha] = body;
      return { status: 201, body: { sha: treeSha } };
    }],
    ['POST', `${repoPath}/git/commits`, ({ body }) => {
      const commitSha = `commit-${Object.keys(state.commits).length + 1}`;
      state.commits[commitSha] = body;
      return { status: 201, body: { sha: commitSha } };
    }],
    ['POST', `${repoPath}/git/refs`, ({ body }) => {
      const name = body.ref.replace(/^refs\/heads\//, '');
      if (state.branches[name]) return { status: 422, body: { message: 'Reference already exists' } };
      state.branches[name] = { sha: body.sha };
      return { status: 201, body: { ref: body.ref, object: { sha: body.sha } } };
    }],
    ['POST', `${repoPath}/pulls`, ({ body }) => {
      if (state.pulls.some((p) => p.state === 'open' && p.head === body.head && p.base === body.base)) {
        return { status: 422, body: { message: 'A pull request already exists' } };
      }
      const pull = { number: 100 + state.pulls.length, state: 'open', ...body };
      state.pulls.push(pull);
      return { status: 201, body: pullJson(pull) };
    }],
    ['PATCH', new RegExp(`^${repoPath}/git/refs/heads/(.+)$`), ({ body }, [, name]) => {
      if (!state.branches[name]) return { status: 422, body: { message: 'Reference does not exist' } };
      // The bot's new commit never descends from its previous one.
      if (body.force !== true) return { status: 422, body: { message: 'Update is not a fast forward' } };
      state.branches[name] = { sha: body.sha };
      return { body: { ref: `refs/heads/${name}`, object: { sha: body.sha } } };
    }],
    ['PATCH', new RegExp(`^${repoPath}/pulls/(\\d+)$`), ({ body }, [, number]) => {
      const pull = state.pulls.find((p) => p.number === Number(number));
      if (!pull) return { status: 404, body: { message: 'Not Found' } };
      Object.assign(pull, body);
      return { body: pullJson(pull) };
    }],
  ];

  const server = createServer(async (request, response) => {
    let raw = '';
    for await (const chunk of request) raw += chunk;
    const url = new URL(request.url, 'http://localhost');
    const entry = {
      method: request.method,
      path: url.pathname,
      query: Object.fromEntries(url.searchParams),
      headers: request.headers,
      body: raw ? JSON.parse(raw) : undefined,
    };
    requests.push(entry);

    let result = { status: 404, body: { message: 'Not Found' } };
    if (request.headers.authorization !== `Bearer ${TOKEN}`) {
      result = { status: 401, body: { message: 'Bad credentials' } };
    } else if (failures[`${request.method} ${url.pathname}`]) {
      result = failures[`${request.method} ${url.pathname}`];
    } else {
      for (const [method, pattern, handler] of routes) {
        if (method !== request.method) continue;
        const match = typeof pattern === 'string'
          ? (pattern === url.pathname ? [] : null)
          : url.pathname.match(pattern);
        if (match) {
          result = handler(entry, match);
          break;
        }
      }
    }
    response.writeHead(result.status || 200, { 'Content-Type': 'application/json' });
    response.end(JSON.stringify(result.body));
  });

  function fileAt(commitSha, path) {
    const commit = state.commits[commitSha];
    const entry = state.trees[commit?.tree]?.tree.find((e) => e.path === path);
    return entry ? entry.content : undefined;
  }

  function fileOnBranch(name, path) {
    return fileAt(state.branches[name]?.sha, path);
  }

  return { server, requests, state, fileOnBranch };
}

async function runScript(t, { pin, env = {}, args = [], ...fixture }) {
  const cwd = mkdtempSync(join(tmpdir(), 'tck-pin-'));
  mkdirSync(join(cwd, '.github'));
  writeFileSync(join(cwd, '.github', 'tck-ref'), `${pin}\n`);

  const github = fakeGitHub(fixture);
  github.server.listen(0, '127.0.0.1');
  await once(github.server, 'listening');

  const child = spawn(process.execPath, [script, ...args], {
    cwd,
    env: {
      ...process.env,
      GITHUB_API_URL: `http://127.0.0.1:${github.server.address().port}`,
      GITHUB_REPOSITORY: REPO,
      GH_TOKEN: TOKEN,
      TOKEN_SOURCE: 'app',
      ...env,
    },
    stdio: ['ignore', 'pipe', 'pipe'],
  });
  t.after(() => {
    child.kill();
    github.server.closeAllConnections();
    github.server.close();
    rmSync(cwd, { recursive: true, force: true });
  });
  let stdout = '';
  let stderr = '';
  child.stdout.on('data', (chunk) => { stdout += chunk; });
  child.stderr.on('data', (chunk) => { stderr += chunk; });
  const [code] = await once(child, 'close');
  const writes = github.requests.filter((r) => r.method !== 'GET');
  return { code, stdout, stderr, requests: github.requests, writes, github };
}

const history = [
  { sha: sha('a'), message: 'Initial' },
  { sha: sha('b'), message: 'Add tests' },
  { sha: sha('c'), message: 'Check the bridge setup\n\nLonger description.' },
  { sha: sha('d'), message: 'Relax a threshold' },
];

// An open bot PR whose branch pins `pin`, made by an earlier run.
function openBotPull({ pin }) {
  return {
    branches: { 'bot/tck-pin': { sha: 'earlier-bot-commit' } },
    commits: { 'earlier-bot-commit': { tree: 'earlier-bot-tree', parents: [sha('1')] } },
    trees: { 'earlier-bot-tree': {
      base_tree: 'main-tree',
      tree: [{ path: '.github/tck-ref', mode: '100644', type: 'blob', content: `${pin}\n` }],
    } },
    pulls: [{
      number: 7, state: 'open', head: 'bot/tck-pin', base: 'main',
      title: `Update the TCK pin to ${pin.slice(0, 7)}`, body: 'Earlier body',
    }],
  };
}

test('TCK pin update', { concurrency: true }, async (t) => {
  await Promise.all([
    t.test('does nothing when the pin is TCK main', async (t) => {
      const result = await runScript(t, {
        pin: sha('b'),
        tckHistory: [{ sha: sha('a'), message: 'Initial' }, { sha: sha('b'), message: 'Add tests' }],
      });
      assert.equal(result.code, 0, result.stderr);
      assert.match(result.stdout, /pin is current/i);
      assert.deepEqual(result.writes, []);
    }),
    t.test('opens a PR that moves the pin to TCK main and lists the new commits', async (t) => {
      const result = await runScript(t, { pin: sha('b'), tckHistory: history });
      assert.equal(result.code, 0, result.stderr);
      const { state, fileOnBranch } = result.github;

      assert.equal(fileOnBranch('bot/tck-pin', '.github/tck-ref'), `${sha('d')}\n`);
      const commit = state.commits[state.branches['bot/tck-pin'].sha];
      assert.deepEqual(commit.parents, [state.main.sha]);
      assert.equal(state.trees[commit.tree].base_tree, state.main.tree);

      assert.equal(state.pulls.length, 1);
      const [pull] = state.pulls;
      assert.equal(pull.head, 'bot/tck-pin');
      assert.equal(pull.base, 'main');
      assert.match(pull.title, /\bddddddd\b/);
      const listed = listedCommits(pull.body);
      assert.equal(listed.length, 2);
      assert.ok(listed[0].includes(tckCommitUrl(sha('c'))) && listed[0].includes('Check the bridge setup'));
      assert.ok(!listed[0].includes('Longer description'));
      assert.ok(listed[1].includes(tckCommitUrl(sha('d'))) && listed[1].includes('Relax a threshold'));
      assert.ok(pull.body.includes(`https://github.com/${TCK}/compare/${sha('b')}...${sha('d')}`));
      assert.match(result.stdout, new RegExp(`https://github.com/${REPO}/pull/100`));
    }),
    t.test('replaces the change of an open bot PR instead of opening another', async (t) => {
      const repo = { ...openBotPull({ pin: sha('c') }), main: { sha: sha('2'), tree: 'newer-main-tree' } };
      const result = await runScript(t, { pin: sha('b'), tckHistory: history, repo });
      assert.equal(result.code, 0, result.stderr);
      const { state, fileOnBranch } = result.github;

      assert.equal(fileOnBranch('bot/tck-pin', '.github/tck-ref'), `${sha('d')}\n`);
      const commit = state.commits[state.branches['bot/tck-pin'].sha];
      assert.deepEqual(commit.parents, [sha('2')]);
      assert.equal(state.trees[commit.tree].base_tree, 'newer-main-tree');
      assert.equal(state.pulls.length, 1);
      const [pull] = state.pulls;
      assert.equal(pull.number, 7);
      assert.match(pull.title, /\bddddddd\b/);
      const listed = listedCommits(pull.body);
      assert.equal(listed.length, 2);
      assert.ok(listed[0].includes(tckCommitUrl(sha('c'))));
      assert.ok(listed[1].includes(tckCommitUrl(sha('d'))));
      assert.match(result.stdout, new RegExp(`https://github.com/${REPO}/pull/7`));
    }),
    t.test('reuses the branch of a closed bot PR for a new PR', async (t) => {
      const repo = openBotPull({ pin: sha('c') });
      repo.pulls[0].state = 'closed';
      const result = await runScript(t, { pin: sha('c'), tckHistory: history, repo });
      assert.equal(result.code, 0, result.stderr);
      const { state, fileOnBranch } = result.github;

      assert.equal(fileOnBranch('bot/tck-pin', '.github/tck-ref'), `${sha('d')}\n`);
      const open = state.pulls.filter((p) => p.state === 'open');
      assert.equal(open.length, 1);
      assert.notEqual(open[0].number, 7);
      assert.equal(listedCommits(open[0].body).length, 1);
    }),
    t.test('does not push again when an open bot PR already pins TCK main', async (t) => {
      const result = await runScript(t, {
        pin: sha('b'), tckHistory: history, repo: openBotPull({ pin: sha('d') }),
      });
      assert.equal(result.code, 0, result.stderr);
      const { state } = result.github;
      assert.equal(state.branches['bot/tck-pin'].sha, 'earlier-bot-commit');
      assert.deepEqual(result.writes.filter((w) => w.path.includes('/git/')), []);
      assert.equal(state.pulls.length, 1);
      assert.match(result.stdout, new RegExp(`https://github.com/${REPO}/pull/7`));
    }),
    t.test('explains how to start CI when the workflow token opens the PR', async (t) => {
      const [workflow, app] = await Promise.all(['workflow', 'app'].map((source) => runScript(t, {
        pin: sha('b'), tckHistory: history, env: { TOKEN_SOURCE: source },
      })));
      assert.equal(workflow.code, 0, workflow.stderr);
      assert.equal(app.code, 0, app.stderr);
      const [withNote] = workflow.github.state.pulls;
      const [withoutNote] = app.github.state.pulls;
      assert.match(withNote.body, /GITHUB_TOKEN/);
      assert.match(withNote.body, /CI does not start/);
      assert.match(withNote.body, /close this PR and reopen it/i);
      assert.match(withNote.body, /SDK_SYNC_APP_ID/);
      assert.doesNotMatch(withoutNote.body, /CI does not start/);
    }),
    t.test('shows commit subjects as code, so TCK references and mentions stay inert', async (t) => {
      const result = await runScript(t, {
        pin: sha('a'),
        tckHistory: [
          { sha: sha('a'), message: 'Initial' },
          { sha: sha('b'), message: 'Merge pull request #12 from @alice/fix' },
          { sha: sha('c'), message: 'Pass `threshold` through' },
        ],
      });
      assert.equal(result.code, 0, result.stderr);
      const listed = listedCommits(result.github.state.pulls[0].body);
      assert.ok(listed[0].endsWith(') `Merge pull request #12 from @alice/fix`'), listed[0]);
      assert.ok(listed[1].endsWith(') ``Pass `threshold` through``'), listed[1]);
    }),
    t.test('says which commits it leaves out when GitHub shortens the list', async (t) => {
      const result = await runScript(t, { pin: sha('a'), tckHistory: history, compareLimit: 2 });
      assert.equal(result.code, 0, result.stderr);
      const { body } = result.github.state.pulls[0];
      const listed = listedCommits(body);
      assert.equal(listed.length, 2);
      assert.ok(listed[0].includes(tckCommitUrl(sha('c'))));
      assert.match(body, /TCK commits \(3\)/);
      assert.match(body, /The oldest commit is not listed here/);
    }),
    t.test('leaves an open bot PR alone when someone else pushed to its branch', async (t) => {
      const repo = openBotPull({ pin: sha('c') });
      repo.branches['bot/tck-pin'].sha = 'human-fix';
      repo.commits['human-fix'] = { tree: 'earlier-bot-tree', parents: ['earlier-bot-commit'] };
      const result = await runScript(t, { pin: sha('b'), tckHistory: history, repo });
      assert.equal(result.code, 0, result.stderr);
      assert.deepEqual(result.writes, []);
      assert.equal(result.github.state.branches['bot/tck-pin'].sha, 'human-fix');
      assert.match(result.stdout, /::warning::/);
      assert.match(result.stdout, /bot\/tck-pin has 1 commit that the bot did not make/);
    }),
    t.test('prints what it would do on a dry run, and writes nothing', async (t) => {
      const [fresh, update] = await Promise.all([undefined, openBotPull({ pin: sha('c') })].map((repo) => (
        runScript(t, { pin: sha('b'), tckHistory: history, repo, env: { TOKEN_SOURCE: 'workflow' }, args: ['--dry-run'] })
      )));
      for (const result of [fresh, update]) {
        assert.equal(result.code, 0, result.stderr);
        assert.deepEqual(result.writes, []);
        assert.ok(result.stdout.includes('Update the TCK pin to ddddddd'));
        assert.ok(result.stdout.includes(tckCommitUrl(sha('c'))));
        assert.ok(result.stdout.includes(tckCommitUrl(sha('d'))));
        assert.match(result.stdout, /CI does not start/);
      }
      assert.match(fresh.stdout, /Would create bot\/tck-pin/);
      assert.match(fresh.stdout, /Would open a PR/);
      assert.match(update.stdout, /Would force-push bot\/tck-pin/);
      assert.match(update.stdout, new RegExp(`Would update https://github.com/${REPO}/pull/7`));
    }),
    t.test('fails when TCK main does not descend from the pin', async (t) => {
      const result = await runScript(t, { pin: sha('d'), tckHistory: history, tckMain: sha('c') });
      assert.equal(result.code, 1);
      assert.match(result.stderr, new RegExp(`main \\(${sha('c')}\\) does not descend from the pin \\(${sha('d')}\\): behind`));
      assert.deepEqual(result.writes, []);
    }),
    ...[
      ['a malformed pin', { pin: 'main' }, /\.github\/tck-ref must hold one full commit SHA/],
      ['a missing token', { env: { GH_TOKEN: ' ' } }, /GH_TOKEN is required/],
      ['a missing repository', { env: { GITHUB_REPOSITORY: '' } }, /GITHUB_REPOSITORY is required/],
    ].map(([name, options, message]) => t.test(`stops before any request with ${name}`, async (t) => {
      const result = await runScript(t, { pin: sha('b'), tckHistory: history, ...options });
      assert.equal(result.code, 1);
      assert.match(result.stderr, message);
      assert.equal(result.requests.length, 0);
    })),
    t.test('reports the reason that GitHub gives for a failed call, without the token', async (t) => {
      const result = await runScript(t, {
        pin: sha('b'),
        tckHistory: history,
        failures: { [`POST /repos/${REPO}/pulls`]: { status: 403, body: {
          message: `GitHub Actions is not permitted to create or approve pull requests (${TOKEN}).`,
        } } },
      });
      assert.equal(result.code, 1);
      assert.match(result.stderr, new RegExp(`POST /repos/${REPO}/pulls failed: HTTP 403`));
      assert.match(result.stderr, /not permitted to create or approve pull requests \(\[REDACTED\]\)/);
      assert.doesNotMatch(result.stderr + result.stdout, new RegExp(TOKEN));
    }),
  ]);
});
