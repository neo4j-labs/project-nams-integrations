const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { parseArgs } = require('node:util');

const PRODUCTION_ENDPOINT = 'https://memory.neo4jlabs.com';
const DEFAULT_SOURCE = join(__dirname, '..', '..', 'contract', 'nams-source.json');

async function productionVersion(endpoint) {
  const url = `${endpoint.replace(/\/+$/, '')}/v1/version`;
  const response = await fetch(url, { headers: { Accept: 'application/json' }, signal: AbortSignal.timeout(10_000) });
  if (!response.ok) throw new Error(`GET ${url} failed: HTTP ${response.status} ${response.statusText}`);
  const production = await response.json();
  if (!production.version || !production.commit) throw new Error(`GET ${url} returned no version or commit.`);
  return production;
}

function packages(version, nuget) {
  return [
    ['TypeScript', `[\`@neo4j-labs/nams\` ${version}](https://www.npmjs.com/package/@neo4j-labs/nams/v/${version})`],
    ['Vercel AI SDK provider', `[\`@neo4j-labs/nams-ai-provider\` ${version}](https://www.npmjs.com/package/@neo4j-labs/nams-ai-provider/v/${version})`],
    ['Python', `[\`neo4j-nams\` ${version}](https://pypi.org/project/neo4j-nams/${version}/)`],
    ['C#', nuget ? `[\`Neo4j.Nams\` ${version}](https://www.nuget.org/packages/Neo4j.Nams/${version})` : 'Not on nuget.org yet'],
    ['Java', `[\`com.neo4jlabs:neo4j-nams\` ${version}](https://central.sonatype.com/artifact/com.neo4jlabs/neo4j-nams/${version})`],
    ['Go', `\`go get github.com/neo4j-labs/project-nams-integrations/sdks/go@v${version}\``],
    ['R', `\`neo4j.nams_${version}.tar.gz\`, attached to this release`],
  ];
}

function releaseNotes({ version, production, source, nuget }) {
  const released = production.released ? `, released ${production.released}` : '';
  return [
    `Production runs NAMS ${production.version} (commit \`${production.commit.slice(0, 7)}\`${released}).`,
    `The SDKs are tested against the pinned spec of NAMS commit \`${source.commit}\` (\`info.version\` ${source.infoVersion}).`,
    '',
    '| SDK | Package |',
    '|---|---|',
    ...packages(version, nuget).map(([sdk, where]) => `| ${sdk} | ${where} |`),
    '',
  ].join('\n');
}

async function main() {
  const { values, positionals } = parseArgs({
    allowPositionals: true,
    options: {
      endpoint: { type: 'string', default: PRODUCTION_ENDPOINT },
      source: { type: 'string', default: DEFAULT_SOURCE },
      'without-nuget': { type: 'boolean', default: false },
    },
  });
  const match = /^v(\d+\.\d+\.\d+)$/.exec(positionals[0] || '');
  if (!match) throw new Error(`${positionals[0]} is not a release tag vX.Y.Z.`);
  const source = JSON.parse(readFileSync(values.source, 'utf8'));
  const production = await productionVersion(values.endpoint);
  process.stdout.write(releaseNotes({ version: match[1], production, source, nuget: !values['without-nuget'] }));
}

main().catch((error) => {
  console.error(`release-notes: ${error.message}`);
  process.exitCode = 1;
});
