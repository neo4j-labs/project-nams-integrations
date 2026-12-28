// Checks the links of the built docs site, at the root of the repository:
//   node .github/scripts/check-docs-links.js <site>
// Each link and image of a page must lead to a file of the site, with the
// fragment that it names, and each link to this repository's main branch to a
// path of the checkout. Links to other sites are not checked. It reads no page
// that TypeDoc made, which are only targets, and not 404.html, whose links are
// absolute.
const { existsSync, readdirSync, readFileSync, statSync } = require('node:fs');
const { join, posix } = require('node:path');

const REPOSITORY = /^https:\/\/github\.com\/neo4j-labs\/project-nams-integrations\/(?:blob|tree)\/main\/([^?#]*)/;
const TYPEDOC = 'typescript/api/';
const EXTERNAL = /^(?:[a-z][a-z\d+.-]*:|\/\/)/i;

const read = (path) => readFileSync(path, 'utf8');
const ids = (html) => new Set([...html.matchAll(/\sid="([^"]+)"/g)].map(([, id]) => id));
const links = (html) => [...html.matchAll(/<(?:a|img|script|link)\b[^>]*?\s(?:href|src)="([^"]*)"/g)]
  .map(([, link]) => link.replaceAll('&amp;', '&'));

function problem(site, page, link) {
  const [, inRepository] = link.match(REPOSITORY) ?? [];
  if (inRepository !== undefined) {
    return existsSync(decodeURIComponent(inRepository)) ? undefined : 'the repository has no such path';
  }
  if (EXTERNAL.test(link)) return undefined;
  if (link.startsWith('/')) return 'the site is not at the root of its host';

  const [path, fragment] = link.replace(/\?[^#]*/, '').split('#');
  let target = path ? posix.join(posix.dirname(page), decodeURIComponent(path)) : page;
  if (target.startsWith('..')) return 'leads out of the site';
  if (existsSync(join(site, target)) && statSync(join(site, target)).isDirectory()) target = posix.join(target, 'index.html');
  if (!existsSync(join(site, target))) return 'the site has no such file';
  if (fragment && !ids(read(join(site, target))).has(decodeURIComponent(fragment))) return 'the page has no such fragment';
  return undefined;
}

function main([site]) {
  if (!site) throw new Error('usage: check-docs-links.js <site>');
  const pages = readdirSync(site, { recursive: true }).map((path) => path.split('\\').join('/'))
    .filter((path) => path.endsWith('.html') && path !== '404.html' && !path.startsWith(TYPEDOC));
  if (pages.length === 0) throw new Error(`${site} has no pages.`);

  const problems = pages.flatMap((page) => [...new Set(links(read(join(site, page))))]
    .map((link) => ({ page, link, reason: problem(site, page, link) }))
    .filter(({ reason }) => reason));
  for (const { page, link, reason } of problems) console.error(`${page}: ${link}: ${reason}`);
  if (problems.length > 0) throw new Error(`${problems.length} broken links in ${pages.length} pages.`);
  console.log(`Every link of ${pages.length} pages leads somewhere.`);
}

try {
  main(process.argv.slice(2));
} catch (error) {
  console.error(`Docs link check failed: ${error.message}`);
  process.exitCode = 1;
}
