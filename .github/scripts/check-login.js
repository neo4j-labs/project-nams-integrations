// Checks that a registry accepts the login of a release, and publishes nothing:
//
//   check-login.js npm <version> <package>...
//   check-login.js pypi <version> <project>
//   check-login.js central <version> <group> <artifact>
//
// It never prints a token, nor the ID token that it exchanges for one.
const { parseArgs } = require('node:util');

const REGISTRIES = {
  npm: { url: 'https://registry.npmjs.org', check: checkNpm },
  pypi: { url: 'https://pypi.org', check: checkPypi },
  central: { url: 'https://central.sonatype.com', check: checkCentral },
};

let failed = false;
function fail(message) {
  failed = true;
  console.log(`::error::${message}`);
}
const warn = (message) => console.log(`::warning::${message}`);

async function request(url, { token, ...options } = {}) {
  const response = await fetch(url, {
    ...options,
    headers: { Accept: 'application/json', ...options.headers, ...(token && { Authorization: `Bearer ${token}` }) },
    redirect: 'error',
    signal: AbortSignal.timeout(30_000),
  });
  const body = await response.json().catch(() => ({}));
  return { ok: response.ok, status: response.status, body };
}

// What a registry says of a request that it refused.
function reason({ status, body }) {
  const text = body.errors?.map(({ code, description }) => `${code}: ${description}`).join('; ')
    ?? body.message ?? body.error?.message ?? body.error;
  return `HTTP ${status}${text ? ` ${text}` : ''}`;
}

async function idToken(audience) {
  const { ACTIONS_ID_TOKEN_REQUEST_URL: url, ACTIONS_ID_TOKEN_REQUEST_TOKEN: token } = process.env;
  if (!url || !token) throw new Error('The job has no ID token: it needs the permission id-token: write.');
  const issuer = new URL(url);
  issuer.searchParams.set('audience', audience);
  const response = await request(issuer, { token });
  if (!response.ok || !response.body.value) throw new Error(`GitHub issued no ID token: ${reason(response)}`);
  return response.body.value;
}

// npm publishes a package with its trusted publisher, or else with NPM_TOKEN.
async function checkNpm(registry, version, ...packages) {
  const path = (name) => name.replaceAll('/', '%2f');
  const needToken = [];
  for (const name of packages) {
    if ((await request(`${registry}/${path(name)}/${version}`)).ok) {
      console.log(`npm has ${name} ${version}, so it needs no login.`);
      continue;
    }
    const exchange = await request(`${registry}/-/npm/v1/oidc/token/exchange/package/${path(name)}`, {
      method: 'POST',
      token: await idToken(`npm:${new URL(registry).hostname}`),
    });
    if (exchange.ok && exchange.body.token) {
      console.log(`npm accepts this workflow as a trusted publisher of ${name}.`);
      continue;
    }
    console.log(`npm does not accept this workflow as a trusted publisher of ${name}: ${reason(exchange)}. It needs NPM_TOKEN.`);
    needToken.push(name);
  }
  if (needToken.length === 0) return;

  const token = process.env.NPM_TOKEN;
  if (!token) {
    fail(`npm has no trusted publisher for ${needToken.join(' and ')}, and NPM_TOKEN is not set.`);
    return;
  }
  const whoami = await request(`${registry}/-/whoami`, { token });
  if (!whoami.ok) {
    fail(`npm refuses NPM_TOKEN: ${reason(whoami)}.`);
    return;
  }
  const { username } = whoami.body;
  console.log(`NPM_TOKEN is a token of the npm account ${username}.`);
  for (const name of needToken) {
    if ((await request(`${registry}/${path(name)}`)).status === 404) {
      warn(`${name} is not on npm yet. Nothing shows whether NPM_TOKEN may create it.`);
      continue;
    }
    const collaborators = await request(`${registry}/-/package/${path(name)}/collaborators`, { token });
    if (collaborators.body[username] === 'write') console.log(`The npm account ${username} may write ${name}.`);
    else fail(`The npm account ${username} may not write ${name}: ${collaborators.ok ? 'it is no maintainer' : reason(collaborators)}.`);
  }
  warn('npm shows what the account of NPM_TOKEN may do, not what the token may do. '
    + 'On npmjs.com, the token must have "Read and write (publish and stage)" on these packages and bypass 2FA.');
}

// The exchange creates a project that has only a pending publisher, with no
// release in it, and makes the publisher a normal one.
async function checkPypi(index, version, project) {
  const audience = await request(`${index}/_/oidc/audience`);
  if (!audience.ok) throw new Error(`PyPI names no audience for the ID token: ${reason(audience)}`);
  const exchange = await request(`${index}/_/oidc/mint-token`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ token: await idToken(audience.body.audience) }),
  });
  if (!exchange.ok || !exchange.body.token) {
    fail(`PyPI does not accept this workflow as a trusted publisher: ${reason(exchange)}.`);
    return;
  }
  console.log('PyPI accepts this workflow as a trusted publisher.');
  const simple = await request(`${index}/simple/${project}/`, { headers: { Accept: 'application/vnd.pypi.simple.v1+json' } });
  if (simple.status === 404) {
    warn(`PyPI has no project ${project}, so the trusted publisher is one of another project. Check its project name.`);
  }
}

async function checkCentral(portal, version, namespace, name) {
  const { MAVEN_CENTRAL_USERNAME: username, MAVEN_CENTRAL_PASSWORD: password } = process.env;
  if (!username || !password) {
    fail('MAVEN_CENTRAL_USERNAME and MAVEN_CENTRAL_PASSWORD are not both set.');
    return;
  }
  const published = await request(`${portal}/api/v1/publisher/published?${new URLSearchParams({ namespace, name, version })}`, {
    token: Buffer.from(`${username}:${password}`).toString('base64'),
  });
  if (published.ok) console.log(`The Central Portal accepts the login for ${namespace}:${name}.`);
  else fail(`The Central Portal refuses the login for ${namespace}:${name}: ${reason(published)}.`);
}

async function main() {
  const { values, positionals: [name, ...args] } = parseArgs({
    allowPositionals: true,
    options: { registry: { type: 'string' } },
  });
  const registry = REGISTRIES[name];
  if (!registry || args.length < 2) throw new Error('usage: check-login.js npm|pypi|central <version> <package>...');
  await registry.check(values.registry ?? registry.url, ...args);
  if (failed) process.exitCode = 1;
}

main().catch((error) => {
  fail(`${error.message}${error.cause ? `: ${error.cause.message}` : ''}`);
  process.exitCode = 1;
});
