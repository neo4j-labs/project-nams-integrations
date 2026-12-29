const assert = require('node:assert/strict');
const { execFileSync, spawnSync } = require('node:child_process');
const { mkdtempSync, rmSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { after, test } = require('node:test');

const script = join(__dirname, 'check-signing-key.sh');
const PASSPHRASE = 'the passphrase';
const homes = [];
after(() => {
  for (const GNUPGHOME of homes) {
    execFileSync('gpgconf', ['--kill', 'all'], { env: { ...process.env, GNUPGHOME } });
    rmSync(GNUPGHOME, { recursive: true, force: true });
  }
});

function key({ created, expires = 'never' } = {}) {
  const GNUPGHOME = mkdtempSync(join(tmpdir(), 'gpg-'));
  homes.push(GNUPGHOME);
  const gpg = (...args) => execFileSync('gpg', ['--batch', '--quiet', '--armor', '--pinentry-mode', 'loopback', '--passphrase', PASSPHRASE,
    ...(created ? ['--faked-system-time', created] : []), ...args], { env: { ...process.env, GNUPGHOME }, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] });
  gpg('--quick-generate-key', 'Test <test@example.invalid>', 'ed25519', 'sign', expires);
  return { GPG_PUBLIC_KEY: gpg('--export'), GPG_PRIVATE_KEY: gpg('--export-secret-keys'), GPG_PASSPHRASE: PASSPHRASE };
}

function check(env) {
  const { status, stdout, stderr } = spawnSync(script, [], { env: { PATH: process.env.PATH, ...env }, encoding: 'utf8' });
  const output = stdout + stderr;
  for (const [name, value] of Object.entries(env)) {
    for (const line of value.split('\n').filter((text) => text.length > 8 && !text.startsWith('-----'))) {
      assert.ok(!output.includes(line), `the output has a line of ${name}`);
    }
  }
  return { status, output };
}

const good = key();

// JReleaser reads an armored key, or the bytes of a key in base64.
test('a key that signs with its passphrase passes, armored or in base64', () => {
  const armored = check(good);
  assert.equal(armored.status, 0, armored.output);
  const base64 = (text) => execFileSync('gpg', ['--batch', '--quiet', '--dearmor'], { input: text }).toString('base64');
  const encoded = check({ ...good, GPG_PUBLIC_KEY: base64(good.GPG_PUBLIC_KEY), GPG_PRIVATE_KEY: base64(good.GPG_PRIVATE_KEY) });
  assert.equal(encoded.status, 0, encoded.output);
});

test('a key that cannot sign a release fails', () => {
  for (const [name, env, message] of [
    ['a wrong passphrase', { ...good, GPG_PASSPHRASE: 'another passphrase' }, /::error::GPG_PRIVATE_KEY does not sign with GPG_PASSPHRASE/],
    ['the public key of another key', { ...good, GPG_PUBLIC_KEY: key().GPG_PUBLIC_KEY }, /::error::GPG_PUBLIC_KEY does not verify/],
    ['an expired key', key({ created: '20200101T000000', expires: '1y' }), /::error::GPG_PRIVATE_KEY does not sign/],
    ['no private key', { ...good, GPG_PRIVATE_KEY: '' }, /::error::GPG_PRIVATE_KEY is not set/],
    ['an armored private key in base64', { ...good, GPG_PRIVATE_KEY: Buffer.from(good.GPG_PRIVATE_KEY).toString('base64') },
      /::error::GPG_PRIVATE_KEY is not a GPG key that JReleaser reads/],
    ['a private key that is no key', { ...good, GPG_PRIVATE_KEY: 'not a key' }, /::error::GPG_PRIVATE_KEY is not a GPG key/],
  ]) {
    const result = check(env);
    assert.equal(result.status, 1, `${name}: ${result.output}`);
    assert.match(result.output, message, name);
  }
});
