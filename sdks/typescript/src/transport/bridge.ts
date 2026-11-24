/**
 * BridgeTransport — TCK bridge protocol transport.
 *
 * Speaks the bridge wire format (POST {endpoint}/{snake_case_method}) used by
 * conformance servers and the local reference adapter. Compatible with every
 * fetch-capable runtime (Node 22+, Bun, Deno, Workers, Edge).
 */

import { AuthenticationError, ConnectionError, NotSupportedError, TransportError } from "../errors.js";
import {
  defaultUserAgent,
  extractRequestId,
  supportsUserAgentHeader,
  type Logger,
} from "../observability.js";
import type { Transport } from "./index.js";

/** Strip trailing `/` from a URL without using a polynomial regex. */
function trimTrailingSlashes(s: string): string {
  let end = s.length;
  while (end > 0 && s.charCodeAt(end - 1) === 47) end--;
  return s.slice(0, end);
}

function nowMs(): number {
  if (typeof performance !== "undefined" && typeof performance.now === "function") {
    return performance.now();
  }
  return Date.now();
}

/** Methods of the hosted REST API that the TCK bridge protocol has no method for. */
const REST_ONLY = new Set([
  "list_api_keys",
  "create_api_key",
  "revoke_api_key",
  "rotate_api_key",
  "reveal_api_key",
  "refresh_access_token",
  "delete_user_memory",
  "get_extraction_status",
  "expand_graph",
  "count_entities",
  "bulk_add_entities",
  "bulk_add_relationships",
  "search_steps",
  "link_trace_to_message",
  "get_skill_capabilities",
  "generate_skill",
  "get_skill_run",
  "list_skills",
  "get_skill",
  "review_skill",
  "publish_skill",
  "delete_skill",
  "list_published_skills",
  "download_skill",
  "verify_skill",
  "explain_skill_provenance",
  "get_skill_drift",
  "get_skill_governance",
  "preview_skill_edit",
  "commit_skill_edit",
  "extract_skill_subprocedure",
  "list_ontologies",
  "get_ontology",
  "get_ontology_version",
  "get_active_ontology",
  "clone_ontology",
  "create_ontology",
  "update_ontology",
  "activate_ontology",
  "delete_ontology",
  "import_ontology",
  "diff_ontology",
  "migrate_ontology",
  "get_ontology_migration",
  "list_pending_types",
  "map_pending_type",
  "create_workspace",
  "list_workspaces",
  "get_workspace",
  "rename_workspace",
  "delete_workspace",
  "provision_workspace",
  "reprovision_workspace",
  "list_workspace_archives",
  "list_workspace_members",
  "invite_workspace_member",
  "remove_workspace_member",
  "list_workspace_invitations",
  "revoke_workspace_invitation",
  "list_my_invitations",
  "accept_invitation",
  "decline_invitation",
  "leave_workspace",
  "get_workspace_database",
  "switch_workspace_database",
  "test_workspace_database_connection",
  "reveal_workspace_database_credentials",
  "get_resolution_config",
  "set_resolution_config",
  "get_relations_config",
  "set_relations_config",
  "list_reviews",
  "get_review_stats",
  "decide_review",
  "reopen_review",
]);

/** The only bridge method that the TCK bridge protocol gives a user. */
const TAKES_USER = "create_conversation";

/** Params that only NAMS takes: the TCK bridge protocol has no field for them in these methods. */
const REST_ONLY_PARAMS: Readonly<Record<string, readonly string[]>> = {
  list_conversations: ["cursor"],
  delete_conversation: ["purge"],
  add_entity: ["properties"],
  search_entities: ["type"],
  get_entity_by_name: ["type"],
  get_related_entities: ["limit"],
  list_entities: ["sort", "order", "cursor", "from", "to"],
  get_entity_graph: ["limit", "type", "from", "to"],
  add_relationship: ["confidence"],
  start_trace: ["metadata", "triggered_by_message_id"],
  record_step: ["trace_id", "metadata"],
  record_tool_call: ["message_id", "touched_entity_ids"],
  complete_trace: ["error_kind", "metrics", "related_entity_ids"],
  list_traces: ["offset"],
  get_similar_traces: ["min_score", "session_id"],
  cypher_query: ["offset"],
};

export interface BridgeTransportOptions {
  /** Base URL of the bridge endpoint (no trailing /v1). */
  endpoint: string;

  /** API key for Bearer auth. Optional for local bridge servers. */
  apiKey?: string;

  /** Request timeout in milliseconds. Default: 30000. */
  timeout?: number;

  /** Additional headers to include in every request. */
  headers?: Record<string, string>;

  /** Per-request logger. */
  logger?: Logger;
}

export class BridgeTransport implements Transport {
  private readonly endpoint: string;
  private readonly apiKey?: string;
  private readonly timeout: number;
  private readonly headers: Record<string, string>;
  private readonly logger?: Logger;

  constructor(options: BridgeTransportOptions) {
    this.endpoint = trimTrailingSlashes(options.endpoint);
    this.apiKey = options.apiKey;
    this.timeout = options.timeout ?? 30_000;
    this.headers = options.headers ?? {};
    this.logger = options.logger;
  }

  async connect(): Promise<void> {
    const url = `${this.endpoint}/setup`;
    const start = nowMs();
    this.emit({ kind: "request", method: "connect", url, httpMethod: "POST" });
    let response: Response;
    try {
      response = await fetch(url, {
        method: "POST",
        headers: this.buildHeaders(),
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
      const err = new AuthenticationError(
        `Authentication failed: ${response.status} ${response.statusText}`,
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
    if (REST_ONLY.has(method)) {
      throw new NotSupportedError(`Method '${method}' is not supported by BridgeTransport: it is REST-only.`);
    }
    if (method !== TAKES_USER && params["user_id"] !== undefined && params["user_id"] !== null) {
      throw new NotSupportedError(`Method '${method}' takes no user on BridgeTransport: a user is REST-only.`);
    }
    const restOnlyParam = REST_ONLY_PARAMS[method]?.find((param) => params[param] !== undefined && params[param] !== null);
    if (restOnlyParam) {
      throw new NotSupportedError(`Method '${method}' takes no '${restOnlyParam}' on BridgeTransport: it is REST-only.`);
    }
    const url = `${this.endpoint}/${method}`;

    const body: Record<string, unknown> = {};
    for (const [key, value] of Object.entries(params)) {
      if (value !== undefined && value !== null) {
        body[key] = value;
      }
    }

    const start = nowMs();
    this.emit({ kind: "request", method, url, httpMethod: "POST" });
    let response: Response;
    try {
      response = await fetch(url, {
        method: "POST",
        headers: this.buildHeaders(),
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(this.timeout),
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
      const err = new AuthenticationError(
        `Authentication failed: ${response.status} ${response.statusText}`,
        { requestId, statusCode: response.status },
      );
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
      return undefined as T;
    }

    const text = await response.text();

    if (!response.ok) {
      let errorBody: unknown;
      try {
        errorBody = JSON.parse(text);
      } catch {
        errorBody = text;
      }
      const errorMessage =
        typeof errorBody === "object" && errorBody !== null && "error" in errorBody
          ? String((errorBody as Record<string, unknown>)["error"])
          : `HTTP ${response.status}`;
      const err = new TransportError(
        `${method} failed: ${errorMessage}`,
        response.status,
        errorBody,
        { requestId },
      );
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

    if (!text) return undefined as T;
    return JSON.parse(text) as T;
  }

  private emit(event: Parameters<Logger>[0]): void {
    if (!this.logger) return;
    try {
      this.logger(event);
    } catch {
      // Logger errors must never propagate.
    }
  }

  private buildHeaders(): Record<string, string> {
    const headers: Record<string, string> = { "Content-Type": "application/json" };
    const canSendUserAgent = supportsUserAgentHeader();
    for (const [key, value] of Object.entries(this.headers)) {
      if (key.toLowerCase() === "user-agent" && !canSendUserAgent) continue;
      headers[key] = value;
    }
    if (canSendUserAgent && !Object.keys(headers).some((key) => key.toLowerCase() === "user-agent")) {
      headers["User-Agent"] = defaultUserAgent();
    }
    if (this.apiKey) {
      headers["Authorization"] = `Bearer ${this.apiKey}`;
    }
    return headers;
  }
}
