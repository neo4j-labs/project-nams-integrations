const assert = require('node:assert/strict');
const { execFile, execFileSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const { chmodSync, existsSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } = require('node:fs');
const { createServer } = require('node:http');
const { tmpdir } = require('node:os');
const { delimiter, dirname, join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'publish.sh');
const VERSION = '1.2.3';

function write(path, content) {
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, content);
}

// A directory with a `bin` that comes first on PATH. Each stub logs its
// arguments, one JSON array per call, and then runs `body`.
function workspace(stubs = {}) {
  const dir = realpathSync(mkdtempSync(join(tmpdir(), 'publish-')));
  mkdirSync(join(dir, 'bin'));
  mkdirSync(join(dir, 'tmp'));
  for (const [name, body] of Object.entries(stubs)) {
    const path = join(dir, 'bin', name);
    writeFileSync(path, `#!${process.execPath}
const args = process.argv.slice(2);
require('node:fs').appendFileSync(${JSON.stringify(join(dir, 'calls.log'))}, JSON.stringify([${JSON.stringify(name)}, ...args]) + '\\n');
${body}`);
    chmodSync(path, 0o755);
  }
  const calls = (name) => (existsSync(join(dir, 'calls.log')) ? readFileSync(join(dir, 'calls.log'), 'utf8') : '')
    .split('\n').filter(Boolean).map((line) => JSON.parse(line)).filter(([called]) => called === name).map((call) => call.slice(1));
  const run = (args, env = {}) => new Promise((resolve) => {
    execFile(script, args, {
      cwd: dir,
      env: {
        PATH: `${join(dir, 'bin')}${delimiter}${process.env.PATH}`,
        HOME: dir,
        RUNNER_TEMP: join(dir, 'tmp'),
        GITHUB_EVENT_NAME: 'push',
        VERSION,
        ...env,
      },
    }, (error, stdout, stderr) => resolve({ status: error ? error.code : 0, stdout, stderr, output: stdout + stderr }));
  });
  return { dir, calls, run };
}

function npmTarballs(dir) {
  for (const name of ['nams', 'nams-ai-provider']) {
    write(join(dir, name, 'package', 'package.json'), JSON.stringify({ name: `@neo4j-labs/${name}`, version: VERSION }));
    mkdirSync(join(dir, 'npm'), { recursive: true });
    execFileSync('tar', ['-czf', join(dir, 'npm', `neo4j-labs-${name}-${VERSION}.tgz`), '-C', join(dir, name), 'package']);
  }
}

// An npm registry that has no package. It records the method of each request.
async function emptyRegistry(t) {
  const methods = [];
  const server = createServer((request, response) => {
    methods.push(request.method);
    response.writeHead(404, { 'Content-Type': 'application/json' });
    response.end('{"error":"Not found"}');
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  t.after(() => server.close());
  return { methods, url: `http://127.0.0.1:${server.address().port}/` };
}

test('npm itself reads the downloaded tarballs in a dry run, and uploads nothing', async (t) => {
  const { dir, calls, run } = workspace({ git: 'process.exit(128);' });
  npmTarballs(dir);
  const registry = await emptyRegistry(t);
  const result = await run(['npm', '--dry-run'], { npm_config_registry: registry.url });
  assert.equal(result.status, 0, result.output);
  assert.deepEqual(calls('git'), [], 'npm read a tarball path as a git repository');
  assert.match(result.stdout, /\+ @neo4j-labs\/nams@1\.2\.3\n[\s\S]*\+ @neo4j-labs\/nams-ai-provider@1\.2\.3\n/);
  assert.deepEqual(registry.methods.filter((method) => method !== 'GET'), []);
});

// A stub npm: `npm view` finds the versions in PUBLISHED.
const NPM = `
if (args[0] === '--version') console.log(process.env.NPM_VERSION ?? '11.21.3');
if (args[0] === 'view') process.exit((process.env.PUBLISHED ?? '').split(' ').includes(args[1]) ? 0 : 1);
`;
const npmPublishes = (calls) => calls('npm').filter(([command]) => command === 'publish');

test('a release publishes the SDK before the provider, with the commands of the dry run', async () => {
  const release = workspace({ npm: NPM });
  assert.equal((await release.run(['npm'])).status, 0);
  assert.deepEqual(npmPublishes(release.calls), ['nams', 'nams-ai-provider'].map((name) => [
    'publish', `./npm/neo4j-labs-${name}-1.2.3.tgz`, '--access', 'public', '--provenance',
  ]));

  const rehearsal = workspace({ npm: NPM });
  assert.equal((await rehearsal.run(['npm', '--dry-run'])).status, 0);
  assert.deepEqual(npmPublishes(rehearsal.calls), npmPublishes(release.calls).map((call) => [...call, '--dry-run']));
});

test('a release skips a package that npm has, and a rehearsal refuses its version', async () => {
  const env = { PUBLISHED: '@neo4j-labs/nams@1.2.3' };
  const release = workspace({ npm: NPM });
  const released = await release.run(['npm'], env);
  assert.equal(released.status, 0, released.output);
  assert.match(released.stdout, /@neo4j-labs\/nams 1\.2\.3 is already published/);
  assert.deepEqual(npmPublishes(release.calls).map(([, path]) => path), ['./npm/neo4j-labs-nams-ai-provider-1.2.3.tgz']);

  const rehearsal = workspace({ npm: NPM });
  const rehearsed = await rehearsal.run(['npm', '--dry-run'], { ...env, GITHUB_EVENT_NAME: 'workflow_dispatch' });
  assert.equal(rehearsed.status, 1);
  assert.match(rehearsed.stdout, /::error::@neo4j-labs\/nams 1\.2\.3 is already published/);
});

test('npm below 11.5.1 is refused, because it has no trusted publishing', async () => {
  const { calls, run } = workspace({ npm: NPM });
  const result = await run(['npm'], { NPM_VERSION: '11.5.0' });
  assert.equal(result.status, 1);
  assert.match(result.stdout, /::error::npm 11\.5\.0 .* 11\.5\.1/);
  assert.deepEqual(npmPublishes(calls), []);
});

test('an unknown target or option publishes nothing', async () => {
  for (const args of [[], ['pypi'], ['npm', '--dryrun'], ['npm', '--dry-run', 'nuget']]) {
    const { calls, run } = workspace({ npm: NPM });
    const result = await run(args);
    assert.equal(result.status, 2, `${args}: ${result.output}`);
    assert.match(result.stderr, /usage: publish\.sh/);
    assert.deepEqual(calls('npm'), []);
  }
});

test('a release pushes the NuGet package to nuget.org, and a dry run to a folder', async () => {
  const release = workspace({ dotnet: '' });
  assert.equal((await release.run(['nuget'], { NUGET_API_KEY: 'key' })).status, 0);
  const [pushed] = release.calls('dotnet');
  assert.deepEqual(pushed, ['nuget', 'push', './nuget/*.nupkg', '--api-key', 'key',
    '--source', 'https://api.nuget.org/v3/index.json', '--skip-duplicate']);

  const rehearsal = workspace({ dotnet: '' });
  assert.equal((await rehearsal.run(['nuget', '--dry-run'])).status, 0);
  const [rehearsed] = rehearsal.calls('dotnet');
  const feed = rehearsed[rehearsed.indexOf('--source') + 1];
  assert.ok(existsSync(feed), `${feed} is not a folder`);
  const other = (call) => call.filter((_, index) => !['--api-key', '--source'].includes(call[index - 1]));
  assert.deepEqual(other(rehearsed), other(pushed));
});

const DEPLOY = ['-B', '-ntp', '-Prelease', '-pl', 'neo4j-nams', 'jreleaser:deploy'];
// A stub mvn that writes the JReleaser settings that it was given.
const MVN = `
const settings = Object.fromEntries(Object.entries(process.env).filter(([name]) => name.startsWith('JRELEASER_')));
require('node:fs').writeFileSync(process.env.HOME + '/jreleaser.json', JSON.stringify({ cwd: process.cwd(), ...settings }));
`;
const onCentral = (version) => `process.exit(args.at(-1).includes('/${version}/') ? 0 : 22);`;

test('a Maven dry run signs with a throwaway key and has no Central login', async () => {
  const settings = {
    JRELEASER_GPG_PUBLIC_KEY: 'public',
    JRELEASER_GPG_SECRET_KEY: 'secret',
    JRELEASER_GPG_PASSPHRASE: 'passphrase',
    JRELEASER_MAVENCENTRAL_USERNAME: 'user',
    JRELEASER_MAVENCENTRAL_PASSWORD: 'password',
  };
  const given = ({ dir }) => JSON.parse(readFileSync(join(dir, 'jreleaser.json'), 'utf8'));
  const release = workspace({ mvn: MVN, curl: onCentral('none') });
  mkdirSync(join(release.dir, 'sdks', 'java'), { recursive: true });
  const released = await release.run(['maven'], settings);
  assert.equal(released.status, 0, released.output);
  assert.deepEqual(release.calls('mvn'), [DEPLOY]);
  assert.deepEqual(given(release), { cwd: join(release.dir, 'sdks', 'java'), ...settings });

  const rehearsal = workspace({ mvn: MVN, curl: onCentral('none') });
  mkdirSync(join(rehearsal.dir, 'sdks', 'java'), { recursive: true });
  const rehearsed = await rehearsal.run(['maven', '--dry-run'], settings);
  assert.equal(rehearsed.status, 0, rehearsed.output);
  assert.deepEqual(rehearsal.calls('mvn'), [[...DEPLOY, '-Djreleaser.dry.run=true']]);
  const throwaway = given(rehearsal);
  assert.match(throwaway.JRELEASER_GPG_SECRET_KEY, /^-----BEGIN PGP PRIVATE KEY BLOCK-----/);
  assert.match(throwaway.JRELEASER_GPG_PUBLIC_KEY, /^-----BEGIN PGP PUBLIC KEY BLOCK-----/);
  for (const [name, value] of Object.entries(settings)) assert.notEqual(throwaway[name], value, name);
});

test('a release skips a version that Maven Central has, and a rehearsal refuses it', async () => {
  const release = workspace({ mvn: MVN, curl: onCentral(VERSION) });
  const released = await release.run(['maven']);
  assert.equal(released.status, 0, released.output);
  assert.deepEqual(release.calls('mvn'), []);

  const rehearsal = workspace({ mvn: MVN, curl: onCentral(VERSION) });
  const rehearsed = await rehearsal.run(['maven', '--dry-run'], { GITHUB_EVENT_NAME: 'workflow_dispatch' });
  assert.equal(rehearsed.status, 1);
  assert.match(rehearsed.stdout, /::error::com\.neo4jlabs:neo4j-nams 1\.2\.3 is already published/);
});

// A checkout with one commit, whose origin is a bare repository beside it.
function goCheckout() {
  const { dir, calls, run } = workspace({ go: '' });
  const origin = join(dir, 'origin.git');
  const git = (...args) => execFileSync('git', ['-c', 'user.name=t', '-c', 'user.email=t@example.invalid', ...args],
    { cwd: dir, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim();
  git('init', '--quiet', '--bare', origin);
  git('init', '--quiet');
  git('remote', 'add', 'origin', origin);
  git('commit', '--quiet', '--allow-empty', '-m', 'one');
  const env = { GITHUB_SHA: git('rev-parse', 'HEAD'), GO_MODULE: 'example.invalid/sdks/go' };
  const tag = () => git('ls-remote', origin, `refs/tags/sdks/go/v${VERSION}`).split('\t')[0];
  return { calls, env, git, origin, tag, run: (args, more) => run(args, { ...env, ...more }) };
}

test('a release tags the Go module and asks the module proxy for it', async () => {
  const { calls, env, run, tag } = goCheckout();
  const released = await run(['go']);
  assert.equal(released.status, 0, released.output);
  assert.equal(tag(), env.GITHUB_SHA);
  assert.deepEqual(calls('go'), [['list', '-m', 'example.invalid/sdks/go@v1.2.3']]);

  const again = await run(['go']);
  assert.equal(again.status, 0, again.output);
  assert.match(again.stdout, /sdks\/go\/v1\.2\.3 is already published/);
});

test('a dry run of the Go tag asks the remote for the push, and pushes nothing', async () => {
  const { git, origin, run, tag } = goCheckout();
  const allowed = await run(['go', '--dry-run']);
  assert.equal(allowed.status, 0, allowed.output);
  assert.match(allowed.output, /\[new tag\].*sdks\/go\/v1\.2\.3/);
  assert.equal(tag(), '');

  git('remote', 'set-url', '--push', 'origin', `${origin}-refused`);
  assert.notEqual((await run(['go', '--dry-run'])).status, 0);
});

test('a Go tag that points to another commit fails the release', async () => {
  const { env, git, run, tag } = goCheckout();
  git('push', '--quiet', 'origin', `HEAD:refs/tags/sdks/go/v${VERSION}`);
  git('commit', '--quiet', '--allow-empty', '-m', 'two');
  const result = await run(['go'], { GITHUB_SHA: git('rev-parse', 'HEAD') });
  assert.equal(result.status, 1);
  assert.match(result.stdout, new RegExp(`::error::sdks/go/v1\\.2\\.3 already points to ${env.GITHUB_SHA}`));
  assert.equal(tag(), env.GITHUB_SHA);
});

const JARS = ['.jar', '-sources.jar', '-javadoc.jar', '.pom'].map((suffix) => `neo4j-nams-${VERSION}${suffix}`);
const ASSETS = [...JARS, `neo4j.nams_${VERSION}.tar.gz`, 'SHA256SUMS'].sort();
// A stub gh that keeps the files and the notes that it was given. `gh release
// view` finds the release named by RELEASED.
const GH = `
const { basename } = require('node:path');
const { readFileSync, writeFileSync } = require('node:fs');
if (args[1] === 'view') process.exit(args[2] === process.env.RELEASED ? 0 : 1);
const files = Object.fromEntries(args.filter((arg) => /\\.(jar|pom|gz)$|SHA256SUMS$/.test(arg))
  .map((path) => [basename(path), readFileSync(path, 'utf8')]));
const notes = args.includes('--notes-file') ? readFileSync(args[args.indexOf('--notes-file') + 1], 'utf8') : undefined;
writeFileSync(process.env.HOME + '/release.json', JSON.stringify({ files, notes }));
`;

// A checkout with the downloaded R and Java artifacts, two commits and the
// release before on the first one.
function releaseCheckout() {
  const { dir, calls, run } = workspace({ gh: GH, node: "console.log('The notes of ' + args.slice(1).join(' '));" });
  const staged = join(dir, 'sdks/java/neo4j-nams/target/staging-deploy/com/neo4jlabs/neo4j-nams', VERSION);
  for (const name of [...JARS, ...JARS.map((jar) => `${jar}.md5`)]) write(join(staged, name), `content of ${name}`);
  write(join(dir, 'r', `neo4j.nams_${VERSION}.tar.gz`), 'content of the R package');
  const git = (...args) => execFileSync('git', ['-c', 'user.name=t', '-c', 'user.email=t@example.invalid', ...args], { cwd: dir, encoding: 'utf8' }).trim();
  git('init', '--quiet');
  git('commit', '--quiet', '--allow-empty', '-m', 'one');
  git('tag', 'v1.2.2');
  git('commit', '--quiet', '--allow-empty', '-m', 'two');
  const env = { GITHUB_SHA: git('rev-parse', 'HEAD') };
  return {
    dir,
    calls,
    created: () => calls('gh').filter(([, command]) => command !== 'view'),
    given: () => JSON.parse(readFileSync(join(dir, 'release.json'), 'utf8')),
    run: (args, more) => run(args, { ...env, ...more }),
  };
}

test('the GitHub Release carries the R package, the jars, the POM and their checksums', async () => {
  const { created, given, run } = releaseCheckout();
  const result = await run(['github-release']);
  assert.equal(result.status, 0, result.output);
  const { files, notes } = given();
  assert.deepEqual(Object.keys(files).sort(), ASSETS);
  const sums = Object.fromEntries(files.SHA256SUMS.trim().split('\n').map((line) => line.split('  ').reverse()));
  assert.deepEqual(sums, Object.fromEntries(Object.entries(files).filter(([name]) => name !== 'SHA256SUMS')
    .map(([name, content]) => [name, createHash('sha256').update(content).digest('hex')])));
  assert.equal(notes, 'The notes of v1.2.3\n');
  const [[release, create, tag, ...options]] = created();
  assert.deepEqual([release, create, tag], ['release', 'create', 'v1.2.3']);
  assert.ok(options.includes('--verify-tag'));
  assert.equal(options[options.indexOf('--notes-start-tag') + 1], 'v1.2.2');
});

test('a dry run of the GitHub Release shows its notes and command, and creates nothing', async () => {
  const { calls, created, run } = releaseCheckout();
  const result = await run(['github-release', '--dry-run'], { GITHUB_EVENT_NAME: 'workflow_dispatch', WITHOUT_NUGET: 'true' });
  assert.equal(result.status, 0, result.output);
  assert.deepEqual(created(), []);
  assert.match(result.stdout, /The notes of v1\.2\.3 --without-nuget/);
  assert.match(result.stdout, /^gh release create v1\.2\.3 .*--verify-tag/m);
  for (const name of ASSETS) assert.ok(result.stdout.includes(name), `${name} is not in the output`);
  assert.equal(calls('node').length, 1);
});

test('a GitHub Release that exists gets the files again', async () => {
  const { created, given, run } = releaseCheckout();
  const result = await run(['github-release'], { RELEASED: 'v1.2.3' });
  assert.equal(result.status, 0, result.output);
  assert.deepEqual(created().map(([, command, tag, ...rest]) => [command, tag, rest.at(-1)]), [['upload', 'v1.2.3', '--clobber']]);
  assert.deepEqual(Object.keys(given().files).sort(), ASSETS);
});

test('a missing artifact fails the GitHub Release, also in a dry run', async () => {
  const { created, dir, run } = releaseCheckout();
  rmSync(join(dir, 'r'), { recursive: true });
  assert.notEqual((await run(['github-release', '--dry-run'])).status, 0);
  assert.notEqual((await run(['github-release'])).status, 0);
  assert.deepEqual(created(), []);
});
