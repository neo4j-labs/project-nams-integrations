const { createHash } = require('node:crypto');
const { appendFileSync, readFileSync } = require('node:fs');
const { join } = require('node:path');

const LANGUAGES = ['typescript', 'python', 'go', 'csharp', 'r', 'java'];
const HTTP_METHODS = ['get', 'put', 'post', 'delete', 'options', 'head', 'patch', 'trace'];
const DEFAULT_DIR = join(__dirname, '..', '..', 'contract');

function specOperations(spec) {
  const operations = [];
  for (const [path, item] of Object.entries(spec.paths || {})) {
    for (const method of HTTP_METHODS) {
      if (item[method]) operations.push(`${method.toUpperCase()} ${path}`);
    }
  }
  return operations.sort();
}

function isEntry(entry) {
  return Boolean(entry) && typeof entry === 'object' && !Array.isArray(entry);
}

function canonical(manifest) {
  const entries = Object.keys(manifest).sort().map((operation) => {
    const entry = manifest[operation];
    if (!isEntry(entry) || 'excluded' in entry) return [operation, entry];
    const known = LANGUAGES.filter((language) => language in entry).map((language) => [language, entry[language]]);
    const unknown = Object.keys(entry).filter((key) => !LANGUAGES.includes(key)).sort().map((key) => [key, entry[key]]);
    return [operation, Object.fromEntries([...known, ...unknown])];
  });
  return `${JSON.stringify(Object.fromEntries(entries), null, 2)}\n`;
}

function entryErrors(operation, entry) {
  if (!isEntry(entry)) {
    return [`${operation}: an entry is an object, either {"excluded": "<reason>"} or a value for each of ${LANGUAGES.join(', ')}.`];
  }
  if ('excluded' in entry) {
    const errors = [];
    if (typeof entry.excluded !== 'string' || !entry.excluded.trim()) {
      errors.push(`${operation}: "excluded" needs a reason.`);
    }
    if (Object.keys(entry).length > 1) {
      errors.push(`${operation}: an excluded entry has no languages; remove ${Object.keys(entry).filter((key) => key !== 'excluded').join(', ')}.`);
    }
    return errors;
  }
  const errors = [];
  for (const key of Object.keys(entry)) {
    if (!LANGUAGES.includes(key)) errors.push(`${operation}: unknown language ${key}; the languages are ${LANGUAGES.join(', ')}.`);
  }
  for (const language of LANGUAGES) {
    if (!(language in entry)) {
      errors.push(`${operation}: no value for ${language}; name its SDK method, or "pending".`);
    } else if (typeof entry[language] !== 'string' || !entry[language].trim()) {
      errors.push(`${operation}: ${language} must be an SDK method or "pending".`);
    }
  }
  return errors;
}

function checkContract({ specText, sourceText, manifestText }) {
  const spec = JSON.parse(specText);
  const source = JSON.parse(sourceText);
  const manifest = JSON.parse(manifestText);
  const errors = [];

  if (!/^3\.0\.\d+$/.test(spec.openapi || '')) {
    errors.push(`nams-openapi.json must be OpenAPI 3.0.x; it is ${spec.openapi ? `openapi ${spec.openapi}` : `swagger ${spec.swagger}`}.`);
  }
  const sha256 = createHash('sha256').update(specText).digest('hex');
  if (source.sha256 !== sha256) {
    errors.push(`nams-source.json records sha256 ${source.sha256}, and nams-openapi.json has ${sha256}; pin the spec with pin-spec.js.`);
  }
  const infoVersion = spec.info && spec.info.version;
  if (source.infoVersion !== infoVersion) {
    errors.push(`nams-source.json records info.version ${source.infoVersion}, and nams-openapi.json has ${infoVersion}.`);
  }

  const operations = specOperations(spec);
  const inSpec = new Set(operations);
  for (const operation of operations) {
    if (!(operation in manifest)) {
      errors.push(`${operation}: the pinned spec has this operation, and coverage.json has no entry for it; add one, "pending" in each language if no SDK maps it.`);
    }
  }
  for (const [operation, entry] of Object.entries(manifest)) {
    if (!inSpec.has(operation)) {
      errors.push(`${operation}: the pinned spec has no such operation; remove the entry, or fix its key (METHOD /path, as the spec writes the path).`);
      continue;
    }
    errors.push(...entryErrors(operation, entry));
  }
  if (manifestText !== canonical(manifest)) {
    errors.push('coverage.json is not in canonical form: operations sorted, languages in the order typescript, python, go, csharp, r, java, two-space indent and a final newline.');
  }

  return { errors, report: report(source, manifest, operations) };
}

function report(source, manifest, operations) {
  const entries = operations.map((operation) => [operation, manifest[operation]]).filter(([, entry]) => isEntry(entry));
  const excluded = entries.filter(([, entry]) => 'excluded' in entry).length;
  const counted = entries.filter(([, entry]) => !('excluded' in entry));
  const pendingIn = (entry) => LANGUAGES.filter((language) => entry[language] === 'pending');

  const origin = source.pullRequest ? `${source.repository}#${source.pullRequest}` : `${source.repository}, no PR`;

  const lines = [
    '## Coverage of the pinned spec',
    '',
    `NAMS ${source.infoVersion} at \`${String(source.commit).slice(0, 7)}\` (${origin}): ${operations.length} operations, ${excluded} excluded.`,
    '',
    '| Language | Mapped | Pending |',
    '|---|---|---|',
  ];
  for (const language of LANGUAGES) {
    const pending = counted.filter(([, entry]) => entry[language] === 'pending').length;
    lines.push(`| ${language} | ${counted.length - pending} | ${pending} |`);
  }
  const pendingOperations = counted.filter(([, entry]) => pendingIn(entry).length > 0);
  lines.push('', `<details><summary>Pending operations (${pendingOperations.length})</summary>`, '');
  lines.push('| Operation | Pending in |', '|---|---|');
  for (const [operation, entry] of pendingOperations) {
    const languages = pendingIn(entry);
    lines.push(`| \`${operation}\` | ${languages.length === LANGUAGES.length ? 'all' : languages.join(', ')} |`);
  }
  lines.push('', '</details>', '');
  return lines.join('\n');
}

function main() {
  const dir = process.argv[2] || DEFAULT_DIR;
  const { errors, report: summary } = checkContract({
    specText: readFileSync(join(dir, 'nams-openapi.json'), 'utf8'),
    sourceText: readFileSync(join(dir, 'nams-source.json'), 'utf8'),
    manifestText: readFileSync(join(dir, 'coverage.json'), 'utf8'),
  });
  console.log(summary);
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, summary);
  if (errors.length) {
    console.error(`The coverage check found ${errors.length} problem(s):`);
    for (const error of errors) console.error(`- ${error}`);
    process.exitCode = 1;
  }
}

if (require.main === module) {
  try {
    main();
  } catch (error) {
    console.error(`check-coverage: ${error.message}`);
    process.exitCode = 1;
  }
}

module.exports = { LANGUAGES, canonical, isEntry, specOperations };
