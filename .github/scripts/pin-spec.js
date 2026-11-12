const { createHash } = require('node:crypto');
const { mkdirSync, readFileSync, writeFileSync } = require('node:fs');
const { join } = require('node:path');

const PRODUCTION_ORIGIN = 'https://memory.neo4jlabs.com';
const DEFAULT_OUT = join(__dirname, '..', '..', 'contract');

function parseArgs(argv) {
  const [input, ...rest] = argv;
  const options = { input, out: DEFAULT_OUT };
  for (let i = 0; i < rest.length; i += 2) {
    const name = rest[i].replace(/^--/, '');
    options[name] = rest[i + 1];
  }
  if (!options.input) throw new Error('usage: pin-spec.js <generated-spec.json> --commit <sha> --pr <number> [--out <dir>]');
  if (!/^[0-9a-f]{40}$/.test(options.commit || '')) throw new Error('--commit must be the full 40-character NAMS commit SHA.');
  if (!/^[1-9][0-9]*$/.test(options.pr || '')) throw new Error('--pr must be the number of the NAMS PR whose merge made the commit.');
  return options;
}

// The swag @host annotation puts the deployment host of the generating
// environment into `servers` and into descriptions; the pinned spec must not
// name it, because this repository is public.
function withProductionHost(text, spec) {
  let pinned = text;
  for (const { url } of spec.servers || []) {
    const { origin } = new URL(url);
    if (origin !== PRODUCTION_ORIGIN) pinned = pinned.split(origin).join(PRODUCTION_ORIGIN);
  }
  return pinned.endsWith('\n') ? pinned : `${pinned}\n`;
}

function pinSpec(text, { commit, pr }) {
  const spec = JSON.parse(text);
  if (!/^3\.0\.\d+$/.test(spec.openapi || '')) {
    throw new Error(`the generated spec must be OpenAPI 3.0.x, got ${spec.openapi ? `openapi ${spec.openapi}` : `swagger ${spec.swagger}`}.`);
  }

  const pinned = withProductionHost(text, spec);
  const source = {
    repository: 'neo4j-labs/project-nams',
    commit,
    ...(pr === undefined ? {} : { pullRequest: Number(pr) }),
    infoVersion: spec.info.version,
    sha256: createHash('sha256').update(pinned).digest('hex'),
  };
  return { pinned, source };
}

function main() {
  const options = parseArgs(process.argv.slice(2));
  const { pinned, source } = pinSpec(readFileSync(options.input, 'utf8'), options);
  mkdirSync(options.out, { recursive: true });
  writeFileSync(join(options.out, 'nams-openapi.json'), pinned);
  writeFileSync(join(options.out, 'nams-source.json'), `${JSON.stringify(source, null, 2)}\n`);
  console.log(`Pinned NAMS ${source.infoVersion} at ${source.commit} (PR #${source.pullRequest}), sha256 ${source.sha256}`);
}

if (require.main === module) {
  try {
    main();
  } catch (error) {
    console.error(`pin-spec: ${error.message}`);
    process.exitCode = 1;
  }
}

module.exports = { pinSpec };
