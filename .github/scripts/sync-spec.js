const { existsSync, readFileSync, writeFileSync } = require('node:fs');
const { join } = require('node:path');
const { LANGUAGES, canonical, isEntry, specOperations } = require('./check-coverage');
const { pinSpec } = require('./pin-spec');

const USAGE = 'usage: sync-spec.js <generated-spec.json> --commit <40-character NAMS sha> [--pr <number>] --body <path>';
const OPTIONS = ['commit', 'pr', 'body'];
const NAMS = 'https://github.com/neo4j-labs/project-nams';

// Keywords that change no request or response on the wire. They are dropped
// only where they are keywords: inside a map such as `properties`, a key is a
// name, and a property can be called `description`.
const DOCUMENTATION = new Set(['description', 'summary', 'example', 'examples', 'externalDocs', 'title']);
const MAPS = new Set(['properties', 'content', 'responses', 'headers', 'encoding', 'callbacks', 'links']);

function parseArgs(argv) {
  const [input, ...rest] = argv;
  if (!input || input.startsWith('--')) throw new Error(USAGE);
  const options = { input };
  while (rest.length) {
    const flag = rest.shift();
    const name = flag.slice(2);
    if (!flag.startsWith('--') || !OPTIONS.includes(name)) throw new Error(`unknown option ${flag}; ${USAGE}`);
    if (name in options) throw new Error(`${flag} is given more than once.`);
    options[name] = rest.length && !rest[0].startsWith('--') ? rest.shift() : '';
  }
  if (!/^[0-9a-f]{40}$/.test(options.commit || '')) throw new Error('--commit must be the full 40-character NAMS commit SHA, in lower case.');
  if ('pr' in options && !/^[1-9][0-9]*$/.test(options.pr)) throw new Error('--pr must be the number of the NAMS PR whose merge made the commit; leave it out for a push with no PR.');
  if (!options.body) throw new Error('--body must name the file to write the bot PR description to.');
  return options;
}

function readJson(path, what) {
  let text;
  try {
    text = readFileSync(path, 'utf8');
  } catch (error) {
    throw new Error(`cannot read ${what} ${path}: ${error.code || error.message}`);
  }
  try {
    return { text, value: JSON.parse(text) };
  } catch (error) {
    throw new Error(`${what} ${path} is not JSON: ${error.message}`);
  }
}

function mappedIn(entry) {
  if (!isEntry(entry)) return [];
  return LANGUAGES.filter((language) => language in entry && entry[language] !== 'pending');
}

function pointer(spec, ref) {
  return ref.slice(2).split('/')
    .map((token) => token.replace(/~1/g, '/').replace(/~0/g, '~'))
    .reduce((value, token) => (value === undefined ? undefined : value[token]), spec);
}

// Inlines each local $ref, so a change in a shared schema changes every
// operation that uses it. A recursive schema keeps its $ref at the second visit.
function resolve(spec, value, seen = []) {
  if (Array.isArray(value)) return value.map((item) => resolve(spec, item, seen));
  if (!value || typeof value !== 'object') return value;
  if (typeof value.$ref === 'string' && value.$ref.startsWith('#/')) {
    if (seen.includes(value.$ref)) return { $ref: value.$ref };
    return resolve(spec, pointer(spec, value.$ref), [...seen, value.$ref]);
  }
  return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, resolve(spec, item, seen)]));
}

function normalize(value, isMap = false) {
  if (Array.isArray(value)) return value.map((item) => normalize(item));
  if (!value || typeof value !== 'object') return value;
  return Object.fromEntries(Object.keys(value).sort()
    .filter((key) => isMap || !DOCUMENTATION.has(key))
    .map((key) => [key, normalize(value[key], !isMap && MAPS.has(key))]));
}

function signature(spec, operation) {
  const [method, path] = operation.split(' ');
  const item = spec.paths[path];
  const op = resolve(spec, item[method.toLowerCase()]);
  const parameters = new Map();
  for (const parameter of [...resolve(spec, item.parameters || []), ...(op.parameters || [])]) {
    parameters.set(`${parameter.in} ${parameter.name}`, parameter);
  }
  const schemes = (spec.components && spec.components.securitySchemes) || {};
  const security = (op.security || spec.security || []).map((requirement) => Object.fromEntries(
    Object.entries(requirement).map(([name, scopes]) => [name, { scheme: schemes[name], scopes }]),
  ));
  return {
    parameters: JSON.stringify(normalize([...parameters.keys()].sort().map((key) => parameters.get(key)))),
    request: JSON.stringify(normalize(op.requestBody || null)),
    responses: JSON.stringify(normalize(op.responses || {}, true)),
    security: JSON.stringify(normalize(security)),
  };
}

function compare(oldSpec, newSpec) {
  const before = new Set(specOperations(oldSpec));
  const after = new Set(specOperations(newSpec));
  const changed = [];
  for (const operation of after) {
    if (!before.has(operation)) continue;
    const was = signature(oldSpec, operation);
    const is = signature(newSpec, operation);
    const parts = Object.keys(is).filter((part) => is[part] !== was[part]);
    if (parts.length) changed.push({ operation, parts });
  }
  return {
    added: [...after].filter((operation) => !before.has(operation)),
    changed,
    removed: [...before].filter((operation) => !after.has(operation)),
  };
}

function body({ source, previous, added, changed, removed, stillMapped }) {
  const commit = `[\`${source.commit.slice(0, 7)}\`](${NAMS}/commit/${source.commit})`;
  const from = source.pullRequest
    ? `the merge of [neo4j-labs/project-nams#${source.pullRequest}](${NAMS}/pull/${source.pullRequest})`
    : 'a push with no NAMS PR';
  const version = previous.infoVersion === source.infoVersion
    ? `NAMS ${source.infoVersion}`
    : `NAMS ${previous.infoVersion} to ${source.infoVersion}`;
  const list = (items) => (items.length ? items : ['None.']);
  return [
    '## NAMS spec sync',
    '',
    `Pins the NAMS spec at ${commit}, from ${from} (${version}).`,
    '',
    `### Added operations (${added.length})`,
    '',
    ...(added.length ? ['Each is `pending` in `contract/coverage.json` in all six languages.', ''] : []),
    ...list(added.map((operation) => `- \`${operation}\``)),
    '',
    `### Changed operations (${changed.length})`,
    '',
    ...list(changed.map(({ operation, parts }) => `- \`${operation}\`: ${parts.join(', ')}`)),
    '',
    `### Removed operations (${removed.length})`,
    '',
    ...list(removed.map((operation) => `- \`${operation}\``)),
    '',
    `### Removed operations that an SDK still maps (${stillMapped.length})`,
    '',
    ...(stillMapped.length
      ? ['The coverage check fails until no SDK maps them. Remove each from its SDK, then from `contract/coverage.json`, in this PR.', '']
      : []),
    ...list(stillMapped.map(({ operation, entry }) => `- \`${operation}\`: ${mappedIn(entry).map((language) => `${language} \`${entry[language]}\``).join(', ')}`)),
    '',
    'A newer bot PR has all the changes of this one, so it closes and replaces this one.',
    '',
  ].join('\n');
}

function main() {
  const options = parseArgs(process.argv.slice(2));
  const contract = join(process.cwd(), 'contract');
  if (!existsSync(join(contract, 'nams-source.json'))) {
    throw new Error(`${process.cwd()} has no contract/nams-source.json; run sync-spec.js at the root of a checkout of project-nams-integrations.`);
  }
  const { pinned, source } = pinSpec(readJson(options.input, 'the generated spec').text, options);
  const previous = readJson(join(contract, 'nams-source.json'), 'the source of the pinned spec').value;
  if (source.sha256 === previous.sha256) {
    console.log(`The spec is unchanged: sha256 ${source.sha256}.`);
    return;
  }

  const oldSpec = readJson(join(contract, 'nams-openapi.json'), 'the pinned spec').value;
  const newSpec = JSON.parse(pinned);
  const { added, changed, removed } = compare(oldSpec, newSpec);

  const manifest = readJson(join(contract, 'coverage.json'), 'the coverage manifest').value;
  const operations = new Set(specOperations(newSpec));
  for (const operation of operations) {
    if (!(operation in manifest)) manifest[operation] = Object.fromEntries(LANGUAGES.map((language) => [language, 'pending']));
  }
  const stillMapped = [];
  for (const [operation, entry] of Object.entries(manifest)) {
    if (operations.has(operation)) continue;
    if (mappedIn(entry).length) stillMapped.push({ operation, entry });
    else delete manifest[operation];
  }
  writeFileSync(options.body, body({ source, previous, added, changed, removed, stillMapped }));
  writeFileSync(join(contract, 'nams-openapi.json'), pinned);
  writeFileSync(join(contract, 'nams-source.json'), `${JSON.stringify(source, null, 2)}\n`);
  writeFileSync(join(contract, 'coverage.json'), canonical(manifest));
  console.log(`Pinned NAMS ${source.infoVersion} at ${source.commit}, sha256 ${source.sha256}: ${added.length} added, ${changed.length} changed, ${removed.length} removed, ${stillMapped.length} removed and still mapped.`);
}

try {
  main();
} catch (error) {
  console.error(`sync-spec: ${error.message}`);
  process.exitCode = 1;
}
