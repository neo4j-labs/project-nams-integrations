/**
 * snake_case ↔ camelCase translation for wire payloads.
 *
 * Keep deeply nested structures (arrays, objects, primitives) intact.
 * Pure helpers — no transport dependencies.
 */

const SNAKE_RE = /_([a-z0-9])/g;
const CAMEL_RE = /([A-Z])/g;

/**
 * Keys whose value is the caller's own data, with keys that NAMS uses as
 * written: metadata, entity and relationship properties, Cypher params and
 * result rows, tool-call payloads and trace metrics. The value passes through
 * unchanged, nested keys included.
 */
const USER_DATA_KEYS = new Set([
  "metadata",
  "properties",
  "params",
  "rows",
  "input",
  "output",
  "arguments",
  "result",
  "metrics",
]);

function snakeKey(key: string): string {
  return key.replace(CAMEL_RE, (_, c) => `_${(c as string).toLowerCase()}`);
}

function camelKey(key: string): string {
  return key.replace(SNAKE_RE, (_, c) => (c as string).toUpperCase());
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function convertKeys(value: unknown, convertKey: (key: string) => string): unknown {
  if (Array.isArray(value)) {
    return value.map((v) => convertKeys(v, convertKey));
  }
  if (isPlainObject(value)) {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(value)) {
      out[convertKey(k)] = USER_DATA_KEYS.has(k) ? v : convertKeys(v, convertKey);
    }
    return out;
  }
  return value;
}

export function snakeToCamel<T = unknown>(value: unknown): T {
  return convertKeys(value, camelKey) as T;
}

export function camelToSnake<T = unknown>(value: unknown): T {
  return convertKeys(value, snakeKey) as T;
}
