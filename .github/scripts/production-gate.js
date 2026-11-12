const { appendFileSync, readFileSync } = require('node:fs');
const { join } = require('node:path');
const { parseArgs } = require('node:util');

const LANGUAGES = ['typescript', 'python', 'go', 'csharp', 'r', 'java'];
const HTTP_METHODS = ['get', 'put', 'post', 'delete', 'options', 'head', 'patch', 'trace'];
const PRODUCTION_SPEC = 'https://memory.neo4jlabs.com/openapi.json';
const DEFAULT_COVERAGE = join(__dirname, '..', '..', 'contract', 'coverage.json');

function joinPath(prefix, path) {
  return `${prefix.replace(/\/+$/, '')}/${path.replace(/^\/+/, '')}`;
}

function pathPrefix(spec) {
  if (spec.swagger === '2.0') return spec.basePath || '';
  if (/^3\./.test(spec.openapi || '')) {
    const server = (spec.servers || [])[0];
    return server ? new URL(server.url, 'http://localhost').pathname : '';
  }
  throw new Error(`the production spec is neither Swagger 2.0 nor OpenAPI 3 (swagger: ${spec.swagger}, openapi: ${spec.openapi}).`);
}

function productionOperations(spec) {
  const prefix = pathPrefix(spec);
  const operations = [];
  for (const [path, item] of Object.entries(spec.paths || {})) {
    for (const method of HTTP_METHODS) {
      if (item[method]) operations.push(`${method.toUpperCase()} ${joinPath(prefix, path)}`);
    }
  }
  return operations;
}

function mappedLanguages(entry) {
  if (!entry || typeof entry !== 'object' || 'excluded' in entry) return [];
  return LANGUAGES.filter((language) => typeof entry[language] === 'string' && entry[language] !== 'pending')
    .map((language) => `${language}: ${entry[language]}`);
}

// SDKs send the same URL whatever a path parameter is called.
function shape(operation) {
  return operation.replace(/\{[^}]*\}/g, '{}');
}

function missingInProduction(operations, manifest) {
  const inProduction = new Set(operations.map(shape));
  return Object.entries(manifest)
    .map(([operation, entry]) => ({ operation, mapped: mappedLanguages(entry) }))
    .filter(({ operation, mapped }) => mapped.length > 0 && !inProduction.has(shape(operation)));
}

async function readSpec(location) {
  if (!/^https?:\/\//.test(location)) return JSON.parse(readFileSync(location, 'utf8'));
  const response = await fetch(location, {
    headers: { Accept: 'application/json' },
    signal: AbortSignal.timeout(30_000),
  });
  if (!response.ok) throw new Error(`GET ${location} failed: HTTP ${response.status} ${response.statusText}`);
  return response.json();
}

function specFormat(spec) {
  return spec.swagger ? `Swagger ${spec.swagger}` : `OpenAPI ${spec.openapi}`;
}

function report({ location, spec, operations, mappedCount, missing }) {
  const checked = `\`${location}\`: ${specFormat(spec)} spec with ${operations.length} operations.`;
  if (!missing.length) {
    return `## Production gate\n\n${checked} Production has all ${mappedCount} mapped operations of \`coverage.json\`.\n`;
  }
  const lines = [
    '## Production gate',
    '',
    `${checked} ${missing.length} of the ${mappedCount} mapped operations of \`coverage.json\` are not in production, so no SDK is published.`,
    '',
    '| Operation | Mapped in |',
    '|---|---|',
    ...missing.map(({ operation, mapped }) => `| \`${operation}\` | ${mapped.join(', ')} |`),
  ];
  return `${lines.join('\n')}\n`;
}

async function main() {
  const { values } = parseArgs({
    options: {
      spec: { type: 'string', default: PRODUCTION_SPEC },
      coverage: { type: 'string', default: DEFAULT_COVERAGE },
    },
  });
  const spec = await readSpec(values.spec);
  const manifest = JSON.parse(readFileSync(values.coverage, 'utf8'));
  const operations = productionOperations(spec);
  const mappedCount = Object.values(manifest).filter((entry) => mappedLanguages(entry).length > 0).length;
  const missing = missingInProduction(operations, manifest);

  const summary = report({ location: values.spec, spec, operations, mappedCount, missing });
  console.log(summary);
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, summary);
  if (missing.length) {
    console.error(`${missing.length} mapped operation(s) are not in production. Release after a NAMS release serves them:`);
    for (const { operation, mapped } of missing) console.error(`- ${operation} (${mapped.join(', ')})`);
    process.exitCode = 1;
  }
}

main().catch((error) => {
  console.error(`production-gate: ${error.message}`);
  process.exitCode = 1;
});
