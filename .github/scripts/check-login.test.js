const assert = require('node:assert/strict');
const { execFile } = require('node:child_process');
const { createServer } = require('node:http');
const { join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'check-login.js');
const SECRETS = {
  NPM_TOKEN: 'npm_secret',
  MAVEN_CENTRAL_USERNAME: 'central-user',
  MAVEN_CENTRAL_PASSWORD: 'central-password',
  ACTIONS_ID_TOKEN_REQUEST_TOKEN: 'request-secret',
};
const ISSUED = ['id-token-secret', 'npm-oidc-secret', 'pypi-secret'];
const CENTRAL_BEARER = `Bearer ${Buffer.from('central-user:central-password').toString('base64')}`;

// Runs the check against a registry whose answers are `routes`: a status and a
// JSON body by "METHOD /path". A route may be a function of the request, and
// its body. Whatever the registry answers, no secret may reach the output.
async function check(t, args, routes, env = {}) {
  const requests = [];
  const server = createServer(async (request, response) => {
    let body = '';
    for await (const chunk of request) body += chunk;
    const url = new URL(request.url, 'http://registry');
    const key = `${request.method} ${url.pathname}`;
    requests.push({ key, query: Object.fromEntries(url.searchParams), authorization: request.headers.authorization, body });
    const route = key === 'GET /id-token'
      ? [request.headers.authorization === 'Bearer request-secret' ? 200 : 401, { value: 'id-token-secret' }]
      : routes[key] ?? [404, { error: 'Not found' }];
    const [status, answer] = typeof route === 'function' ? route(requests.at(-1)) : route;
    response.writeHead(status, { 'Content-Type': 'application/json' });
    response.end(JSON.stringify(answer));
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  t.after(() => server.close());
  const url = `http://127.0.0.1:${server.address().port}`;
  const result = await new Promise((resolve) => {
    execFile(process.execPath, [script, ...args, '--registry', url], {
      env: { ...SECRETS, ACTIONS_ID_TOKEN_REQUEST_URL: `${url}/id-token?api-version=2.0`, ...env },
    }, (error, stdout, stderr) => resolve({ status: error ? error.code : 0, output: stdout + stderr }));
  });
  for (const secret of [...Object.values(SECRETS), ...ISSUED, CENTRAL_BEARER.slice(7)]) {
    assert.ok(!result.output.includes(secret), `the output has the secret ${secret}`);
  }
  return { ...result, requests, sent: (key) => requests.filter((request) => request.key === key) };
}

const NPM = ['npm', '1.2.3', '@neo4j-labs/nams', '@neo4j-labs/nams-ai-provider'];
const exchange = (name) => `POST /-/npm/v1/oidc/token/exchange/package/@neo4j-labs%2f${name}`;
const collaborators = (name) => `GET /-/package/@neo4j-labs%2f${name}/collaborators`;
const packument = (name) => `GET /@neo4j-labs%2f${name}`;
const whoami = (request) => (request.authorization === 'Bearer npm_secret' ? [200, { username: 'publisher' }] : [401, {}]);
const TOKEN_LOGIN = {
  'GET /-/whoami': whoami,
  [packument('nams')]: [200, {}],
  [packument('nams-ai-provider')]: [200, {}],
  [collaborators('nams')]: [200, { publisher: 'write' }],
  [collaborators('nams-ai-provider')]: [200, { publisher: 'write' }],
};

test('npm: a trusted publisher of each package needs no token', async (t) => {
  const accepted = (request) => (request.authorization === 'Bearer id-token-secret' ? [201, { token: 'npm-oidc-secret' }] : [401, {}]);
  const result = await check(t, NPM, { [exchange('nams')]: accepted, [exchange('nams-ai-provider')]: accepted }, { NPM_TOKEN: '' });
  assert.equal(result.status, 0, result.output);
  assert.match(result.output, /trusted publisher of @neo4j-labs\/nams\b/);
  assert.match(result.output, /trusted publisher of @neo4j-labs\/nams-ai-provider\b/);
  assert.equal(result.requests.find(({ key }) => key === 'GET /id-token').query.audience, 'npm:127.0.0.1');
});

test('npm: a package without a trusted publisher needs a token whose account may write it', async (t) => {
  const accepted = await check(t, NPM, TOKEN_LOGIN);
  assert.equal(accepted.status, 0, accepted.output);
  assert.match(accepted.output, /::warning::.*NPM_TOKEN/);

  for (const [name, routes, env, message] of [
    ['no token', TOKEN_LOGIN, { NPM_TOKEN: '' }, /::error::.*@neo4j-labs\/nams\b.*NPM_TOKEN is not set/],
    ['a refused token', { ...TOKEN_LOGIN, 'GET /-/whoami': [401, { error: 'Unauthorized' }] }, {}, /::error::npm refuses NPM_TOKEN: HTTP 401/],
    ['a read-only account', { ...TOKEN_LOGIN, [collaborators('nams-ai-provider')]: [200, { publisher: 'read' }] }, {},
      /::error::.*publisher.* may not write @neo4j-labs\/nams-ai-provider/],
    ['another account', { ...TOKEN_LOGIN, [collaborators('nams')]: [200, { someone: 'write' }] }, {},
      /::error::.*publisher.* may not write @neo4j-labs\/nams\b/],
  ]) {
    const refused = await check(t, NPM, routes, env);
    assert.equal(refused.status, 1, `${name}: ${refused.output}`);
    assert.match(refused.output, message, name);
  }
});

test('npm: the first version of a package warns that nothing shows whether the token may create it', async (t) => {
  const { [packument('nams')]: _, [collaborators('nams')]: __, ...routes } = TOKEN_LOGIN;
  const result = await check(t, NPM, { ...routes, [collaborators('nams')]: [403, { error: 'Forbidden' }] });
  assert.equal(result.status, 0, result.output);
  assert.match(result.output, /::warning::.*@neo4j-labs\/nams is not on npm yet/);
});

test('npm: a package that npm has at the version needs no login', async (t) => {
  const result = await check(t, NPM, {
    'GET /@neo4j-labs%2fnams/1.2.3': [200, {}],
    'GET /@neo4j-labs%2fnams-ai-provider/1.2.3': [200, {}],
  }, { NPM_TOKEN: '' });
  assert.equal(result.status, 0, result.output);
  assert.deepEqual(result.requests.filter(({ key }) => key.startsWith('POST')), []);
});

const PYPI = ['pypi', '1.2.3', 'neo4j-nams'];
const PYPI_LOGIN = {
  'GET /_/oidc/audience': [200, { audience: 'pypi' }],
  'POST /_/oidc/mint-token': ({ body }) => (JSON.parse(body).token === 'id-token-secret'
    ? [200, { success: true, token: 'pypi-secret' }] : [422, { message: 'Token request failed' }]),
  'GET /simple/neo4j-nams/': [200, { files: [] }],
};

test('pypi: the workflow must be a trusted publisher', async (t) => {
  const accepted = await check(t, PYPI, PYPI_LOGIN);
  assert.equal(accepted.status, 0, accepted.output);
  assert.doesNotMatch(accepted.output, /::warning::/);
  assert.equal(accepted.sent('GET /id-token')[0].query.audience, 'pypi');

  const refused = await check(t, PYPI, {
    ...PYPI_LOGIN,
    'POST /_/oidc/mint-token': [422, {
      message: 'Token request failed',
      errors: [{ code: 'invalid-publisher', description: 'valid token, but no corresponding publisher' }],
    }],
  });
  assert.equal(refused.status, 1);
  assert.match(refused.output, /::error::.*invalid-publisher: valid token, but no corresponding publisher/);

  const noPermission = await check(t, PYPI, PYPI_LOGIN, { ACTIONS_ID_TOKEN_REQUEST_URL: '' });
  assert.equal(noPermission.status, 1);
  assert.match(noPermission.output, /::error::.*id-token: write/);
});

test('pypi: a trusted publisher of another project gives a warning', async (t) => {
  const { 'GET /simple/neo4j-nams/': _, ...routes } = PYPI_LOGIN;
  const result = await check(t, PYPI, routes);
  assert.equal(result.status, 0, result.output);
  assert.match(result.output, /::warning::.*no project neo4j-nams/);
});

test('central: the Portal must accept the user token', async (t) => {
  const args = ['central', '1.2.3', 'com.neo4jlabs', 'neo4j-nams'];
  const published = 'GET /api/v1/publisher/published';
  const accepted = await check(t, args, {
    [published]: ({ authorization }) => (authorization === CENTRAL_BEARER ? [200, { published: false }] : [401, {}]),
  });
  assert.equal(accepted.status, 0, accepted.output);
  assert.deepEqual(accepted.sent(published)[0].query, { namespace: 'com.neo4jlabs', name: 'neo4j-nams', version: '1.2.3' });

  for (const [status, text] of [[401, 'Invalid auth'], [403, 'User does not have permission to check component status']]) {
    const refused = await check(t, args, { [published]: [status, { error: { message: text } }] });
    assert.equal(refused.status, 1);
    assert.match(refused.output, new RegExp(`::error::.*HTTP ${status} ${text}`));
  }

  const missing = await check(t, args, { [published]: [200, { published: false }] }, { MAVEN_CENTRAL_PASSWORD: '' });
  assert.equal(missing.status, 1);
  assert.match(missing.output, /::error::MAVEN_CENTRAL_USERNAME and MAVEN_CENTRAL_PASSWORD/);
});
