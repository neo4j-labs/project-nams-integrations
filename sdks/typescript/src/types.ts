/**
 * Core type definitions for neo4j-agent-memory TypeScript client.
 *
 * Canonical types use camelCase. Wire format depends on transport:
 *   - BridgeTransport: snake_case JSON
 *   - RestTransport: camelCase JSON (matches the hosted service)
 *
 * Sub-clients translate between wire and canonical forms.
 */

// ---------------------------------------------------------------------------
// Enums
// ---------------------------------------------------------------------------

export type MessageRole = "user" | "assistant" | "system";

export type ToolCallStatus =
  | "pending"
  | "success"
  | "failure"
  | "error"
  | "timeout"
  | "cancelled";

// ---------------------------------------------------------------------------
// Short-Term Memory Types
// ---------------------------------------------------------------------------

export interface Message {
  id: string;
  role: MessageRole;
  content: string;
  timestamp: string;
  embedding?: number[];
  metadata: Record<string, string>;
  score?: number;
  conversationId?: string;
}

export interface Conversation {
  id: string;
  /** Bridge protocol session identifier (free-form string). */
  sessionId: string;
  messages: Message[];
  /** Hosted service: message count when returned by list/metadata endpoints. */
  messageCount?: number;
  title?: string;
  createdAt: string;
  updatedAt?: string;
  /** Hosted service: workspace owning this conversation. */
  workspaceId?: string;
  /** Hosted service: user the conversation belongs to. */
  userId?: string;
  metadata?: Record<string, string>;
  /**
   * `getConversation` over REST: NAMS returned as many messages as the limit
   * (50 when none is given), so older messages may exist. NAMS returns only
   * the newest 200 messages of a conversation. Absent on the bridge transport.
   */
  truncated?: boolean;
}

/** One page of `shortTerm.listConversations`. */
export interface ConversationPage {
  conversations: Conversation[];
  /** Pass as `cursor` to read the next page; absent when there are no more. */
  nextCursor?: string;
}

export interface SessionInfo {
  sessionId: string;
  messageCount: number;
  createdAt: string;
  updatedAt?: string;
}

/** A 3-tier conversational context window — hosted service. */
export interface ConversationContext {
  reflections: Reflection[];
  observations: Observation[];
  recentMessages: Message[];
}

export interface Observation {
  id: string;
  conversationId: string;
  content: string;
  /** Bridge protocol only: the hosted service sends no window. */
  windowStart?: string;
  /** Bridge protocol only: the hosted service sends no window. */
  windowEnd?: string;
  /** Hosted service: the messages the observation was made from. */
  sourceMsgIds?: string[];
  createdAt: string;
}

export interface Reflection {
  id: string;
  conversationId: string;
  content: string;
  /** Hosted service: the observations the reflection was made from. */
  sourceObsIds?: string[];
  /** Hosted service: the reflection that replaced this one, when one has. */
  supersededById?: string;
  createdAt: string;
}

// ---------------------------------------------------------------------------
// Long-Term Memory Types
// ---------------------------------------------------------------------------

/** Bridge taxonomy. */
export type EntityType = "PERSON" | "ORGANIZATION" | "LOCATION" | "EVENT" | "OBJECT";

/** Hosted-service entity taxonomy. */
export type HostedEntityType =
  | "person"
  | "organization"
  | "location"
  | "concept"
  | "tool"
  | "custom";

export interface Entity {
  id: string;
  name: string;
  type: string;
  subtype?: string;
  description?: string;
  embedding?: number[];
  canonicalName?: string;
  createdAt: string;
  /** Hosted service. */
  updatedAt?: string;
  /** Hosted service: confidence score (0-1). */
  confidence?: number;
  /** Hosted service: which extraction stage produced the entity. */
  sourceStage?: string;
  /** Hosted service: relationships referenced by getEntity. */
  relationships?: EntityRelationshipRef[];
  /** Hosted service: the user whose memory holds the entity; absent when shared. */
  userId?: string;
  metadata?: Record<string, unknown>;
  /** Hosted service: set by addEntity when NAMS merged the entity it sent onto an existing one. */
  resolution?: EntityResolution;
}

/** How NAMS resolved the name that addEntity sent. */
export interface EntityResolution {
  /** NAMS's resolution, `"merged"`. */
  outcome: string;
  /** The id of the existing entity. */
  mergedInto: string;
  /** The confidence of the match, when NAMS sends one. */
  confidence?: number;
}

export interface EntityRelationshipRef {
  id: string;
  type: string;
  /**
   * Hosted service: `"out"` is (entity)-[type]->(target) and `"in"` is
   * (target)-[type]->(entity). The `target*` fields always describe the other entity.
   */
  direction?: "out" | "in";
  targetId: string;
  targetName?: string;
  targetType?: string;
  confidence?: number;
  predicate?: string;
  properties?: Record<string, unknown>;
}

export interface EntityHistory {
  entityId: string;
  mentions: EntityMention[];
}

export interface EntityMention {
  conversationId: string;
  messageId?: string;
  content: string;
  timestamp: string;
}

export interface EntityGraphNode {
  id: string;
  name: string;
  type: string;
}

export interface EntityGraphEdge {
  id: string;
  source: string;
  target: string;
  type: string;
}

export interface EntityGraph {
  nodes: EntityGraphNode[];
  edges: EntityGraphEdge[];
  /**
   * NAMS returned as many nodes as the limit (250 when none is given), so the
   * graph may have more: narrow it by type or time to see the rest. Absent on
   * the bridge transport.
   */
  truncated?: boolean;
}

/** One page of `longTerm.listEntities`. */
export interface EntityPage {
  entities: Entity[];
  /**
   * Pass as `cursor` to read the next page; absent when there are no more.
   * NAMS sets it whenever the page is full, so the page after a full last one
   * is empty. Absent on the bridge transport.
   */
  nextCursor?: string;
}

/** An entity that `longTerm.getRelatedEntities` reached. */
export interface RelatedEntity extends Entity {
  /** The length of its shortest path from the start entity. Absent on the bridge transport. */
  hops?: number;
}

/** The result of `longTerm.getRelatedEntities`, nearest first on the hosted service. */
export interface RelatedEntityList {
  entities: RelatedEntity[];
  /** The hosted service reached more entities than the limit. Absent on the bridge transport. */
  truncated?: boolean;
}

/** The neighbourhood of a node, from `longTerm.expandGraph`. */
export interface ExpandedGraph {
  /** The new neighbours, nearest first and then most recently updated: neither the node nor `loadedIds`. */
  nodes: ExpandedNode[];
  /** Every relationship among the node, `loadedIds` and the new neighbours. */
  edges: ExpandedEdge[];
  /** The hosted service found more new neighbours than it returned: `total` is above `shown`. */
  truncated: boolean;
  /** The new neighbours that the hosted service found. */
  total: number;
  /** The new neighbours that it returned, 200 at most. */
  shown: number;
}

/** A node of any memory label: an Entity, a Message, a Conversation, a ReasoningTrace and so on. */
export interface ExpandedNode {
  id: string;
  labels: string[];
  /** The node's properties as NAMS stores them, with their keys as written. */
  properties: Record<string, unknown>;
}

export interface ExpandedEdge {
  /** Stable across calls: the same edge has the same id in every expansion. */
  id: string;
  sourceId: string;
  targetId: string;
  type: string;
  legacyType?: string;
  confidence?: number;
  method?: string;
  /** The type as the caller wrote it, when NAMS stored the relationship under its fallback type. */
  predicate?: string;
  /** The messages that the relationship was extracted from. */
  sourceMessageCount?: number;
}

/** An entity of `longTerm.bulkAddEntities`. */
export interface NewEntity {
  name: string;
  type: string;
  description?: string;
  /**
   * Typed property values, with their keys as written. String values only:
   * any other value is refused with `ValidationError`.
   */
  properties?: Record<string, string>;
  /**
   * The user whose memory the entity belongs to; it is deduplicated only
   * against that user's entities. Left out, the entity is shared. Blank is refused.
   */
  userId?: string;
}

/** What NAMS did with the entities of one `longTerm.bulkAddEntities` call. */
export interface BulkEntitiesResult {
  created: number;
  merged: number;
  reviewPending: number;
  failed: number;
  /** One outcome per entity sent, in the order sent. */
  results: BulkEntityOutcome[];
}

export interface BulkEntityOutcome {
  /** The entity's position in the list sent. */
  index: number;
  name: string;
  type: string;
  /** The entity's id; for `merged`, the id of the entity it was merged into. Absent when it failed. */
  id?: string;
  /** `created`, `merged` or `review_pending`. Absent when it failed. */
  resolution?: string;
  mergedInto?: string;
  /** For `review_pending`: the entity that NAMS queued it for review against. */
  duplicateOf?: string;
  userId?: string;
  /** Why NAMS did not write it. */
  error?: string;
}

/** A relationship of `longTerm.bulkAddRelationships`. */
export interface NewRelationship {
  sourceId: string;
  targetId: string;
  relationshipType: string;
  /**
   * From above 0 to 1; NAMS takes 1 when it is left out. One of 0 or below or
   * above 1, NaN or an infinity fails the whole call with `ValidationError`.
   */
  confidence?: number;
  properties?: Record<string, unknown>;
  /**
   * The user whose memory both entities must belong to. Left out, they must
   * still belong to the same user, or both be shared. Blank is refused.
   */
  userId?: string;
}

/** What NAMS did with the relationships of one `longTerm.bulkAddRelationships` call. */
export interface BulkRelationshipsResult {
  created: number;
  /** Relationships that already existed, and that NAMS asserted again. */
  reasserted: number;
  failed: number;
  /** One outcome per relationship sent, in the order sent. */
  results: BulkRelationshipOutcome[];
}

export interface BulkRelationshipOutcome {
  /** The relationship's position in the list sent. */
  index: number;
  sourceId: string;
  targetId: string;
  /** Absent when it failed. */
  id?: string;
  relationshipType?: string;
  /** The type as the caller wrote it, when NAMS stored the relationship under its fallback type. */
  predicate?: string;
  confidence?: number;
  /** False when NAMS asserted a relationship that already existed, or did not write it. */
  created: boolean;
  /** Why NAMS did not write it. */
  error?: string;
}

/** What `deleteUserMemory` deleted, counted over every call it sent. */
export interface UserMemoryDeletion {
  userId: string;
  deleted: UserMemoryCounts;
}

export interface UserMemoryCounts {
  conversations: number;
  messages: number;
  entities: number;
  /** Relationships between entities, not the links from an entity to the messages it was extracted from. */
  relationships: number;
  aliases: number;
  observations: number;
  reflections: number;
  reasoningTraces: number;
  agentSteps: number;
  toolCalls: number;
}

export interface EntityFeedbackResult {
  id: string;
  updated: boolean;
}

export interface EntityMergeResult {
  sourceId: string;
  targetId: string;
  status: string;
}

export interface Preference {
  id: string;
  category: string;
  preference: string;
  context?: string;
  embedding?: number[];
}

export interface Fact {
  id: string;
  subject: string;
  predicate: string;
  object: string;
  embedding?: number[];
}

export interface Relationship {
  id: string;
  sourceId: string;
  targetId: string;
  relationshipType: string;
  properties: Record<string, unknown>;
  /** The type as the caller wrote it, when NAMS stored the relationship under its fallback type. */
  predicate?: string;
  confidence?: number;
  /** False when NAMS re-asserted a relationship that already existed. */
  created?: boolean;
}

// ---------------------------------------------------------------------------
// Reasoning Memory Types
// ---------------------------------------------------------------------------

export interface ReasoningTrace {
  id: string;
  sessionId: string;
  /** The conversation's user on REST; absent for a shared conversation and on the bridge. */
  userId?: string;
  task: string;
  steps: ReasoningStep[];
  outcome?: string;
  success?: boolean;
  /** The error category the trace was completed with, such as `no_results`. */
  errorKind?: string;
  /** The metrics the trace was completed with, by the caller's names. */
  metrics?: Record<string, number>;
  metadata?: Record<string, string>;
  /** The similarity a search ranked the trace by; absent elsewhere. */
  score?: number;
  startedAt: string;
  completedAt?: string;
  updatedAt?: string;
}

/** One page of `reasoning.listTraces`. */
export interface TracePage {
  traces: ReasoningTrace[];
  /** More traces follow this page, on REST; absent on the bridge. */
  hasMore?: boolean;
}

export interface ReasoningStep {
  id: string;
  traceId: string;
  /** The conversation of the step on REST; absent on the bridge. */
  sessionId?: string;
  stepNumber: number;
  thought?: string;
  action?: string;
  observation?: string;
  metadata?: Record<string, string>;
  createdAt?: string;
  toolCalls: ToolCall[];
}

/** A step that `reasoning.searchSteps` found, with what the search adds beside it. */
export interface StepMatch {
  step: ReasoningStep;
  /** The similarity the search ranked the step by; absent for a text match. */
  score?: number;
  /** The task of the step's trace; absent for a step recorded without a trace. */
  task?: string;
  /** The outcome of the step's trace, once completed. */
  outcome?: string;
  /** Whether the step's trace succeeded, once completed. */
  success?: boolean;
}

export interface ToolCall {
  id: string;
  /** Reasoning step this tool call hangs off (hosted service exposes this). */
  stepId?: string;
  toolName: string;
  /** The arguments as the bridge returns them; empty on REST, which returns `input`. */
  arguments: Record<string, unknown>;
  /** The result as the bridge returns it; absent on REST, which returns `output`. */
  result?: unknown;
  /** The arguments as the text NAMS stores, as it is; REST only. */
  input?: string;
  /** The result as the text NAMS stores, as it is; REST only. */
  output?: string;
  status: ToolCallStatus;
  durationMs?: number;
  error?: string;
  createdAt?: string;
}

export interface ToolStats {
  name: string;
  totalCalls: number;
  successfulCalls: number;
  failedCalls: number;
  successRate: number;
  avgDurationMs?: number;
  /** When the tool was last called; NAMS sets it, and the bridge leaves it out. */
  lastUsedAt?: string;
}

/** Hosted-service flat reasoning step (per-conversation, no trace wrapper). */
export interface AgentStep {
  id: string;
  conversationId: string;
  /** The trace the step was recorded under, on REST; absent without one and on the bridge. */
  traceId?: string;
  /** The step's place in its trace, from 1; absent when `traceId` is. */
  stepNumber?: number;
  reasoning: string;
  actionTaken: string;
  result?: string;
  createdAt: string;
}

/** Hosted: detailed step with tool calls + influenced entities. */
export interface AgentStepExplanation extends AgentStep {
  toolCalls: ToolCall[];
  influencedEntities: Entity[];
}

/** Hosted: flat reasoning trace (steps + tool calls under one conversation). */
export interface ConversationTrace {
  conversationId: string;
  steps: AgentStep[];
  toolCalls: ToolCall[];
}

/** Hosted: provenance of an entity's creation. */
export interface EntityProvenance {
  entityId: string;
  steps: AgentStep[];
}

// ---------------------------------------------------------------------------
// Query Console
// ---------------------------------------------------------------------------

export interface CypherResult {
  columns: string[];
  rows: unknown[][];
  stats?: Record<string, unknown>;
  /** The offset of the first row of this page (hosted service). */
  offset?: number;
  /** Rows exist past this page (hosted service). */
  hasMore?: boolean;
  /**
   * The offset of the next page; absent when there is none, or when it is
   * past the deepest row that NAMS serves (10,000).
   */
  nextOffset?: number;
}

// ---------------------------------------------------------------------------
// Auth / API Keys (hosted service)
// ---------------------------------------------------------------------------

/**
 * The kind of an API key. A workspace key is bound to one workspace; an admin
 * key acts on the whole account; a lifecycle key creates, provisions and
 * deletes workspaces, and creates workspace keys for them, but reads and
 * writes no memory.
 */
export type ApiKeyCategory = "workspace" | "admin" | "lifecycle";

export interface ApiKey {
  id: string;
  label: string;
  /** Present on a key that `createApiKey` returns. */
  category?: ApiKeyCategory;
  /** Empty for a legacy key, which NAMS treats as holding every scope. */
  scopes: string[];
  /** The workspace a workspace key is bound to; absent or empty for another key. */
  workspaceId?: string;
  createdAt?: string;
  expiresAt?: string;
  revokedAt?: string;
  /** Plaintext key: present only when the key is created, rotated or revealed. */
  key?: string;
}

export interface AccessTokenPair {
  accessToken: string;
  refreshToken: string;
  /** The access token's lifetime in seconds. NAMS does not send it. */
  expiresIn?: number;
}

// ---------------------------------------------------------------------------
// Client Configuration
// ---------------------------------------------------------------------------

export type TransportMode = "auto" | "bridge" | "rest";

export interface MemoryClientOptions {
  /**
   * Service base URL (bridge endpoint, or `https://.../v1` for REST). Falls
   * back to the `MEMORY_ENDPOINT` environment variable, and to the hosted
   * service, `https://memory.neo4jlabs.com/v1`, when that is absent or blank.
   * The bridge transport has no default.
   */
  endpoint?: string;

  /** API key for authentication. */
  apiKey?: string;

  /**
   * REST only. The workspace that an account-wide (admin) API key acts on,
   * sent as the `X-Workspace-Id` header on every request but those that act
   * on the account: those of the `auth` namespace, and the `workspace`
   * methods that create, list, join or leave a workspace. Without it NAMS
   * refuses an admin key's workspace calls with 400 `workspace_id required`.
   * A workspace key needs none, and NAMS refuses another workspace with 403.
   * Falls back to the `MEMORY_WORKSPACE_ID` environment variable. An
   * `X-Workspace-Id` entry in `headers` wins.
   */
  workspaceId?: string;

  /** Override transport selection. Default: "auto" (REST if endpoint contains /v1). */
  transport?: TransportMode;

  /** OAuth refresh-token-aware token provider. Overrides apiKey when supplied. */
  tokenProvider?: () => string | Promise<string>;

  /** Accepted but currently unused; does not scope requests or isolate entities. */
  namespace?: string;

  /** Request timeout in milliseconds. Default: 30000. */
  timeout?: number;

  /**
   * REST only. How many times a request is sent again after NAMS refuses it
   * before acting (with Retry-After), or after a GET, PUT or DELETE times out
   * or loses its connection. Default: 2. `0` turns retry off.
   */
  maxRetries?: number;

  /**
   * REST only. The longest Retry-After, in seconds, to wait for before
   * sending again. A refusal asking for longer fails at once, with its
   * `retryAfter` set. Default: 120.
   */
  maxRetryWait?: number;

  /**
   * REST only. Aborting it stops the client's requests in flight and its
   * waits before a retry, and the call rejects with the signal's reason.
   */
  signal?: AbortSignal;

  /** Additional headers to include in every request. */
  headers?: Record<string, string>;

  /**
   * Optional logger invoked once per request / response / error. Useful for
   * tracing requests in development. Caller controls log level by ignoring
   * unwanted event kinds. See {@link LogEvent}.
   */
  logger?: import("./observability.js").Logger;
}

// ---------------------------------------------------------------------------
// Operation Options
// ---------------------------------------------------------------------------

export interface AddMessageOptions {
  /** String values only: any other value is refused with `ValidationError`. */
  metadata?: Record<string, string>;
  /** Alias for the positional `sessionId` (NAMS is conversation-scoped). */
  conversationId?: string;
}

export interface GetConversationOptions {
  limit?: number;
  /** Alias for the positional `sessionId`. */
  conversationId?: string;
}

export interface SearchMessagesOptions {
  /** The conversation to search. Without one, the search covers every conversation of the workspace. */
  sessionId?: string;
  /** Alias for `sessionId`. `sessionId` wins. */
  conversationId?: string;
  limit?: number;
  /**
   * Minimum search score. No default. On REST the SDK filters the results
   * itself, since hosted NAMS has no such field; text matches carry no score
   * and are kept.
   */
  threshold?: number;
  /**
   * Only the conversations created with this user, by exact match. Left out,
   * every conversation. REST only; blank is refused.
   */
  userId?: string;
}

/** Options for the conversation-id alias. @inline */
export interface ClearSessionOptions {
  /** Alias for the positional `sessionId`. */
  conversationId?: string;
}

export interface ListSessionsOptions {
  limit?: number;
}

export interface SearchEntitiesOptions {
  limit?: number;
  /** Only the matches of this type. REST only. */
  type?: string;
  /**
   * Only this user's memory, by exact match: shared entities are left out.
   * Left out, every user's memory and the shared one. REST only; blank is refused.
   */
  userId?: string;
}

/** Bounded entity-search polling options. @inline */
export interface WaitForExtractionOptions {
  /** Search string to poll. Defaults to the first of `expectedNames`. */
  query?: string;
  /** Succeed once every name appears in results (case-insensitive). */
  expectedNames?: string[];
  /** Succeed once at least this many entities match. Default 1. */
  minResults?: number;
  /** Custom predicate over the current results. */
  predicate?: (entities: Entity[]) => boolean;
  /** Max entities to fetch per poll. */
  limit?: number;
  /** Overall timeout in milliseconds. Default 30000. */
  timeoutMs?: number;
  /** Poll interval in milliseconds. Default 1000. */
  intervalMs?: number;
}

export interface SearchPreferencesOptions {
  category?: string;
  limit?: number;
}

export interface GetRelatedEntitiesOptions {
  /** Only relationships of this type. The hosted service normalizes it as addRelationship does: `works at` is `WORKS_AT`. */
  relationshipType?: string;
  /** Hops to walk, 1 by default. The REST transport refuses one outside 1-3 with `ValidationError`. */
  depth?: number;
  /** The most entities to return; the hosted service returns 50 when none is given, and 200 at most. REST only. */
  limit?: number;
  /**
   * Only this user's memory, by exact match: an entity outside it is not
   * found, and shared entities are left out. REST only; blank is refused.
   */
  userId?: string;
}

export interface StartTraceOptions {
  /** String values only: any other value is refused with `ValidationError`. REST only. */
  metadata?: Record<string, string>;
  /** The message that started the trace; REST only. */
  triggeredByMessageId?: string;
}

export interface ListTracesOptions {
  sessionId?: string;
  /** Traces per page, 1 to 100 on REST; NAMS's default is 20. */
  limit?: number;
  /** Traces to skip. REST only. */
  offset?: number;
  /**
   * Only the traces of this user's conversations, by exact match. Left out,
   * every user's traces and the shared ones. REST only; blank is refused.
   */
  userId?: string;
}

export interface RecordToolCallOptions {
  result?: unknown;
  status?: ToolCallStatus;
  durationMs?: number;
  error?: string;
  /** The message that triggered the call; REST only. */
  messageId?: string;
  /** The entities the call touched, recorded from its step; NAMS skips an id that names no entity. REST only. */
  touchedEntityIds?: string[];
}

export interface CompleteTraceOptions {
  outcome?: string;
  success?: boolean;
  /** An indexable error category, such as `timeout` or `no_results`; REST only. */
  errorKind?: string;
  /** Numbers only, by the caller's names: any other value is refused with `ValidationError`. REST only. */
  metrics?: Record<string, number>;
  /** The entities the run touched, recorded from its last step; REST only. */
  relatedEntityIds?: string[];
}

export interface AddRelationshipOptions {
  /**
   * From above 0 to 1; NAMS takes 1 when it is left out. One of 0 or below or
   * above 1, NaN or an infinity is refused with `ValidationError`. REST only.
   */
  confidence?: number;
  properties?: Record<string, unknown>;
  /**
   * The user whose memory both entities must belong to. Left out, they must
   * still belong to the same user, or both be shared. REST only; blank is refused.
   */
  userId?: string;
}

export interface GetEntityByNameOptions {
  /** Only the matches of this type. REST only. */
  type?: string;
  /**
   * Only this user's memory, by exact match: shared entities are left out.
   * Left out, every user's memory and the shared one. REST only; blank is refused.
   */
  userId?: string;
}

/** Options of `longTerm.getEntity`. */
export interface GetEntityOptions {
  /**
   * Only within this user's memory: an entity outside it is not found.
   * REST only; blank is refused.
   */
  userId?: string;
}

/** Options of `longTerm.getEntityHistory`. */
export interface GetEntityHistoryOptions {
  /**
   * Only within this user's memory: an entity outside it has no history, and
   * only this user's conversations are read. REST only; blank is refused.
   */
  userId?: string;
}

/** Options of `longTerm.expandGraph`. */
export interface ExpandGraphOptions {
  /**
   * Hops to walk, 1 to 3; the hosted service walks 1 when it is left out.
   * Another value is refused with `ValidationError`.
   */
  depth?: number;
  /**
   * Only this user's memory: a node outside it expands to nothing.
   * REST only; blank is refused.
   */
  userId?: string;
}

export interface GetSimilarTracesOptions {
  /** Maximum traces, 5 when left out. On REST, NAMS takes 1 to 20 and refuses another with `InvalidLimitError`. */
  limit?: number;
  /** Only traces completed with `success: true`; true when left out. */
  successOnly?: boolean;
  /** Drops vector hits whose similarity is below it, 0 to 1; REST only. */
  minScore?: number;
  /** Only the traces of this session; REST only. */
  sessionId?: string;
  /** Only the traces of this user's conversations, by exact match. REST only; blank is refused. */
  userId?: string;
}

export interface SearchStepsOptions {
  /** Maximum steps, 1 to 50; NAMS's default is 10. */
  limit?: number;
  /** Only steps of traces completed with `success: true`, which leaves out a step recorded without a trace. */
  successOnly?: boolean;
  /** Drops vector hits whose similarity is below it, 0 to 1. */
  minScore?: number;
  /** Only the steps of this user's conversations, by exact match. Blank is refused. */
  userId?: string;
}

// Hosted-service options ----------------------------------------------------

export interface CreateConversationOptions {
  userId: string;
  /** String values only: any other value is refused with `ValidationError`. */
  metadata?: Record<string, string>;
}

export interface ListConversationsOptions {
  limit?: number;
  /** Only the conversations created with this user, by exact match. REST only; blank is refused. */
  userId?: string;
  /** The `nextCursor` of the previous page. REST only. */
  cursor?: string;
}

/** Where entity extraction stands for a message: `done` and `skipped` are final. */
export type ExtractionState = "pending" | "processing" | "done" | "error" | "skipped";

/** Entity extraction for one message of a conversation. */
export interface MessageExtractionStatus {
  id: string;
  role: MessageRole;
  status: ExtractionState;
  /** When extraction last ran on the message; absent before the first run. */
  lastRunAt?: string;
  attempts: number;
  /** Why the last run failed; absent unless `status` is `error`. */
  error?: string;
}

/** Entity extraction for a conversation's messages. */
export interface ExtractionStatus {
  /** The conversation's messages, oldest first. */
  messages: MessageExtractionStatus[];
  /** The number of messages in each status that at least one message has. */
  summary: Partial<Record<ExtractionState, number>>;
}

/** What a conversation delete also removes: `extracted` is what was extracted only from it. */
export type ConversationPurge = "extracted";

export interface DeleteConversationOptions {
  /**
   * Also remove what was extracted only from this conversation. Only the
   * delete that removes the conversation can purge: a later one finds
   * nothing to purge. REST only.
   */
  purge?: ConversationPurge;
}

/** What a purge removed beyond the conversation's own content. */
export interface PurgeCounts {
  entities: number;
  relationships: number;
  aliases: number;
}

export interface DeleteConversationResult {
  /** Present when the delete asked for a purge. */
  purged?: PurgeCounts;
}

/** Options of `longTerm.countEntities`. */
export interface CountEntitiesOptions {
  /** Only this user's entities, by exact match. REST only; blank is refused. */
  userId?: string;
}

/** Options of `longTerm.getEntityGraph`. */
export interface GetEntityGraphOptions {
  /** Maximum nodes, 1 to 1000 (NAMS's default is 250). REST only. */
  limit?: number;
  /**
   * Only this user's entities and the relationships among them, by exact
   * match. REST only; blank is refused.
   */
  userId?: string;
  /**
   * Only the entities of this type, which NAMS compares without regard to
   * case. `__other__` selects those whose type the active ontology does not
   * declare. REST only.
   */
  type?: HostedEntityType | string;
  /** Only the entities created at or after this time. REST only; an invalid `Date` is refused. */
  from?: Date;
  /** Only the entities created at or before this time. REST only; an invalid `Date` is refused. */
  to?: Date;
}

export interface BulkMessageInput {
  role: MessageRole;
  content: string;
  /** String values only: any other value is refused with `ValidationError`. */
  metadata?: Record<string, string>;
}

/** The field that `longTerm.listEntities` orders by. */
export type EntitySort = "name" | "type" | "confidence" | "updatedAt";

/** The direction of the `sort` of `longTerm.listEntities`. */
export type SortOrder = "asc" | "desc";

export interface ListEntitiesOptions {
  type?: HostedEntityType | string;
  limit?: number;
  /**
   * Only this user's memory, by exact match: shared entities are left out.
   * Left out, every user's memory and the shared one. REST only; blank is refused.
   */
  userId?: string;
  /**
   * The field to order by; NAMS's default is `updatedAt`. NAMS lists only the
   * entities that have a value for it: `confidence` leaves out the entities
   * added without extraction. REST only.
   */
  sort?: EntitySort;
  /** NAMS's default is `desc`. REST only. */
  order?: SortOrder;
  /** The `nextCursor` of the previous page, read with the same sort, order and filters. REST only. */
  cursor?: string;
  /** Only the entities created at or after this time. REST only; an invalid `Date` is refused. */
  from?: Date;
  /** Only the entities created at or before this time. REST only; an invalid `Date` is refused. */
  to?: Date;
}

export interface UpdateEntityOptions {
  name?: string;
  description?: string;
}

export interface SetEntityFeedbackOptions {
  userScore: number;
  confirmed: boolean;
}

export interface RecordStepInput {
  conversationId: string;
  /** Records the step under this trace of the conversation, as its next step; REST only. */
  traceId?: string;
  reasoning: string;
  actionTaken: string;
  result?: string;
  /** String values only: any other value is refused with `ValidationError`. REST only. */
  metadata?: Record<string, string>;
}

export interface CreateApiKeyInput {
  label: string;
  category: ApiKeyCategory;
  /** Required for a workspace key; NAMS refuses it for another key. */
  workspaceId?: string;
  /**
   * Lets a workspace key provision its workspace's managed database. NAMS
   * refuses it for an admin or lifecycle key, which can already.
   */
  allowProvision?: boolean;
  /**
   * The key's lifetime in minutes, a whole number from 5 to 1440; another
   * value throws `ValidationError`. A key without one lives 90 days.
   */
  expiresInMinutes?: number;
}
