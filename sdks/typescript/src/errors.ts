/**
 * Error hierarchy for the neo4j-agent-memory TypeScript client.
 *
 * SDK errors constructed from HTTP responses carry a `requestId` when captured
 * from the response. Raw fetch, parsing, and caller-provided errors may propagate.
 */

/** Options accepted by every MemoryError subclass. @inline */
export interface MemoryErrorOptions extends ErrorOptions {
  /** Server-generated correlation id (x-request-id or equivalent). */
  requestId?: string;
}

export class MemoryError extends Error {
  /** Server-generated correlation id, when available. */
  public readonly requestId?: string;

  constructor(message: string, options?: MemoryErrorOptions) {
    super(message, options);
    this.name = "MemoryError";
    this.requestId = options?.requestId;
  }

  override toString(): string {
    const base = super.toString();
    return this.requestId ? `${base} [requestId=${this.requestId}]` : base;
  }
}

export class ConnectionError extends MemoryError {
  constructor(message: string, options?: MemoryErrorOptions) {
    super(message, options);
    this.name = "ConnectionError";
  }
}

/** Options accepted by AuthenticationError and ForbiddenError. @inline */
export interface AuthenticationErrorOptions extends MemoryErrorOptions {
  statusCode?: number;
  /** The parsed response body, or its text when it is not JSON. */
  responseBody?: unknown;
}

export class AuthenticationError extends MemoryError {
  public readonly statusCode?: number;
  /** The parsed response body, when the failure came from a response. */
  public readonly responseBody?: unknown;
  constructor(message: string, options?: AuthenticationErrorOptions) {
    super(message, options);
    this.name = "AuthenticationError";
    this.statusCode = options?.statusCode;
    this.responseBody = options?.responseBody;
  }
}

/** A 403: the credentials are valid but may not do this. */
export class ForbiddenError extends AuthenticationError {
  constructor(message: string, options?: AuthenticationErrorOptions) {
    super(message, options);
    this.name = "ForbiddenError";
  }
}

export class NotFoundError extends MemoryError {
  constructor(message: string, options?: MemoryErrorOptions) {
    super(message, options);
    this.name = "NotFoundError";
  }
}

export class ValidationError extends MemoryError {
  constructor(message: string, options?: MemoryErrorOptions) {
    super(message, options);
    this.name = "ValidationError";
  }
}

/** Options accepted by TransportError and its subclasses. @inline */
export interface TransportErrorOptions extends MemoryErrorOptions {
  /** The NAMS error code, such as `database_busy`. */
  code?: string;
  /** Seconds from the response's Retry-After header. */
  retryAfter?: number;
}

export class TransportError extends MemoryError {
  public readonly statusCode?: number;
  public readonly responseBody?: unknown;
  /** The NAMS error code, such as `database_busy`, when the response has one. */
  public readonly code?: string;
  /** Seconds the service asked the caller to wait, from a Retry-After header in seconds. */
  public readonly retryAfter?: number;

  constructor(
    message: string,
    statusCode?: number,
    responseBody?: unknown,
    options?: TransportErrorOptions,
  ) {
    super(message, options);
    this.name = "TransportError";
    this.statusCode = statusCode;
    this.responseBody = responseBody;
    this.code = options?.code;
    this.retryAfter = options?.retryAfter;
  }
}

/** A 400: the service rejected the request as sent. Client-side checks throw ValidationError instead. */
export class BadRequestError extends TransportError {
  constructor(message: string, statusCode?: number, responseBody?: unknown, options?: TransportErrorOptions) {
    super(message, statusCode, responseBody, options);
    this.name = "BadRequestError";
  }
}

/** A 400 `invalid_limit`: `max` is the largest limit the service accepts. */
export class InvalidLimitError extends BadRequestError {
  public readonly max?: number;
  constructor(
    message: string,
    statusCode?: number,
    responseBody?: unknown,
    options?: TransportErrorOptions & { max?: number },
  ) {
    super(message, statusCode, responseBody, options);
    this.name = "InvalidLimitError";
    this.max = options?.max;
  }
}

/** A 409: the workspace or the target is in a state that refuses the request. */
export class ConflictError extends TransportError {
  constructor(message: string, statusCode?: number, responseBody?: unknown, options?: TransportErrorOptions) {
    super(message, statusCode, responseBody, options);
    this.name = "ConflictError";
  }
}

/** A 422: the request is well formed but breaks a rule of the stored data. */
export class UnprocessableEntityError extends TransportError {
  constructor(message: string, statusCode?: number, responseBody?: unknown, options?: TransportErrorOptions) {
    super(message, statusCode, responseBody, options);
    this.name = "UnprocessableEntityError";
  }
}

/** A 424: the workspace's own database failed or could not be reached. */
export class ExternalDatabaseError extends TransportError {
  constructor(message: string, statusCode?: number, responseBody?: unknown, options?: TransportErrorOptions) {
    super(message, statusCode, responseBody, options);
    this.name = "ExternalDatabaseError";
  }
}

/** A 429: too many requests. */
export class RateLimitError extends TransportError {
  constructor(message: string, statusCode?: number, responseBody?: unknown, options?: TransportErrorOptions) {
    super(message, statusCode, responseBody, options);
    this.name = "RateLimitError";
  }
}

/** A 503: the service or the workspace cannot take the request now. */
export class ServiceUnavailableError extends TransportError {
  constructor(message: string, statusCode?: number, responseBody?: unknown, options?: TransportErrorOptions) {
    super(message, statusCode, responseBody, options);
    this.name = "ServiceUnavailableError";
  }
}

/** Raised when a transport cannot fulfil a method (e.g. REST has no equivalent). */
export class NotSupportedError extends MemoryError {
  constructor(message: string, options?: MemoryErrorOptions) {
    super(message, options);
    this.name = "NotSupportedError";
  }
}
