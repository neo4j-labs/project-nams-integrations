/**
 * Contract-test harness: validates captured REST requests, and response
 * bodies, against the pinned spec (`contract/nams-openapi.json`).
 */

import { createServer, type IncomingMessage, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { join } from "node:path";
import { OpenAPIBackend, type Request as OpenApiRequest } from "openapi-backend";

export const CONTRACT_DIR = fileURLToPath(new URL("../../../../contract/", import.meta.url));

type Json = Record<string, unknown>;
const HTTP_METHODS = ["get", "put", "post", "delete", "options", "head", "patch", "trace"];

/**
 * The spec as openapi-backend validates it. An object schema that lists
 * properties and sets no additionalProperties is made closed: NAMS decodes
 * request bodies strictly, and the spec cannot say so. An exclusive bound,
 * which OpenAPI 3.0 writes as `exclusiveMinimum: true` beside `minimum`, is
 * written as JSON Schema draft-07 writes it, the bound itself, because
 * openapi-backend checks the spec and validates with draft-07.
 */
export function forValidator(spec: Json): Json {
  const copy = structuredClone(spec);
  const convert = (schema: unknown): void => {
    if (!schema || typeof schema !== "object") return;
    const s = schema as Json;
    for (const [exclusive, bound] of [
      ["exclusiveMinimum", "minimum"],
      ["exclusiveMaximum", "maximum"],
    ] as const) {
      if (s[exclusive] === true) {
        s[exclusive] = s[bound];
        delete s[bound];
      } else if (s[exclusive] === false) {
        delete s[exclusive];
      }
    }
    if (s["properties"] && typeof s["properties"] === "object") {
      if (s["additionalProperties"] === undefined) s["additionalProperties"] = false;
      Object.values(s["properties"] as Json).forEach(convert);
    }
    if (s["additionalProperties"] && typeof s["additionalProperties"] === "object") convert(s["additionalProperties"]);
    convert(s["items"]);
    for (const key of ["allOf", "oneOf", "anyOf"]) ((s[key] as unknown[]) ?? []).forEach(convert);
  };
  const components = (copy["components"] as Json | undefined)?.["schemas"] as Json | undefined;
  Object.values(components ?? {}).forEach(convert);
  for (const item of Object.values(copy["paths"] as Json)) {
    for (const [method, operation] of Object.entries(item as Json)) {
      if (!HTTP_METHODS.includes(method)) continue;
      const op = operation as Json;
      for (const parameter of (op["parameters"] as Json[]) ?? []) convert(parameter["schema"]);
      const bodies = [op["requestBody"], ...Object.values((op["responses"] as Json) ?? {})];
      for (const body of bodies) {
        for (const media of Object.values(((body as Json | undefined)?.["content"] as Json) ?? {})) {
          convert((media as Json)["schema"]);
        }
      }
    }
  }
  return copy;
}

export interface CapturedRequest {
  method: string;
  path: string;
  query: Record<string, string>;
  headers: Record<string, string>;
  body?: unknown;
}

export interface Fixture {
  operation: string;
  status: number;
  body: unknown;
}

export class Contract {
  private constructor(
    private readonly api: OpenAPIBackend,
    private readonly spec: Json,
  ) {}

  static async load(spec: Json = JSON.parse(readFileSync(join(CONTRACT_DIR, "nams-openapi.json"), "utf8"))): Promise<Contract> {
    const validated = forValidator(spec);
    // The spec has no operationId; openapi-backend needs one to validate.
    for (const [path, item] of Object.entries(validated["paths"] as Json)) {
      for (const [method, operation] of Object.entries(item as Json)) {
        if (HTTP_METHODS.includes(method)) (operation as Json)["operationId"] = `${method.toUpperCase()} ${path}`;
      }
    }
    const api = new OpenAPIBackend({
      definition: validated as never,
      quick: false,
      validate: true,
      ajvOpts: { strict: false, formats: { float64: true, binary: true } },
    });
    await api.init();
    return new Contract(api, spec);
  }

  /** The operation (`METHOD /path`) that a request matches, or undefined. */
  operationOf(request: CapturedRequest): string | undefined {
    return this.api.matchOperation(toOpenApi(request))?.operationId;
  }

  /** The ways a request breaks the spec: an empty list when it matches. */
  validateRequest(request: CapturedRequest): string[] {
    const operation = this.api.matchOperation(toOpenApi(request));
    if (!operation) return [`${request.method} ${request.path}: no operation of the pinned spec matches`];
    const errors: string[] = [];
    const result = this.api.validateRequest(toOpenApi(request), operation);
    for (const error of result.errors ?? []) {
      errors.push(`${error.instancePath || "/"} ${error.message}${error.params ? ` ${JSON.stringify(error.params)}` : ""}`);
    }
    if (!this.satisfiesSecurity(operation.security as Json[] | undefined, request.headers)) {
      errors.push("the Authorization header that the operation's security requires is missing");
    }
    if (request.body !== undefined && !operation.requestBody) {
      errors.push(`${operation.operationId} declares no request body`);
    }
    return errors;
  }

  /** Whether the headers carry each apiKey header of one of the operation's security requirements. */
  private satisfiesSecurity(security: Json[] | undefined, headers: Record<string, string>): boolean {
    const requirements = security ?? (this.spec["security"] as Json[] | undefined);
    if (!requirements || requirements.length === 0) return true;
    const schemes = ((this.spec["components"] as Json)["securitySchemes"] ?? {}) as Record<string, Json>;
    const present = new Set(Object.keys(headers).map((name) => name.toLowerCase()));
    return requirements.some((requirement) =>
      Object.keys(requirement).every((name) => {
        const scheme = schemes[name];
        if (scheme?.["type"] !== "apiKey" || scheme["in"] !== "header") return true;
        return present.has(String(scheme["name"]).toLowerCase());
      }),
    );
  }

  /** The ways a response body breaks the schema of one status of an operation. */
  validateResponse(operationId: string, status: number, body: unknown): string[] {
    const operation = this.api.getOperation(operationId);
    if (!operation) return [`the pinned spec has no ${operationId}`];
    const declared = (operation.responses as Json | undefined)?.[String(status)] as Json | undefined;
    if (!declared) return [`${operationId} declares no ${status} response`];
    if (!declared["content"]) return body == null ? [] : [`${operationId} ${status} declares no body`];
    const result = this.api.validateResponse(body, operation, status);
    return (result.errors ?? []).map((error) => `${error.instancePath || "/"} ${error.message}`);
  }
}

function toOpenApi(request: CapturedRequest): OpenApiRequest {
  return {
    method: request.method,
    path: request.path,
    query: request.query,
    headers: request.headers,
    body: request.body,
  };
}

export function fixtureName(operation: string): string {
  const [method, path] = operation.split(" ") as [string, string];
  return `${method.toLowerCase()}${path.replace(/[{}]/g, "").replace(/\//g, "-")}.json`;
}

export function fixture(operation: string): Fixture {
  return JSON.parse(readFileSync(join(CONTRACT_DIR, "fixtures", fixtureName(operation)), "utf8")) as Fixture;
}

/**
 * The methods that coverage.json maps for a language, each with its operation.
 * A method that sends two operations has one entry for each, named
 * `method (OPERATION)`.
 */
export function coverage(language: string): Map<string, string> {
  const manifest = JSON.parse(readFileSync(join(CONTRACT_DIR, "coverage.json"), "utf8")) as Record<string, Json>;
  const byMethod = new Map<string, string[]>();
  for (const [operation, entry] of Object.entries(manifest)) {
    const method = entry[language];
    if (typeof method === "string" && method !== "pending") byMethod.set(method, [...(byMethod.get(method) ?? []), operation]);
  }
  const tests = new Map<string, string>();
  for (const [method, operations] of byMethod) {
    for (const operation of operations) tests.set(operations.length === 1 ? method : `${method} (${operation})`, operation);
  }
  return tests;
}

/**
 * A local NAMS stand-in: captures each request, and answers it with the
 * fixture of the operation it matches (404 when there is none).
 */
export class Stub {
  readonly requests: CapturedRequest[] = [];
  private next: Fixture | undefined;
  private constructor(
    private readonly server: Server,
    readonly url: string,
  ) {}

  static async start(contract: Contract): Promise<Stub> {
    let stub: Stub | undefined;
    const server = createServer((req, res) => {
      void read(req).then((captured) => {
        stub!.requests.push(captured);
        const operation = contract.operationOf(captured);
        let reply: Fixture | undefined = stub!.next;
        stub!.next = undefined;
        try {
          reply ??= operation ? fixture(operation) : undefined;
        } catch {
          reply = undefined;
        }
        if (!reply) {
          res.writeHead(404, { "Content-Type": "application/json" }).end('{"error":"no fixture"}');
          return;
        }
        if (reply.body == null) {
          res.writeHead(reply.status).end();
          return;
        }
        res.writeHead(reply.status, { "Content-Type": "application/json" }).end(JSON.stringify(reply.body));
      });
    });
    await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
    const { port } = server.address() as AddressInfo;
    stub = new Stub(server, `http://127.0.0.1:${port}`);
    return stub;
  }

  reset(): void {
    this.requests.length = 0;
    this.next = undefined;
  }

  /** Answers the next request with `body` and `status` instead of the operation's fixture. */
  replyOnce(status: number, body: unknown): void {
    this.next = { operation: "", status, body };
  }

  async stop(): Promise<void> {
    await new Promise<void>((resolve) => this.server.close(() => resolve()));
  }
}

async function read(req: IncomingMessage): Promise<CapturedRequest> {
  const chunks: Buffer[] = [];
  for await (const chunk of req) chunks.push(chunk as Buffer);
  const text = Buffer.concat(chunks).toString("utf8");
  const url = new URL(req.url ?? "/", "http://stub");
  const headers: Record<string, string> = {};
  for (const [name, value] of Object.entries(req.headers)) {
    if (typeof value === "string") headers[name] = value;
  }
  return {
    method: req.method ?? "GET",
    path: url.pathname,
    query: Object.fromEntries(url.searchParams),
    headers,
    body: text ? (JSON.parse(text) as unknown) : undefined,
  };
}
