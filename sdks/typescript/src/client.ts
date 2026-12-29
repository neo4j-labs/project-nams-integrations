/**
 * MemoryClient — root entry point for all memory operations.
 *
 * Zero-config form (Node, Bun, Deno):
 *
 *     const client = new MemoryClient();
 *
 * reads MEMORY_API_KEY, MEMORY_ENDPOINT and MEMORY_WORKSPACE_ID from the
 * environment, and calls https://memory.neo4jlabs.com/v1 when MEMORY_ENDPOINT
 * is absent or blank.
 *
 * Edge runtimes (Cloudflare Workers, Vercel Edge) read env from the request
 * handler scope, not module init, so pass apiKey explicitly, and endpoint for
 * another service than the hosted one:
 *
 *     const client = new MemoryClient({
 *       apiKey: env.MEMORY_API_KEY,
 *       endpoint: env.MEMORY_ENDPOINT,
 *     });
 *
 * The first request triggers the auth probe automatically; calling
 * `connect()` upfront is supported but optional.
 */

import { AuthClient } from "./auth/index.js";
import { ValidationError } from "./errors.js";
import { LongTermMemory } from "./long-term/index.js";
import { OntologyClient } from "./ontology/index.js";
import { QueryConsole } from "./query/index.js";
import { ReasoningMemory } from "./reasoning/index.js";
import { ShortTermMemory } from "./short-term/index.js";
import { ReviewsClient } from "./reviews/index.js";
import { SkillsClient } from "./skills/index.js";
import { WorkspaceClient } from "./workspace/index.js";
import { BridgeTransport } from "./transport/bridge.js";
import type { Transport } from "./transport/index.js";
import { RestTransport } from "./transport/rest.js";
import type { MemoryClientOptions, UserMemoryCounts, UserMemoryDeletion } from "./types.js";
import { userParam } from "./user-id.js";

const DEFAULT_ENDPOINT = "https://memory.neo4jlabs.com/v1";

export class MemoryClient {
  /** Short-term (conversational) memory operations. */
  readonly shortTerm: ShortTermMemory;

  /** Long-term (entity / preference / fact / graph) memory operations. */
  readonly longTerm: LongTermMemory;

  /** Reasoning (trace / step / tool call / provenance) memory operations. */
  readonly reasoning: ReasoningMemory;

  /** Read-only Cypher query console (hosted service only). */
  readonly query: QueryConsole;

  /** API-key & OAuth management (hosted service only). */
  readonly auth: AuthClient;

  /** Ontology lifecycle — typed domain schemas (hosted service only). */
  readonly ontology: OntologyClient;

  /** The entity-resolution review queue (hosted service only). */
  readonly reviews: ReviewsClient;

  /** Skills distilled from the workspace's memory (hosted service only). */
  readonly skills: SkillsClient;

  /** Workspace administration: workspaces, members, database and settings (hosted service only). */
  readonly workspace: WorkspaceClient;

  private readonly transport: Transport;

  constructor(options?: MemoryClientOptions);
  constructor(transport: Transport);
  constructor(optionsOrTransport: MemoryClientOptions | Transport = {}) {
    if (isTransport(optionsOrTransport)) {
      this.transport = optionsOrTransport;
    } else {
      this.transport = new LazyConnectTransport(createTransport(optionsOrTransport));
    }

    this.shortTerm = new ShortTermMemory(this.transport);
    this.longTerm = new LongTermMemory(this.transport);
    this.reasoning = new ReasoningMemory(this.transport);
    this.query = new QueryConsole(this.transport);
    this.auth = new AuthClient(this.transport);
    this.ontology = new OntologyClient(this.transport);
    this.reviews = new ReviewsClient(this.transport);
    this.skills = new SkillsClient(this.transport);
    this.workspace = new WorkspaceClient(this.transport);
  }

  async connect(): Promise<void> {
    await this.transport.connect();
  }

  async close(): Promise<void> {
    await this.transport.close();
  }

  /**
   * Delete all memory of the whole workspace, for every user: conversations
   * and their messages, reasoning traces, steps and tool calls, entities with
   * their aliases, relationships and feedback, and skills. The ontology,
   * settings, members and API keys stay. NAMS requires the `memory:write` and
   * `entities:write` scopes.
   *
   * NAMS deletes in batches and answers `incomplete` when it runs out of time,
   * so the call is sent again until NAMS answers `deleted`. Each round can
   * take up to about a minute, so on REST its request times out after 60
   * seconds, or after the client's `timeout` when that is longer.
   */
  async clearAllData(): Promise<void> {
    let reply: { status?: string } | undefined;
    do {
      reply = await this.transport.request<{ status?: string } | undefined>("clear_all_data", {});
    } while (reply?.status === "incomplete");
  }

  /**
   * Delete everything stored for one user: the conversations created with
   * `userId`, with everything they own, and the entities in that user's
   * memory, with their aliases and relationships. Shared entities and other
   * users' memory stay. NAMS requires the `memory:write` and `entities:write`
   * scopes. REST only.
   *
   * NAMS deletes in batches and answers `incomplete` when it runs out of time,
   * so the call is sent again until NAMS answers `deleted`, and the result
   * counts what every call deleted. Each round can take up to about a minute,
   * so its request times out after 60 seconds, or after the client's
   * `timeout` when that is longer.
   */
  async deleteUserMemory(userId: string): Promise<UserMemoryDeletion> {
    const deleted: UserMemoryCounts = {
      conversations: 0,
      messages: 0,
      entities: 0,
      relationships: 0,
      aliases: 0,
      observations: 0,
      reflections: 0,
      reasoningTraces: 0,
      agentSteps: 0,
      toolCalls: 0,
    };
    let reply: WireUserMemoryDeletion | undefined;
    do {
      reply = await this.transport.request<WireUserMemoryDeletion | undefined>("delete_user_memory", {
        user_id: userParam("deleteUserMemory", userId),
      });
      for (const kind of Object.keys(deleted) as (keyof UserMemoryCounts)[]) {
        const count = reply?.deleted?.[kind];
        if (typeof count === "number") deleted[kind] += count;
      }
    } while (reply?.status === "incomplete");
    return { userId: reply?.user_id ?? userId, deleted };
  }
}

interface WireUserMemoryDeletion {
  user_id?: string;
  status?: string;
  deleted?: Record<string, unknown>;
}

function isTransport(obj: unknown): obj is Transport {
  return (
    typeof obj === "object" &&
    obj !== null &&
    "request" in obj &&
    typeof (obj as Transport).request === "function"
  );
}

function pickTransport(endpoint: string, mode: MemoryClientOptions["transport"]): "bridge" | "rest" {
  if (mode === "bridge" || mode === "rest") return mode;
  // Auto: REST if the endpoint path contains /vN (the canonical hosted root).
  return /\/v\d+\b/.test(endpoint) ? "rest" : "bridge";
}

/**
 * Resolve the endpoint from explicit option or MEMORY_ENDPOINT env var, where
 * a blank variable counts as not set.
 *
 * An explicit empty string does NOT fall through, so a caller's unset value
 * never sends an API key to another service.
 */
function resolveEndpoint(option: string | undefined): string | undefined {
  if (typeof process === "undefined" || !process.env) return option;
  return option ?? (process.env.MEMORY_ENDPOINT?.trim() || undefined);
}

/**
 * Resolve the API key from explicit option or MEMORY_API_KEY env var.
 *
 * Explicit `undefined` falls through to env. Explicit empty string does NOT
 * — passing `apiKey: ""` is treated as "I am intentionally unauthenticated."
 */
function resolveApiKey(option: string | undefined): string | undefined {
  if (option !== undefined) return option;
  if (typeof process === "undefined" || !process.env) return undefined;
  return process.env.MEMORY_API_KEY;
}

/**
 * Resolve the workspace id from explicit option or MEMORY_WORKSPACE_ID env var.
 * Mirrors {@link resolveApiKey}.
 */
function resolveWorkspaceId(option: string | undefined): string | undefined {
  if (option !== undefined) return option;
  if (typeof process === "undefined" || !process.env) return undefined;
  return process.env.MEMORY_WORKSPACE_ID;
}

function createTransport(options: MemoryClientOptions): Transport {
  const endpoint = resolveEndpoint(options.endpoint);
  const apiKey = resolveApiKey(options.apiKey);
  const headers = options.headers;

  const choice = pickTransport(endpoint ?? DEFAULT_ENDPOINT, options.transport);
  if (choice === "rest") {
    return new RestTransport({
      endpoint: endpoint ?? DEFAULT_ENDPOINT,
      apiKey,
      tokenProvider: options.tokenProvider,
      timeout: options.timeout,
      maxRetries: options.maxRetries,
      maxRetryWait: options.maxRetryWait,
      signal: options.signal,
      headers,
      workspaceId: resolveWorkspaceId(options.workspaceId),
      logger: options.logger,
    });
  }
  if (!endpoint) {
    throw new ValidationError("endpoint must be provided for bridge transport.");
  }
  return new BridgeTransport({
    endpoint,
    apiKey,
    timeout: options.timeout,
    headers,
    logger: options.logger,
  });
}

/**
 * Wraps a Transport so requests are issued without an upfront connectivity
 * probe — the first real request becomes the de facto health check. An
 * explicit `connect()` still triggers the inner connect (and is idempotent
 * across concurrent callers), letting apps that prefer fail-fast at startup
 * opt in.
 */
class LazyConnectTransport implements Transport {
  private connectPromise: Promise<void> | null = null;

  constructor(public readonly inner: Transport) {}

  async request<T>(method: string, params: Record<string, unknown>): Promise<T> {
    return this.inner.request<T>(method, params);
  }

  async connect(): Promise<void> {
    if (!this.connectPromise) {
      this.connectPromise = this.inner.connect().catch((err) => {
        this.connectPromise = null;
        throw err;
      });
    }
    return this.connectPromise;
  }

  async close(): Promise<void> {
    return this.inner.close();
  }
}
