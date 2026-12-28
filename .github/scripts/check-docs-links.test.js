const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const { mkdirSync, mkdtempSync, writeFileSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { dirname, join } = require('node:path');
const { test } = require('node:test');

const script = join(__dirname, 'check-docs-links.js');
const REPOSITORY = 'https://github.com/neo4j-labs/project-nams-integrations';

// A site with a home page that has `body`, a TypeScript section and TypeDoc output,
// in a repository that has README.md and sdks/go/.
function check(body) {
  const root = mkdtempSync(join(tmpdir(), 'docs-links-'));
  const files = {
    'README.md': '',
    'sdks/go/go.mod': '',
    'site/index.html': body,
    'site/404.html': '<a href="/nowhere/">home</a>',
    'site/logo.svg': '',
    'site/typescript/index.html': '<h2 id="install">Install</h2><a href="../">up</a>',
    'site/typescript/api/index.html': '<a href="made-by-typedoc.html">x</a>',
  };
  for (const [path, text] of Object.entries(files)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), text);
  }
  const { status, stdout, stderr } = spawnSync(process.execPath, [script, 'site'], { cwd: root, encoding: 'utf8' });
  return { status, output: stdout + stderr };
}

test('accepts links that lead somewhere, and leaves other sites alone', () => {
  const { status, output } = check(`
    <a href="typescript/">a</a> <a href="typescript/#install">b</a> <a href="typescript/api/index.html">c</a>
    <a href="#here">d</a> <h2 id="here">Here</h2> <img src="logo.svg">
    <a href="https://neo4j.com/none">e</a> <a href="mailto:a@b.c">f</a>
    <a href="${REPOSITORY}/blob/main/README.md#usage">g</a> <a href="${REPOSITORY}/tree/main/sdks/go">h</a>`);
  assert.equal(status, 0, output);
  assert.match(output, /2 pages/);
});

for (const [name, link] of [
  ['a page that the site does not have', 'python/'],
  ['a fragment that its page does not have', 'typescript/#configure'],
  ['a fragment that the same page does not have', '#nothing'],
  ['a file that the repository does not have', `${REPOSITORY}/blob/main/sdks/rust/README.md`],
  ['a path above the site', '../../outside/'],
]) {
  test(`fails on ${name}`, () => {
    const { status, output } = check(`<a href="${link}">x</a>`);
    assert.equal(status, 1);
    assert.ok(output.includes(`index.html: ${link}`), output);
  });
}

test('fails on an image that the site does not have', () => {
  const { status, output } = check('<img src="_images/gone.svg">');
  assert.equal(status, 1);
  assert.match(output, /_images\/gone\.svg/);
});

test('fails when the site has no pages', () => {
  const root = mkdtempSync(join(tmpdir(), 'docs-links-'));
  assert.equal(spawnSync(process.execPath, [script, root], { encoding: 'utf8' }).status, 1);
});
