const { readFileSync, writeFileSync } = require('node:fs');
const { join } = require('node:path');
const { parseArgs } = require('node:util');

const NAMS_PEER = '@neo4j-labs/nams';

function keyName(keys) {
  return keys.map((key, index) => (/^[a-z_]\w*$/i.test(key) ? `${index ? '.' : ''}${key}` : `[${JSON.stringify(key)}]`)).join('');
}

function jsonField(...keys) {
  const parent = (value) => keys.slice(0, -1).reduce((node, key) => (node == null ? undefined : node[key]), value);
  return {
    name: keyName(keys),
    get: (text) => {
      const node = parent(JSON.parse(text));
      return node == null ? undefined : node[keys.at(-1)];
    },
    set: (text, value) => {
      const json = JSON.parse(text);
      parent(json)[keys.at(-1)] = value;
      return `${JSON.stringify(json, null, 2)}\n`;
    },
  };
}

function textField(name, pattern) {
  const withIndices = new RegExp(pattern.source, `${pattern.flags}d`);
  return {
    name,
    get: (text) => (text.match(pattern) || [])[1],
    set: (text, value) => {
      const match = withIndices.exec(text);
      if (!match) throw new Error(`no ${name} to set`);
      const [start, end] = match.indices[1];
      return `${text.slice(0, start)}${value}${text.slice(end)}`;
    },
  };
}

function exactly(field) {
  return {
    ...field,
    target: (version) => version,
    error: (found, version) => (found === version ? null : `${found === undefined ? 'missing' : `is ${found}`}, not ${version}.`),
  };
}

// The provider and the SDK are released together, so the provider accepts the
// patch releases of its own minor version only.
function namsPeer(field) {
  return {
    ...field,
    target: (version) => `~${version.replace(/\.\d+$/, '.0')}`,
    error: (found, version) => {
      const [major, minor, patch] = version.split('.').map(Number);
      const range = /^~(\d+)\.(\d+)\.(\d+)$/.exec(found || '');
      const accepts = range && Number(range[1]) === major && Number(range[2]) === minor && Number(range[3]) <= patch;
      return accepts ? null : `is ${found}, which does not accept ${version}; use ~${major}.${minor}.0.`;
    },
  };
}

const FILES = [
  ['sdks/typescript/package.json', [exactly(jsonField('version'))]],
  ['sdks/typescript/package-lock.json', [exactly(jsonField('version')), exactly(jsonField('packages', '', 'version'))]],
  ['sdks/typescript/src/version.ts', [exactly(textField('VERSION', /^export const VERSION = "([^"]*)";$/m))]],
  ['sdks/typescript/packages/vercel-ai-provider/package.json', [
    exactly(jsonField('version')),
    namsPeer(jsonField('peerDependencies', NAMS_PEER)),
  ]],
  ['sdks/typescript/packages/vercel-ai-provider/package-lock.json', [
    exactly(jsonField('version')),
    exactly(jsonField('packages', '', 'version')),
    namsPeer(jsonField('packages', '', 'peerDependencies', NAMS_PEER)),
    exactly(jsonField('packages', '../..', 'version')),
  ]],
  ['sdks/python/pyproject.toml', [exactly(textField('version', /^\[project\][^[]*?^version = "([^"]*)"$/m))]],
  ['sdks/python/neo4j_nams/__init__.py', [exactly(textField('__version__', /^__version__ = "([^"]*)"$/m))]],
  ['sdks/csharp/src/Neo4j.Nams/Neo4j.Nams.csproj', [exactly(textField('Version', /<Version>([^<]*)<\/Version>/))]],
  ['sdks/rlang/neo4j.nams/DESCRIPTION', [exactly(textField('Version', /^Version: (\S*)$/m))]],
  ['sdks/java/pom.xml', [exactly(textField('revision', /<revision>([^<]*)<\/revision>/))]],
];

const CHANGELOGS = [
  ...['typescript', 'python', 'go', 'csharp', 'java'].map((sdk) => ({
    path: `sdks/${sdk}/CHANGELOG.md`,
    unreleased: '## [Unreleased]',
    released: (version) => `## [${version}]`,
    dated: true,
    keepUnreleased: true,
  })),
  {
    path: 'sdks/typescript/packages/vercel-ai-provider/CHANGELOG.md',
    unreleased: '## Unreleased',
    released: (version) => `## ${version}`,
    dated: true,
    keepUnreleased: true,
  },
  // In R's NEWS convention the development heading comes back with the next change, not at the release.
  {
    path: 'sdks/rlang/neo4j.nams/NEWS.md',
    unreleased: '# neo4j.nams (development version)',
    released: (version) => `# neo4j.nams ${version}`,
    dated: false,
    keepUnreleased: false,
  },
];

function hasHeading(lines, released, version) {
  const heading = released(version);
  return lines.some((line) => line === heading || line.startsWith(`${heading} `));
}

function release(text, { unreleased, released, dated, keepUnreleased }, version, date) {
  const lines = text.split('\n');
  if (hasHeading(lines, released, version)) throw new Error(`already has a heading for ${version}`);
  const index = lines.indexOf(unreleased);
  if (index === -1) throw new Error(`no ${unreleased} heading`);
  const heading = `${released(version)}${dated ? ` - ${date}` : ''}`;
  lines.splice(index, 1, ...(keepUnreleased ? [unreleased, '', heading] : [heading]));
  return lines.join('\n');
}

function versionErrors(root, version) {
  const errors = [];
  for (const [path, fields] of FILES) {
    const text = readFileSync(join(root, path), 'utf8');
    for (const field of fields) {
      const error = field.error(field.get(text), version);
      if (error) errors.push(`${path}: ${field.name} ${error}`);
    }
  }
  for (const { path, released } of CHANGELOGS) {
    if (!hasHeading(readFileSync(join(root, path), 'utf8').split('\n'), released, version)) {
      errors.push(`${path}: no heading for ${version}.`);
    }
  }
  return errors;
}

function check(root, tag) {
  const match = /^v(\d+\.\d+\.\d+)$/.exec(tag || '');
  if (!match) throw new Error(`${tag} is not a release tag vX.Y.Z.`);
  const version = match[1];
  const errors = versionErrors(root, version);
  if (errors.length) {
    console.error(`${errors.length} problem(s) with the versions for the tag ${tag}:`);
    for (const error of errors) console.error(`- ${error}`);
    process.exitCode = 1;
    return;
  }
  console.log(`Every package carries ${version}, and every changelog has its heading.`);
}

function set(root, version) {
  if (!/^\d+\.\d+\.\d+$/.test(version || '')) throw new Error(`${version} is not a version X.Y.Z.`);
  const date = new Date().toISOString().slice(0, 10);
  const writes = [];
  for (const [path, fields] of FILES) {
    let text = readFileSync(join(root, path), 'utf8');
    for (const field of fields) {
      try {
        text = field.set(text, field.target(version));
      } catch (error) {
        throw new Error(`${path}: ${error.message}`);
      }
    }
    writes.push([path, text]);
  }
  for (const log of CHANGELOGS) {
    try {
      writes.push([log.path, release(readFileSync(join(root, log.path), 'utf8'), log, version, date)]);
    } catch (error) {
      throw new Error(`${log.path}: ${error.message}`);
    }
  }
  for (const [path, text] of writes) writeFileSync(join(root, path), text);
  console.log(`Set ${version} in ${FILES.length} files and ${CHANGELOGS.length} changelogs.`);
}

function main() {
  const { values, positionals } = parseArgs({
    allowPositionals: true,
    options: { root: { type: 'string', default: join(__dirname, '..', '..') } },
  });
  const [command, argument] = positionals;
  if (command === 'check') return check(values.root, argument);
  if (command === 'set') return set(values.root, argument);
  throw new Error('usage: release-version.js check vX.Y.Z | set X.Y.Z [--root <dir>]');
}

try {
  main();
} catch (error) {
  console.error(`release-version: ${error.message}`);
  process.exitCode = 1;
}
