const assert = require('node:assert/strict');
const { test } = require('node:test');
const { validate } = require('./schema');

const spec = {
  components: {
    schemas: {
      Message: {
        type: 'object',
        required: ['role', 'content'],
        properties: {
          role: { type: 'string', enum: ['user', 'assistant'] },
          content: { type: 'string' },
          metadata: { type: 'object', additionalProperties: { type: 'string' } },
          tokenCount: { type: 'integer' },
        },
      },
      Messages: { type: 'object', properties: { messages: { type: 'array', items: { $ref: '#/components/schemas/Message' } } } },
      Wrapped: { type: 'object', properties: { role: { allOf: [{ $ref: '#/components/schemas/Role' }] } } },
      Role: { type: 'string', enum: ['user'] },
      Loose: { type: 'object', properties: { rows: { type: 'array', items: { type: 'object', additionalProperties: {} } } } },
    },
  },
};
const ref = (name) => ({ $ref: `#/components/schemas/${name}` });

test('a value that matches the schema has no errors', () => {
  const value = { messages: [{ role: 'user', content: 'hi', metadata: { sourceApp: 'docs' }, tokenCount: 2 }] };
  assert.deepEqual(validate(spec, ref('Messages'), value), []);
});

test('a missing required property is an error', () => {
  assert.deepEqual(validate(spec, ref('Message'), { role: 'user' }), ['$: missing required property content']);
});

test('a property that the schema does not declare is an error', () => {
  assert.deepEqual(validate(spec, ref('Message'), { role: 'user', content: 'hi', threshold: 0.5 }), [
    '$: undeclared property threshold',
  ]);
});

test('a value of the wrong type is an error, at its path', () => {
  assert.deepEqual(validate(spec, ref('Messages'), { messages: [{ role: 'user', content: 'hi', tokenCount: 1.5 }] }), [
    '$.messages[0].tokenCount: expected integer, got number',
  ]);
  assert.deepEqual(validate(spec, ref('Message'), { role: 'user', content: 'hi', metadata: { checkpoint: true } }), [
    '$.metadata.checkpoint: expected string, got boolean',
  ]);
});

test('a value outside the enum is an error, through allOf', () => {
  assert.deepEqual(validate(spec, ref('Wrapped'), { role: 'system' }), ['$.role: system is not one of user']);
});

test('additionalProperties {} allows any property', () => {
  assert.deepEqual(validate(spec, ref('Loose'), { rows: [{ entityName: 'Alice', n: 1 }] }), []);
});

test('an unresolvable reference throws', () => {
  assert.throws(() => validate(spec, ref('Missing'), {}), /unresolved reference #\/components\/schemas\/Missing/);
});
