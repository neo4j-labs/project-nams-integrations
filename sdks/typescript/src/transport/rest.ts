/**
 * RestTransport — talks to the hosted Neo4j Agent Memory Service REST API.
 *
 * Endpoint should be the v1 root, e.g. `https://memory.neo4jlabs.com/v1`.
 * Routes the bridge-style `request(method, params)` calls to the REST
 * endpoints, through the request and result mapping of each route
 * (`rest-routes.ts`).
 *
 * Hosted-native methods (added in Volume 5 of the spec) are routed natively.
 * Legacy bridge-only methods (add_preference, add_fact, etc.) throw
 * NotSupportedError because the hosted service has no equivalent.
 */

import {
  AuthenticationError,
  BadRequestError,
  ConflictError,
  ConnectionError,
  ForbiddenError,
  InvalidLimitError,
  NotSupportedError,
  TransportError,
  UnprocessableEntityError,
  ExternalDatabaseError,
  RateLimitError,
  ServiceUnavailableError,
  ValidationError,
} from "../errors.js";
import {
  defaultUserAgent,
  extractRequestId,
  supportsUserAgentHeader,
  type Logger,
} from "../observability.js";
import {
  ROUTES,
  isRecord,
  missingParam,
  outOfRange,
  read,
  scoped,
  send,
  type HttpMethod,
  type Params,
  type RestRoute,
} from "./rest-routes.js";
import type { Transport } from "./index.js";

/** Strip trailing `/` from a URL without using a polynomial regex. */
function trimTrailingSlashes(s: string): string {
  let end = s.length;
  while (end > 0 && s.charCodeAt(end - 1) === 47) end--;
  return s.slice(0, end);
}

/** Monotonic-ish timestamp for duration measurement. Works on all runtimes. */
function nowMs(): number {
  if (typeof performance !== "undefined" && typeof performance.now === "function") {
    return performance.now();
  }
  return Date.now();
}

export type TokenProvider = () => string | Promise<string>;

export interface RestTransportOptions {
  /** Base URL — should end in /v1, e.g. https://memory.neo4jlabs.com/v1 */
  endpoint: string;

  /** Static `nams_*` API key. */
  apiKey?: string;

  /** Token provider (overrides apiKey if both supplied) — for OAuth refresh flows. */
  tokenProvider?: TokenProvider;

  /** Request timeout in milliseconds. Default: 30000. */
  timeout?: number;

  /** Retries after a refusal, or after a GET, PUT or DELETE fails without a reply. Default: 2. */
  maxRetries?: number;

  /** The longest Retry-After, in seconds, to wait for; a longer one fails at once. Default: 120. */
  maxRetryWait?: number;

  /** Aborting it stops a request in flight and the waits before a retry. */
  signal?: AbortSignal;

  /** Additional headers to include in every request. */
  headers?: Record<string, string>;

  /**
   * Sent as `X-Workspace-Id` on every request but those of the account-level
   * routes, which act on the caller. An `X-Workspace-Id` entry in `headers`
   * wins.
   */
  workspaceId?: string;

  /** Per-request logger; see {@link Logger}. */
  logger?: Logger;
}

const STATUS_ERRORS: Record<number, typeof TransportError> = {
  400: BadRequestError,
  409: ConflictError,
  422: UnprocessableEntityError,
  424: ExternalDatabaseError,
  429: RateLimitError,
  503: ServiceUnavailableError,
};

function retryAfterSeconds(headers: Headers): number | undefined {
  const value = headers.get("retry-after")?.trim();
  return value && /^\d+$/.test(value) ? Number(value) : undefined;
}

/** `<method> failed: HTTP <status>`, then the code and the text where present, without repeating one. */
function failedMessage(method: string, status: number, code?: string, said?: string): string {
  const parts = [...new Set([code, said].filter((part): part is string => Boolean(part)))];
  return [`${method} failed: HTTP ${status}`, ...parts].join(": ");
}

/** The NAMS code and text of an error body: a `code` field wins over `error`, and `message` over `error`. */
function codeAndText(body: unknown): { code?: string; said?: string } {
  const fields = typeof body === "object" && body !== null ? (body as Record<string, unknown>) : {};
  const field = (name: string) => (typeof fields[name] === "string" ? (fields[name] as string) : undefined);
  return { code: field("code") ?? field("error"), said: field("message") ?? field("error") };
}

/** The typed error of a NAMS reply with a failure status other than 401 or 403. */
function statusFailure(
  method: string,
  response: Response,
  errorBody: unknown,
  requestId: string | undefined,
): TransportError {
  const { code, said } = codeAndText(errorBody);
  const message = failedMessage(method, response.status, code, said);
  const retryAfter = retryAfterSeconds(response.headers);
  if (response.status === 400 && code === "invalid_limit") {
    const max = (errorBody as { max?: unknown }).max;
    return new InvalidLimitError(message, response.status, errorBody, {
      requestId,
      code,
      retryAfter,
      max: typeof max === "number" ? max : undefined,
    });
  }
  const Type = STATUS_ERRORS[response.status] ?? TransportError;
  return new Type(message, response.status, errorBody, { requestId, code, retryAfter });
}

const DEFAULT_MAX_RETRIES = 2;
const DEFAULT_MAX_RETRY_WAIT = 120;

/** NAMS refuses these before it acts, so a request refused with one is safe to send again. */
const REFUSALS: Record<number, readonly string[]> = {
  409: ["database_busy"],
  429: ["rate_limited"],
  503: ["writes_paused", "user_partition_not_ready"],
};

/**
 * Seconds to wait before sending again after `error`, or undefined when it is
 * final. A refusal waits its Retry-After. A dropped connection or a timeout
 * may have reached NAMS, so only a GET, PUT or DELETE is sent again, after
 * 0.5 s and then 1 s.
 */
function retryWait(
  error: unknown,
  httpMethod: HttpMethod,
  retries: number,
  maxRetryWait: number,
): number | undefined {
  const refused = refusalWait(error, maxRetryWait);
  if (refused !== undefined) return refused;
  const timedOut = error instanceof DOMException && error.name === "TimeoutError";
  const unknownOutcome = error instanceof ConnectionError || timedOut;
  return httpMethod !== "POST" && unknownOutcome ? 0.5 * 2 ** retries : undefined;
}

function refusalWait(error: unknown, maxRetryWait: number): number | undefined {
  if (!(error instanceof TransportError) || error.retryAfter === undefined) return undefined;
  const codes = REFUSALS[error.statusCode ?? 0] ?? [];
  if (error.code === undefined || !codes.includes(error.code)) return undefined;
  return error.retryAfter <= maxRetryWait ? error.retryAfter : undefined;
}

/** Resolves after `seconds`, or rejects with the signal's reason when it aborts first. */
function sleep(seconds: number, signal?: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(signal.reason);
      return;
    }
    const onAbort = () => {
      clearTimeout(timer);
      reject(signal?.reason);
    };
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, seconds * 1000);
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

/** A failure's body: parsed JSON, or the text when it is not JSON. */
function parseBody(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}

export class RestTransport implements Transport {
  private readonly endpoint: string;
  private readonly apiKey?: string;
  private readonly tokenProvider?: TokenProvider;
  private readonly timeout: number;
  private readonly maxRetries: number;
  private readonly maxRetryWait: number;
  private readonly signal?: AbortSignal;
  private readonly headers: Record<string, string>;
  private readonly workspaceId?: string;
  private readonly logger?: Logger;

  constructor(options: RestTransportOptions) {
    this.endpoint = trimTrailingSlashes(options.endpoint);
    this.apiKey = options.apiKey;
    this.tokenProvider = options.tokenProvider;
    this.timeout = options.timeout ?? 30_000;
    this.maxRetries = options.maxRetries ?? DEFAULT_MAX_RETRIES;
    this.maxRetryWait = options.maxRetryWait ?? DEFAULT_MAX_RETRY_WAIT;
    this.signal = options.signal;
    this.headers = options.headers ?? {};
    this.workspaceId = options.workspaceId || undefined;
    this.logger = options.logger;
  }

  async connect(): Promise<void> {
    const url = `${this.endpoint}/conversations?limit=1`;
    const start = nowMs();
    this.emit({ kind: "request", method: "connect", url, httpMethod: "GET" });
    let response: Response;
    try {
      response = await fetch(url, {
        method: "GET",
        headers: await this.buildHeaders(),
        signal: AbortSignal.timeout(this.timeout),
      });
    } catch (error) {
      const durationMs = nowMs() - start;
      if (error instanceof TypeError) {
        const err = new ConnectionError(
          `Failed to connect to ${this.endpoint}: ${(error as Error).message}`,
          { cause: error },
        );
        this.emit({ kind: "error", method: "connect", url, durationMs, message: err.message });
        throw err;
      }
      if (error instanceof DOMException && error.name === "TimeoutError") {
        const err = new ConnectionError(
          `Connection to ${this.endpoint} timed out after ${this.timeout}ms`,
          { cause: error },
        );
        this.emit({ kind: "error", method: "connect", url, durationMs, message: err.message });
        throw err;
      }
      throw error;
    }
    const durationMs = nowMs() - start;
    const requestId = extractRequestId(response.headers);
    if (response.status === 401 || response.status === 403) {
      const Type = response.status === 403 ? ForbiddenError : AuthenticationError;
      const err = new Type(
        `Authentication failed against ${this.endpoint}: ${response.status} ${response.statusText}`,
        { requestId, statusCode: response.status },
      );
      this.emit({
        kind: "error",
        method: "connect",
        url,
        status: response.status,
        requestId,
        durationMs,
        message: err.message,
      });
      throw err;
    }
    if (response.status === 400) {
      const err = statusFailure("connect", response, parseBody(await response.text()), requestId);
      this.emit({ kind: "error", method: "connect", url, status: 400, requestId, durationMs, message: err.message });
      throw err;
    }
    if (!response.ok && response.status >= 500) {
      const err = new ConnectionError(
        `Server error from ${this.endpoint}: ${response.status} ${response.statusText}`,
        { requestId },
      );
      this.emit({
        kind: "error",
        method: "connect",
        url,
        status: response.status,
        requestId,
        durationMs,
        message: err.message,
      });
      throw err;
    }
    this.emit({
      kind: "response",
      method: "connect",
      url,
      status: response.status,
      requestId,
      durationMs,
    });
  }

  async close(): Promise<void> {}

  async request<T>(method: string, params: Record<string, unknown>): Promise<T> {
    const entry = ROUTES[method];
    if (!entry) {
      throw new NotSupportedError(
        `Method '${method}' is not implemented by RestTransport. ` +
          `Use BridgeTransport for full TCK conformance, or call a hosted-native method.`,
      );
    }
    if (entry === "noop") return undefined as T;
    if (entry === "unsupported") {
      throw new NotSupportedError(
        `Method '${method}' has no equivalent in the hosted Neo4j Agent Memory REST API. ` +
          `It is supported by BridgeTransport only.`,
      );
    }

    let callParams: Params = params ?? {};
    const route = scoped(entry, callParams);
    const missing = missingParam(route, callParams);
    if (missing) {
      throw new ValidationError(`Method '${method}' needs '${missing}' on the REST transport: NAMS requires it.`);
    }
    const unserved = outOfRange(route, callParams);
    if (unserved) {
      const [param, [min, max]] = unserved;
      throw new ValidationError(
        `Method '${method}' takes '${param}' from ${min} to ${max} on the REST transport: NAMS serves no other.`,
      );
    }
    const requested = callParams["limit"];
    if (route.pageLimit && requested !== undefined && requested !== null) {
      callParams = { ...callParams, limit: Math.min(Number(requested), route.pageLimit.max) };
    }
    let raw: unknown;
    try {
      raw = route.paginate
        ? await this.collectPages(method, route, route.paginate, callParams)
        : await this.dispatch(method, route, callParams);
    } catch (error) {
      if (route.notFoundIsNull && error instanceof TransportError && error.statusCode === 404) return null as T;
      throw error;
    }
    const result =
      raw === undefined || route.result === undefined
        ? raw
        : typeof route.result === "function"
          ? route.result(raw, callParams)
          : isRecord(raw)
            ? read(raw, route.result)
            : raw;
    const next = route.followedBy?.(callParams, result);
    return next ? this.request<T>(next[0], next[1]) : (result as T);
  }

  /**
   * Follow `next_cursor` until `limit` items are collected or the service has
   * no more (an empty `next_cursor`, or an empty page), and return the items
   * in one envelope.
   */
  private async collectPages(
    method: string,
    route: RestRoute,
    paginate: NonNullable<RestRoute["paginate"]>,
    params: Params,
  ): Promise<Record<string, unknown>> {
    const { items: key, pageSize, defaultTotal } = paginate;
    const requested = params["limit"];
    const total =
      requested === undefined || requested === null ? defaultTotal : Number(requested);
    const collected: unknown[] = [];
    let cursor: string | undefined;
    while (collected.length < total) {
      const page = (await this.dispatch(method, route, {
        ...params,
        limit: Math.min(total - collected.length, pageSize),
        cursor,
      })) as Record<string, unknown> | undefined;
      const pageItems = (page?.[key] as unknown[] | undefined) ?? [];
      collected.push(...pageItems);
      const next = page?.["next_cursor"];
      cursor = typeof next === "string" && next ? next : undefined;
      if (!cursor || pageItems.length === 0) break;
    }
    return { [key]: collected.slice(0, total) };
  }

  /** One call, with its retries: the parsed NAMS body, or undefined when there is none. */
  private async dispatch(method: string, route: RestRoute, params: Params): Promise<unknown> {
    let path = route.path;
    for (const [param, placeholder] of Object.entries(route.pathParams ?? {})) {
      const v = params[param];
      if (v === undefined || v === null || v === "") {
        throw new TransportError(
          `Missing required path parameter '${param}' for method '${method}'`,
          400,
          params,
        );
      }
      path = path.replace(`{${placeholder as string}}`, encodeURIComponent(String(v)));
    }

    const queryEntries = Object.entries(send(params, route.query ?? {}));
    const query = queryEntries.length
      ? "?" + queryEntries.map(([k, v]) => `${k}=${encodeURIComponent(String(v))}`).join("&")
      : "";

    let body: string | undefined;
    if (typeof route.body === "function") body = JSON.stringify(route.body(params));
    else if (route.body) body = JSON.stringify(send(params, route.body));

    const url = `${this.endpoint}${path}${query}`;
    for (let retries = 0; ; retries++) {
      try {
        return await this.attempt(method, route, url, body);
      } catch (error) {
        const wait = retries < this.maxRetries ? retryWait(error, route.method, retries, this.maxRetryWait) : undefined;
        if (wait === undefined) throw error;
        await sleep(wait, this.signal);
      }
    }
  }

  /** One HTTP attempt: the parsed body, or the typed failure. */
  private async attempt(method: string, route: RestRoute, url: string, body: string | undefined): Promise<unknown> {
    const start = nowMs();
    this.emit({ kind: "request", method, url, httpMethod: route.method });
    const timeout = Math.max(this.timeout, route.minTimeout ?? 0);
    let response: Response;
    try {
      response = await fetch(url, {
        method: route.method,
        headers: await this.buildHeaders(body !== undefined, !route.accountLevel),
        body,
        signal: this.signal
          ? AbortSignal.any([this.signal, AbortSignal.timeout(timeout)])
          : AbortSignal.timeout(timeout),
      });
    } catch (error) {
      const durationMs = nowMs() - start;
      if (error instanceof TypeError) {
        const err = new ConnectionError(
          `Request to ${url} failed: ${(error as Error).message}`,
          { cause: error },
        );
        this.emit({ kind: "error", method, url, durationMs, message: err.message });
        throw err;
      }
      throw error;
    }

    const requestId = extractRequestId(response.headers);
    const durationMs = nowMs() - start;

    if (response.status === 401 || response.status === 403) {
      const Type = response.status === 403 ? ForbiddenError : AuthenticationError;
      const responseBody = parseBody(await response.text());
      const { code, said } = codeAndText(responseBody);
      const err = new Type(failedMessage(method, response.status, code, said), {
        requestId,
        statusCode: response.status,
        responseBody,
      });
      this.emit({
        kind: "error",
        method,
        url,
        status: response.status,
        requestId,
        durationMs,
        message: err.message,
      });
      throw err;
    }

    if (response.status === 204) {
      this.emit({ kind: "response", method, url, status: 204, requestId, durationMs });
      return undefined;
    }

    if (response.ok && route.binary) {
      const bytes = new Uint8Array(await response.arrayBuffer());
      this.emit({ kind: "response", method, url, status: response.status, requestId, durationMs });
      return bytes;
    }

    const text = await response.text();

    if (!response.ok) {
      const err = statusFailure(method, response, parseBody(text), requestId);
      this.emit({
        kind: "error",
        method,
        url,
        status: response.status,
        requestId,
        durationMs,
        message: err.message,
      });
      throw err;
    }

    this.emit({ kind: "response", method, url, status: response.status, requestId, durationMs });

    return text ? (JSON.parse(text) as unknown) : undefined;
  }

  private emit(event: Parameters<Logger>[0]): void {
    if (!this.logger) return;
    try {
      this.logger(event);
    } catch {
      // Logger errors must never propagate.
    }
  }

  private async buildHeaders(includeContentType = false, inWorkspace = true): Promise<Record<string, string>> {
    const headers: Record<string, string> = {};
    const canSendUserAgent = supportsUserAgentHeader();
    for (const [key, value] of Object.entries(this.headers)) {
      if (key.toLowerCase() === "user-agent" && !canSendUserAgent) continue;
      headers[key] = value;
    }
    if (inWorkspace && this.workspaceId && !Object.keys(headers).some((key) => key.toLowerCase() === "x-workspace-id")) {
      headers["X-Workspace-Id"] = this.workspaceId;
    }
    if (canSendUserAgent && !Object.keys(headers).some((key) => key.toLowerCase() === "user-agent")) {
      headers["User-Agent"] = defaultUserAgent();
    }
    if (includeContentType) headers["Content-Type"] = "application/json";
    const token = this.tokenProvider ? await this.tokenProvider() : this.apiKey;
    if (token) headers["Authorization"] = `Bearer ${token}`;
    return headers;
  }
}
