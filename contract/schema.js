// Validates a JSON value against a schema of the pinned spec (OpenAPI 3.0.x),
// with no dependencies. An object schema that lists properties and sets no
// additionalProperties is closed: NAMS decodes request bodies strictly, and a
// fixture holds only what the spec declares.

function resolve(spec, schema) {
  let resolved = schema;
  const seen = new Set();
  while (resolved && resolved.$ref) {
    if (seen.has(resolved.$ref)) throw new Error(`circular reference ${resolved.$ref}`);
    seen.add(resolved.$ref);
    const target = resolved.$ref
      .replace(/^#\//, '')
      .split('/')
      .reduce((node, key) => (node == null ? undefined : node[key.replace(/~1/g, '/').replace(/~0/g, '~')]), spec);
    if (target === undefined) throw new Error(`unresolved reference ${resolved.$ref}`);
    resolved = target;
  }
  return resolved;
}

function typeOf(value) {
  if (value === null) return 'null';
  if (Array.isArray(value)) return 'array';
  if (typeof value === 'number') return Number.isInteger(value) ? 'integer' : 'number';
  return typeof value;
}

function matchesType(type, value) {
  const actual = typeOf(value);
  return actual === type || (type === 'number' && actual === 'integer');
}

function validate(spec, schema, value, path = '$') {
  const s = resolve(spec, schema);
  if (!s || typeof s !== 'object') return [];
  if (value === null) return s.nullable ? [] : s.type || s.properties ? [`${path}: expected ${s.type || 'object'}, got null`] : [];

  const errors = [];
  for (const part of s.allOf || []) errors.push(...validate(spec, part, value, path));
  for (const key of ['oneOf', 'anyOf']) {
    if (s[key] && !s[key].some((part) => validate(spec, part, value, path).length === 0)) {
      errors.push(`${path}: matches none of ${key}`);
    }
  }

  const type = s.type || (s.properties || s.additionalProperties !== undefined ? 'object' : undefined);
  if (type && !matchesType(type, value)) return [...errors, `${path}: expected ${type}, got ${typeOf(value)}`];
  if (s.enum && !s.enum.some((allowed) => allowed === value)) {
    errors.push(`${path}: ${value} is not one of ${s.enum.join(', ')}`);
  }

  if (type === 'array' && s.items) {
    value.forEach((item, index) => errors.push(...validate(spec, s.items, item, `${path}[${index}]`)));
  }
  if (type === 'object') {
    const properties = s.properties || {};
    for (const name of s.required || []) {
      if (!(name in value)) errors.push(`${path}: missing required property ${name}`);
    }
    for (const [name, child] of Object.entries(value)) {
      if (name in properties) {
        errors.push(...validate(spec, properties[name], child, `${path}.${name}`));
      } else if (s.additionalProperties && typeof s.additionalProperties === 'object') {
        errors.push(...validate(spec, s.additionalProperties, child, `${path}.${name}`));
      } else if (s.additionalProperties === false || (s.additionalProperties === undefined && s.properties)) {
        errors.push(`${path}: undeclared property ${name}`);
      }
    }
  }
  return errors;
}

module.exports = { resolve, validate };
