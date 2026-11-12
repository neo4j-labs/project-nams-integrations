const assert = require('node:assert/strict');
const { readdirSync, readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');
const { validate } = require('./schema');

const LANGUAGES = ['typescript', 'python', 'go', 'csharp', 'r', 'java'];
const spec = JSON.parse(readFileSync(join(__dirname, 'nams-openapi.json'), 'utf8'));
const manifest = JSON.parse(readFileSync(join(__dirname, 'coverage.json'), 'utf8'));
const dir = join(__dirname, 'fixtures');
const files = readdirSync(dir).filter((name) => name.endsWith('.json')).sort();

function fixtureName(operation) {
  const [method, path] = operation.split(' ');
  return `${method.toLowerCase()}${path.replace(/[{}]/g, '').replace(/\//g, '-')}.json`;
}

const mapped = Object.entries(manifest)
  .filter(([, entry]) => !('excluded' in entry) && LANGUAGES.some((language) => entry[language] !== 'pending'))
  .map(([operation]) => operation);

test('each operation that an SDK maps has a fixture, and no other operation has one', () => {
  assert.deepEqual(files, mapped.map(fixtureName).sort());
});

for (const file of files) {
  test(`${file} is a response that the pinned spec declares`, () => {
    const fixture = JSON.parse(readFileSync(join(dir, file), 'utf8'));
    assert.deepEqual(Object.keys(fixture).sort(), ['body', 'operation', 'status'], `${file}: a fixture has operation, status and body`);
    assert.equal(fixtureName(fixture.operation), file, `${file} holds ${fixture.operation}`);

    const [method, path] = fixture.operation.split(' ');
    const operation = spec.paths[path] && spec.paths[path][method.toLowerCase()];
    assert.ok(operation, `the pinned spec has no ${fixture.operation}`);
    const response = operation.responses[String(fixture.status)];
    assert.ok(response, `${fixture.operation} declares no ${fixture.status} response`);
    assert.ok(fixture.status >= 200 && fixture.status < 300, `${file}: a fixture is a success response`);

    const schema = response.content && response.content['application/json'] && response.content['application/json'].schema;
    if (!schema) {
      assert.equal(fixture.body, null, `${fixture.operation} ${fixture.status} has no body`);
      return;
    }
    assert.deepEqual(validate(spec, schema, fixture.body), []);
  });
}
