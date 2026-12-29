/**
 * The REST route of each bridge method: how its params become the NAMS
 * request, and how the NAMS reply becomes the result the SDK reads.
 *
 * Field names are written as the pinned spec spells them, and NAMS mixes
 * camelCase and snake_case (`next_cursor`, `refresh_token`). Values are copied
 * as they are, so user data (metadata, properties, Cypher params and rows,
 * tool-call arguments) keeps its keys.
 */

import { ValidationError } from "../errors.js";

export type HttpMethod = "GET" | "POST" | "PUT" | "DELETE";

export type Params = Record<string, unknown>;

/**
 * Pairs of an SDK name and a NAMS name. A request sends each SDK param under
 * its NAMS name, and a result reads each NAMS field into its SDK name. A pair
 * `[name, fields]` maps an object, or each object of a list, by `fields`.
 */
export interface FieldMap {
  readonly [sdk: string]: string | readonly [string, FieldMap];
}

export interface RestRoute {
  method: HttpMethod;
  /** Path below `/v1`, with the placeholders the spec names. */
  path: string;
  /** The SDK param that fills each path placeholder. */
  pathParams?: FieldMap;
  query?: FieldMap;
  /** The request body; a route without one sends no body. */
  body?: FieldMap | ((params: Params) => unknown);
  /** The SDK result; a route without one returns the NAMS body as it is. */
  result?: FieldMap | ((raw: unknown, params: Params) => unknown);
  /**
   * The service's bound for the `limit` query param: a larger one is clamped
   * to `max` (the service answers a `limit` above it with 400 `invalid_limit`).
   */
  pageLimit?: { max: number };
  /**
   * Collect up to `limit` (default `defaultTotal`) items by following the
   * service's `next_cursor`, at most `pageSize` per request. `items` names the
   * array in each page's envelope; the result sees `{ [items]: allItems }`.
   */
  paginate?: { items: string; pageSize: number; defaultTotal: number };
  /** The shortest timeout of the request, in milliseconds; a longer client timeout wins. */
  minTimeout?: number;
  /** The reply is a file: the call returns its bytes as a `Uint8Array`. */
  binary?: boolean;
  /** The route names no workspace, so its request carries no `X-Workspace-Id`. */
  accountLevel?: boolean;
  /** The route of a call that sends none of the path params. */
  unscoped?: RestRoute;
  /** The params that only the unscoped route takes: a call that sends one takes that route. */
  unscopedParams?: readonly string[];
  /**
   * The params that NAMS requires and the SDK method takes as optional: a call
   * without one, or with it empty, is refused before any request.
   */
  required?: readonly string[];
  /**
   * The method and params of the request that follows this one, from the
   * call's params and this request's result, or undefined for none. The call
   * returns the result of the last request, and fails with the error of the
   * first that fails.
   */
  followedBy?: (params: Params, result: unknown) => [method: string, params: Params] | undefined;
  /** A 404 answers the call with null: NAMS's not found is the method's no result. */
  notFoundIsNull?: boolean;
  /**
   * The integers that NAMS serves for these params, from min to max: a call
   * with another value is refused before any request.
   */
  ranges?: Readonly<Record<string, readonly [min: number, max: number]>>;
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function entry(to: FieldMap[string]): [string, FieldMap | undefined] {
  return typeof to === "string" ? [to, undefined] : [to[0], to[1]];
}

function eachRecord(value: unknown, map: (item: Record<string, unknown>) => unknown): unknown {
  if (Array.isArray(value)) return value.map((item) => (isRecord(item) ? map(item) : item));
  return isRecord(value) ? map(value) : value;
}

/** The NAMS fields for `params`; an absent or null param is left out. */
export function send(params: Params, fields: FieldMap): Record<string, unknown> {
  const out: Record<string, unknown> = {};
  for (const [sdk, to] of Object.entries(fields)) {
    const [nams, nested] = entry(to);
    const value = params[sdk];
    if (value === undefined || value === null) continue;
    out[nams] = nested ? eachRecord(value, (item) => send(item, nested)) : value;
  }
  return out;
}

/** The SDK fields read from a NAMS object; a field NAMS left out is left out. */
export function read(raw: unknown, fields: FieldMap): Record<string, unknown> {
  const out: Record<string, unknown> = {};
  if (!isRecord(raw)) return out;
  for (const [sdk, to] of Object.entries(fields)) {
    const [nams, nested] = entry(to);
    if (!(nams in raw)) continue;
    const value = raw[nams];
    out[sdk] = nested ? eachRecord(value, (item) => read(item, nested)) : value;
  }
  return out;
}

/** Reads the list under `key` of a NAMS envelope, each item by `fields`. */
function listOf(key: string, fields: FieldMap): (raw: unknown) => unknown[] {
  return (raw) => {
    const items = isRecord(raw) ? raw[key] : undefined;
    return Array.isArray(items) ? items.map((item) => read(item, fields)) : [];
  };
}

/** Reads the object under `key` of a NAMS envelope by `fields`. */
function objectOf(key: string, fields: FieldMap): (raw: unknown) => Record<string, unknown> {
  return (raw) => read(isRecord(raw) ? raw[key] : undefined, fields);
}

/**
 * Whether NAMS may have cut a list off: it returns at most `limit` items, or
 * `namsDefault` when no `limit` is sent, so a full list may have more.
 */
function filled(items: unknown[], params: Params, namsDefault: number): boolean {
  const limit = params["limit"];
  return items.length >= (typeof limit === "number" ? limit : namsDefault);
}

function absent(value: unknown): boolean {
  return value === undefined || value === null || value === "";
}

/** The first of the route's ranged params that `params` set outside its range, with that range. */
export function outOfRange(route: RestRoute, params: Params): [string, readonly [number, number]] | undefined {
  for (const [param, range] of Object.entries(route.ranges ?? {})) {
    const value = params[param];
    if (value === undefined || value === null) continue;
    if (!Number.isInteger(value) || (value as number) < range[0] || (value as number) > range[1]) return [param, range];
  }
  return undefined;
}

/** The first of the route's required params that `params` leave absent or empty. */
export function missingParam(route: RestRoute, params: Params): string | undefined {
  return route.required?.find((param) => absent(params[param]));
}

/** The route that serves `params`: its unscoped route when they fill no path param. */
export function scoped(route: RestRoute, params: Params): RestRoute {
  if (!route.unscoped) return route;
  if (route.unscopedParams?.some((param) => !absent(params[param]))) return route.unscoped;
  const fills = Object.keys(route.pathParams ?? {}).some((param) => !absent(params[param]));
  return fills ? route : route.unscoped;
}

// ---- Results -----------------------------------------------------------------

const MESSAGE: FieldMap = {
  id: "id",
  conversation_id: "conversationId",
  role: "role",
  content: "content",
  metadata: "metadata",
  created_at: "createdAt",
  score: "score",
};

const CONVERSATION: FieldMap = {
  id: "id",
  user_id: "userId",
  workspace_id: "workspaceId",
  title: "title",
  message_count: "messageCount",
  metadata: "metadata",
  created_at: "createdAt",
  updated_at: "updatedAt",
};

const SESSION: FieldMap = {
  session_id: "id",
  message_count: "messageCount",
  created_at: "createdAt",
  updated_at: "updatedAt",
};

// NAMS sends no window; it names the source messages instead.
const OBSERVATION: FieldMap = {
  id: "id",
  conversation_id: "conversationId",
  content: "content",
  source_msg_ids: "sourceMsgIds",
  created_at: "createdAt",
};

const REFLECTION: FieldMap = {
  id: "id",
  conversation_id: "conversationId",
  content: "content",
  source_obs_ids: "sourceObsIds",
  superseded_by_id: "supersededById",
  created_at: "createdAt",
};

const PURGE_COUNTS: FieldMap = { entities: "entities", relationships: "relationships", aliases: "aliases" };

const MESSAGE_EXTRACTION: FieldMap = {
  id: "id",
  role: "role",
  status: "status",
  last_run_at: "lastRunAt",
  attempts: "attempts",
  error: "error",
};

const RELATIONSHIP_REF: FieldMap = {
  id: "id",
  relationship_type: "relationshipType",
  rel_type: "relType",
  direction: "direction",
  target_id: "targetId",
  target_name: "targetName",
  target_type: "targetType",
  confidence: "confidence",
  predicate: "predicate",
};

const ENTITY: FieldMap = {
  id: "id",
  name: "name",
  type: "type",
  description: "description",
  confidence: "confidence",
  source_stage: "sourceStage",
  user_id: "userId",
  created_at: "createdAt",
  updated_at: "updatedAt",
  relationships: ["relationships", RELATIONSHIP_REF],
};

const RELATED_ENTITY: FieldMap = {
  id: "id",
  name: "name",
  type: "type",
  description: "description",
  confidence: "confidence",
  source_stage: "sourceStage",
  user_id: "userId",
  created_at: "createdAt",
  updated_at: "updatedAt",
  hops: "hops",
};

const RELATIONSHIP: FieldMap = {
  id: "id",
  source_id: "sourceId",
  target_id: "targetId",
  relationship_type: "relationshipType",
  predicate: "predicate",
  confidence: "confidence",
  created: "created",
};

const MENTION: FieldMap = {
  conversation_id: "conversationId",
  message_id: "messageId",
  content: "content",
  timestamp: "createdAt",
};

const GRAPH_EDGE: FieldMap = { id: "id", source: "sourceId", target: "targetId", type: "type" };

const EXPANDED_EDGE: FieldMap = {
  id: "id",
  source_id: "sourceId",
  target_id: "targetId",
  type: "type",
  predicate: "predicate",
  confidence: "confidence",
  legacy_type: "legacyType",
  method: "method",
  source_message_count: "sourceMessageCount",
};

const NEW_ENTITY: FieldMap = {
  name: "name",
  type: "type",
  description: "description",
  properties: "properties",
  user_id: "userId",
};

const NEW_RELATIONSHIP: FieldMap = {
  source_id: "sourceId",
  target_id: "targetId",
  relationship_type: "relationshipType",
  confidence: "confidence",
  properties: "properties",
  user_id: "userId",
};

const STEP: FieldMap = {
  id: "id",
  conversation_id: "conversationId",
  reasoning: "reasoning",
  action_taken: "actionTaken",
  result: "result",
  created_at: "createdAt",
};

/** A step with the trace NAMS recorded it under, and its place there, when it has one. */
const CONVERSATION_STEP: FieldMap = { ...STEP, trace_id: "traceId", step_number: "stepNumber" };

const TOOL_CALL: FieldMap = {
  id: "id",
  tool_name: "toolName",
  input: "input",
  output: "output",
  status: "status",
  duration_ms: "durationMs",
  error: "error",
  created_at: "createdAt",
};

const TOOL_STATS: FieldMap = {
  name: "name",
  total_calls: "totalCalls",
  successful_calls: "successfulCalls",
  failed_calls: "failedCalls",
  success_rate: "successRate",
  avg_duration_ms: "avgDurationMs",
  last_used_at: "lastUsedAt",
};

/** A trace as the bridge names its fields: NAMS's conversation is the bridge's session. */
const TRACE: FieldMap = {
  id: "id",
  session_id: "conversationId",
  user_id: "userId",
  task: "task",
  outcome: "outcome",
  success: "success",
  error_kind: "errorKind",
  metrics: "metrics",
  metadata: "metadata",
  score: "score",
  started_at: "startedAt",
  completed_at: "completedAt",
  updated_at: "updatedAt",
};

/** A trace's step as the bridge names its fields. */
const TRACE_STEP: FieldMap = {
  id: "id",
  trace_id: "traceId",
  session_id: "conversationId",
  step_number: "stepNumber",
  thought: "reasoning",
  action: "actionTaken",
  observation: "result",
  metadata: "metadata",
  created_at: "createdAt",
  tool_calls: ["toolCalls", TOOL_CALL],
};

const TRACE_WITH_STEPS: FieldMap = { ...TRACE, steps: ["steps", TRACE_STEP] };

/** What a step search adds to the step it found: its score, and its trace's task and outcome. */
const STEP_MATCH: FieldMap = { score: "score", task: "task", outcome: "outcome", success: "success" };

const API_KEY: FieldMap = {
  id: "id",
  label: "label",
  category: "category",
  scopes: "scopes",
  workspace_id: "workspaceId",
  created_at: "createdAt",
  expires_at: "expiresAt",
  revoked_at: "revokedAt",
  key: "key",
};

/** NAMS sends a key's scopes as one comma-separated string. */
function apiKey(raw: unknown): Record<string, unknown> {
  const key = read(raw, API_KEY);
  if (typeof key["scopes"] === "string") {
    key["scopes"] = key["scopes"].split(",").map((s) => s.trim()).filter((s) => s !== "");
  }
  return key;
}

/** Read under the SDK's own names: no bridge method returns these counts. */
const USER_MEMORY_COUNTS: FieldMap = {
  conversations: "conversations",
  messages: "messages",
  entities: "entities",
  relationships: "relationships",
  aliases: "aliases",
  observations: "observations",
  reflections: "reflections",
  reasoningTraces: "reasoningTraces",
  agentSteps: "agentSteps",
  toolCalls: "toolCalls",
};

const MESSAGE_INPUT: FieldMap = { role: "role", content: "content", metadata: "metadata" };

/** The ontology namespace builds NAMS's snake_case body itself. */
const prebuiltBody = (params: Params): unknown => params["body"] ?? {};

const SKILL_SCOPE: FieldMap = {
  type: "type",
  user_id: "userId",
  conversation_ids: "conversationIds",
  trace_ids: "traceIds",
  entity_id: "entityId",
  ontology_class: "ontologyClass",
  from: "from",
  to: "to",
  focus_entity_ids: "focusEntityIds",
};

// The Skills results name each field as NAMS does, and leave out a null.
function withoutNulls(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(withoutNulls);
  if (!isRecord(value)) return value;
  return Object.fromEntries(
    Object.entries(value)
      .filter(([, v]) => v !== null)
      .map(([k, v]) => [k, withoutNulls(v)]),
  );
}

function skillResult(fields: FieldMap): (raw: unknown) => unknown {
  return (raw) => withoutNulls(read(raw, fields));
}

const SKILL_CAPABILITIES: FieldMap = {
  distillation: "distillation",
  composition: "composition",
  autosuggest: "autosuggest",
  attestationConfigured: "attestationConfigured",
  groundingThreshold: "groundingThreshold",
  coverageThreshold: "coverageThreshold",
};

const SKILL_RUN_STARTED: FieldMap = { runId: "runId", status: "status" };

const SKILL_RUN: FieldMap = {
  id: "id",
  status: "status",
  progress: "progress",
  error: "error",
  skillId: "skillId",
  skillVersionId: "skillVersionId",
  groundingScore: "groundingScore",
  coverageScore: "coverageScore",
  failCode: "failCode",
  suggestSplit: [
    "suggestSplit",
    { label: "label", conversationIds: "conversationIds", focusEntityIds: "focusEntityIds" },
  ],
  suggestSplitJson: "suggestSplitJson",
  scopeJson: "scopeJson",
  createdAt: "createdAt",
  completedAt: "completedAt",
  kind: "kind",
  batchId: "batchId",
};

const SKILL_SUMMARY: FieldMap = {
  id: "id",
  name: "name",
  description: "description",
  status: "status",
  latestVersionId: "latestVersionId",
  updatedAt: "updatedAt",
  latestVersion: "latestVersion",
  groundingScore: "groundingScore",
  reviewStatus: "reviewStatus",
  attested: "attested",
  driftStatus: "driftStatus",
  driftStaleClaims: "driftStaleClaims",
  driftCheckedAt: "driftCheckedAt",
};

const SKILL: FieldMap = {
  id: "id",
  name: "name",
  description: "description",
  status: "status",
  latestVersionId: "latestVersionId",
  publishedVersionId: "publishedVersionId",
  servedVersionId: "servedVersionId",
  skillMd: "skillMd",
  procedureFormat: "procedureFormat",
  requestedProcedureFormat: "requestedProcedureFormat",
  procedureDegradeReason: "procedureDegradeReason",
  coherenceScore: "coherenceScore",
  coherenceCommunities: "coherenceCommunities",
  coherenceClusterConvIds: "coherenceClusterConvIds",
  attested: "attested",
  leadingWord: "leadingWord",
  qualityReport: ["qualityReport", { severity: "severity", code: "code", message: "message" }],
  driftStatus: "driftStatus",
  driftStaleClaims: "driftStaleClaims",
  driftCheckedAt: "driftCheckedAt",
  createdAt: "createdAt",
  updatedAt: "updatedAt",
};

const SKILL_VERSION: FieldMap = {
  id: "id",
  version: "version",
  groundingScore: "groundingScore",
  coverageScore: "coverageScore",
  reviewStatus: "reviewStatus",
  reviewFeedback: "reviewFeedback",
  specLintStatus: "specLintStatus",
  piiScanStatus: "piiScanStatus",
  piiFindings: "piiFindings",
  digest: "digest",
  attested: "attested",
  distilledAt: "distilledAt",
  publishedAt: "publishedAt",
};

const SKILL_STEP: FieldMap = {
  id: "id",
  name: "name",
  description: "description",
  kind: "kind",
  tool: "tool",
  inputs: "inputs",
  outputs: "outputs",
  expectStatus: "expectStatus",
  completionCriterion: "completionCriterion",
  position: "position",
  dependsOn: "dependsOn",
  branchType: "branchType",
  condition: "condition",
  grounded: ["grounded", { id: "id", kind: "kind" }],
};

const SKILL_DETAIL: FieldMap = {
  skill: ["skill", SKILL],
  versions: ["versions", SKILL_VERSION],
  steps: ["steps", SKILL_STEP],
};

const PUBLISHED_SKILLS: FieldMap = {
  schema: "$schema",
  workspaceId: "workspaceId",
  skills: [
    "skills",
    {
      name: "name",
      type: "type",
      description: "description",
      version: "version",
      digest: "digest",
      procedureFormat: "procedureFormat",
      attested: "attested",
      downloadUrl: "downloadUrl",
      explainUrl: "explainUrl",
    },
  ],
};

const SKILL_VERIFICATION: FieldMap = {
  verified: "verified",
  reason: "reason",
  versionId: "versionId",
  digest: "digest",
  workspaceId: "workspaceId",
};

const SKILL_PROVENANCE_SOURCE: FieldMap = { id: "id", kind: "kind", summary: "summary" };

const SKILL_PROVENANCE: FieldMap = {
  skillId: "skillId",
  claims: [
    "claims",
    { claimId: "claimId", component: "component", text: "text", groundedIn: ["groundedIn", SKILL_PROVENANCE_SOURCE] },
  ],
  steps: [
    "steps",
    {
      stepId: "stepId",
      name: "name",
      kind: "kind",
      tool: "tool",
      completionCriterion: "completionCriterion",
      groundedIn: ["groundedIn", SKILL_PROVENANCE_SOURCE],
    },
  ],
};

const SKILL_STALE_ENTRY: FieldMap = {
  claimId: "claimId",
  stepId: "stepId",
  missingSources: "missingSources",
  changedSources: "changedSources",
};

const SKILL_DRIFT_REPORT: FieldMap = {
  skillVersionId: "skillVersionId",
  status: "status",
  totalClaims: "totalClaims",
  staleClaims: ["staleClaims", SKILL_STALE_ENTRY],
  totalSteps: "totalSteps",
  staleSteps: ["staleSteps", SKILL_STALE_ENTRY],
  contradictedSteps: ["contradictedSteps", { stepId: "stepId", expectStatus: "expectStatus", liveStatus: "liveStatus" }],
};

const SKILL_OVERLAP_GROUP: FieldMap = {
  skillIds: "skillIds",
  skillNames: "skillNames",
  sharedSourceCount: "sharedSourceCount",
  sampleSources: ["sampleSources", { sourceId: "sourceId", sourceLabel: "sourceLabel" }],
  overlapRatio: "overlapRatio",
};

const SKILL_GOVERNANCE: FieldMap = {
  ungroundedSteps: [
    "ungroundedSteps",
    { skillId: "skillId", skillName: "skillName", stepId: "stepId", stepName: "stepName" },
  ],
  missingValidation: ["missingValidation", { skillId: "skillId", skillName: "skillName" }],
  reuseCandidates: ["reuseCandidates", SKILL_OVERLAP_GROUP],
  duplicateSkills: ["duplicateSkills", SKILL_OVERLAP_GROUP],
  drifted: ["drifted", { skillId: "skillId", skillName: "skillName", staleClaims: "staleClaims" }],
};

const SKILL_EDIT_BODY: FieldMap = {
  ops: ["ops", { op: "op", step_id: "stepId", position: "position", kind: "kind", criterion: "criterion" }],
  version: "version",
};

const SKILL_EDIT_PREVIEW: FieldMap = {
  valid: "valid",
  errors: "errors",
  steps: [
    "steps",
    {
      id: "id",
      kind: "kind",
      position: "position",
      dependsOn: "dependsOn",
      branchType: "branchType",
      completionCriterion: "completionCriterion",
    },
  ],
};

const WORKSPACE: FieldMap = {
  id: "id",
  name: "name",
  status: "status",
  status_message: "statusMessage",
  role: "role",
  db_mode: "dbMode",
  plan: "plan",
  created_at: "createdAt",
  delete_at: "deleteAt",
  managed_db_inactivity_days: "managedDbInactivityDays",
};

const PROVISION: FieldMap = { status: "status", adopted: "adopted", retry: "retry", message: "message" };

const ARCHIVE: FieldMap = {
  id: "id",
  created_at: "createdAt",
  expires_at: "expiresAt",
  nodes: "nodes",
  relationships: "relationships",
};

const MEMBER: FieldMap = { id: "id", email: "email", name: "name", role: "role", joined_at: "joinedAt" };

const INVITATION: FieldMap = {
  id: "id",
  workspace_id: "workspaceId",
  workspace_name: "workspaceName",
  email: "email",
  invitee_user_id: "inviteeUserId",
  role: "role",
  status: "status",
  invited_by: "invitedBy",
  invited_by_name: "invitedByName",
  created_at: "createdAt",
  expires_at: "expiresAt",
};

const CONNECTION: FieldMap = {
  uri: "uri",
  database: "database",
  username: "username",
  password: "password",
};

const DATABASE_CONFIG: FieldMap = {
  mode: "mode",
  connection: ["connection", CONNECTION],
  connections: ["connections", { rw: ["rw", CONNECTION] }],
};

const CONNECTION_INPUT: FieldMap = { uri: "uri", username: "username", password: "password", database: "database" };

const RESOLUTION_CONFIG: FieldMap = {
  enabled: "enabled",
  auto_merge_threshold: "auto_merge_threshold",
  review_threshold: "review_threshold",
  embedding_weight: "embedding_weight",
  fuzzy_weight: "fuzzy_weight",
  fuzzy_min_score: "fuzzy_min_score",
  semantic_min_score: "semantic_min_score",
  top_k: "top_k",
  type_strict: "type_strict",
  coref_merge: "coref_merge",
  vector_overfetch: "vector_overfetch",
};

const RELATIONS_CONFIG_INPUT: FieldMap = {
  enabled: "enabled",
  allowed_types: "allowed_types",
  fallback_type: "fallback_type",
  min_confidence: "min_confidence",
  custom_descriptions: "custom_descriptions",
};

const RELATIONS_CONFIG: FieldMap = {
  ...RELATIONS_CONFIG_INPUT,
  ontology_types: "ontology_types",
  effective_allowed_types: "effective_allowed_types",
};

/** NAMS invites by exactly one of an email or a user id. */
function invitee(params: Params): Record<string, unknown> {
  const given = ["email", "user_id"].filter((param) => !absent(params[param]));
  if (given.length !== 1) {
    throw new ValidationError("Method 'invite_workspace_member' needs one of 'email' or 'user_id' on the REST transport: NAMS requires exactly one.");
  }
  return send(params, { email: "email", user_id: "user_id", role: "role" });
}

/** NAMS switches to an external database only with its connection. */
function databaseSwitch(params: Params): Record<string, unknown> {
  if (params["mode"] === "external" && absent(params["connection"])) {
    throw new ValidationError("Method 'switch_workspace_database' needs 'connection' on the REST transport: NAMS requires it for an external database.");
  }
  return send(params, { mode: "mode", connection: ["connection", CONNECTION_INPUT] });
}

/** `GET /conversations` and `GET /conversations/{id}/messages` accept `limit` 1..200. */
const REST_PAGE_LIMIT = 200;

/**
 * Bridge method → REST route. `noop` methods send nothing; `unsupported`
 * methods have no REST equivalent.
 */
const REVIEW_PAIR: FieldMap = {
  pairId: "pairId",
  sourceId: "sourceId",
  sourceName: "sourceName",
  sourceType: "sourceType",
  targetId: "targetId",
  targetName: "targetName",
  targetType: "targetType",
  confidence: "confidence",
  method: "method",
  evidence: "evidence",
  createdAt: "createdAt",
  status: "status",
  reviewedAt: "reviewedAt",
  reviewedBy: "reviewedBy",
  mergedInto: "mergedInto",
  relatedPairs: "relatedPairs",
  mergeRelCount: "mergeRelCount",
};

const REVIEW_STATS: FieldMap = {
  counts: [
    "counts",
    {
      pending: "pending",
      confirmed: "confirmed",
      rejected: "rejected",
      skipped: "skipped",
      pendingTypeConflict: "pendingTypeConflict",
      pendingSimilarity: "pendingSimilarity",
    },
  ],
  topTypeConflicts: ["topTypeConflicts", { sourceType: "sourceType", targetType: "targetType", count: "count" }],
  confidenceDistribution: ["confidenceDistribution", { threshold: "threshold", atOrAbove: "atOrAbove" }],
};

export const ROUTES: Record<string, RestRoute | "noop" | "unsupported"> = {
  // Lifecycle ----------------------------------------------------------------
  setup: "noop",
  teardown: "noop",
  // NAMS starts delete batches for 30 s and answers within its 55 s deadline.
  clear_all_data: { method: "DELETE", path: "/memory/all", result: { status: "status" }, minTimeout: 60_000 },
  delete_user_memory: {
    method: "DELETE",
    path: "/memory",
    query: { user_id: "userId" },
    result: { user_id: "userId", status: "status", deleted: ["deleted", USER_MEMORY_COUNTS] },
    minTimeout: 60_000,
  },

  // Short-term: the bridge's session id is the conversation id.
  add_message: {
    method: "POST",
    path: "/conversations/{id}/messages",
    pathParams: { session_id: "id" },
    body: MESSAGE_INPUT,
    result: MESSAGE,
  },
  get_conversation: {
    method: "GET",
    path: "/conversations/{id}/messages",
    pathParams: { session_id: "id" },
    query: { limit: "limit" },
    // The service returns at most the newest 200 messages (default 50), and
    // has no cursor to read older ones.
    pageLimit: { max: REST_PAGE_LIMIT },
    result: (raw, p) => {
      const messages = listOf("messages", MESSAGE)(raw);
      return {
        id: p["session_id"],
        session_id: p["session_id"],
        // The service lists newest first; conversations are returned oldest first.
        messages: messages.reverse(),
        truncated: filled(messages, p, 50),
        created_at: null,
      };
    },
  },
  list_sessions: {
    method: "GET",
    path: "/conversations",
    query: { limit: "limit", cursor: "cursor" },
    paginate: { items: "conversations", pageSize: REST_PAGE_LIMIT, defaultTotal: 100 },
    result: listOf("conversations", SESSION),
  },
  search_messages: {
    method: "POST",
    path: "/conversations/{id}/search",
    pathParams: { session_id: "id" },
    // NAMS refuses a threshold; the namespace applies it to the scores.
    body: { query: "query", limit: "limit" },
    result: listOf("messages", MESSAGE),
    unscopedParams: ["user_id"],
    unscoped: {
      method: "POST",
      path: "/messages/search",
      body: { query: "query", limit: "limit", session_id: "conversationId", user_id: "userId" },
      result: listOf("messages", MESSAGE),
    },
  },
  clear_session: {
    method: "DELETE",
    path: "/conversations/{id}",
    pathParams: { session_id: "id" },
  },
  delete_message: "unsupported",

  // Long-term
  add_entity: {
    method: "POST",
    path: "/entities",
    body: NEW_ENTITY,
    // A create that NAMS merges answers with the resolution and no name.
    result: { ...ENTITY, resolution: "resolution", merged_into: "merged_into" },
  },
  bulk_add_entities: {
    method: "POST",
    path: "/entities/bulk",
    body: { entities: ["entities", NEW_ENTITY] },
    result: {
      created: "created",
      merged: "merged",
      review_pending: "review_pending",
      failed: "failed",
      results: [
        "results",
        {
          index: "index",
          name: "name",
          type: "type",
          id: "id",
          resolution: "resolution",
          merged_into: "merged_into",
          duplicate_of: "duplicate_of",
          user_id: "userId",
          error: "error",
        },
      ],
    },
  },
  search_entities: {
    method: "POST",
    path: "/entities/search",
    body: { query: "query", type: "type", limit: "limit", user_id: "userId" },
    result: listOf("entities", ENTITY),
  },
  get_entity_by_name: {
    method: "GET",
    path: "/entities/by-name",
    query: { name: "name", type: "type", user_id: "userId" },
    // Matches come best first; an empty list means no match.
    result: (raw) => listOf("entities", ENTITY)(raw)[0] ?? null,
  },
  add_relationship: {
    method: "POST",
    path: "/relationships",
    body: {
      source_id: "sourceId",
      target_id: "targetId",
      relationship_type: "relationshipType",
      confidence: "confidence",
      properties: "properties",
      user_id: "userId",
    },
    result: RELATIONSHIP,
  },
  bulk_add_relationships: {
    method: "POST",
    path: "/relationships/bulk",
    body: { relationships: ["relationships", NEW_RELATIONSHIP] },
    result: {
      created: "created",
      reasserted: "reasserted",
      failed: "failed",
      results: ["results", { index: "index", ...RELATIONSHIP, error: "error" }],
    },
  },
  add_preference: "unsupported",
  add_fact: "unsupported",
  search_preferences: "unsupported",
  get_related_entities: {
    method: "GET",
    path: "/entities/{id}/related",
    pathParams: { entity_id: "id" },
    query: { depth: "depth", relationship_type: "relationshipType", limit: "limit", user_id: "userId" },
    ranges: { depth: [1, 3] },
    result: { entities: ["entities", RELATED_ENTITY], truncated: "truncated" },
  },
  merge_duplicate_entities: {
    method: "POST",
    path: "/entities/{id}/merge",
    pathParams: { source_id: "id" },
    body: { target_id: "targetId" },
    result: objectOf("entity", ENTITY),
    // NAMS has no name in a merge. The entity it returns is the one that
    // remains, which may not be the target: the PUT names that one.
    followedBy: (params, entity) => {
      const name = params["canonical_name"];
      if (name === undefined || name === null) return undefined;
      return ["update_entity", { entity_id: (entity as Params)["id"], name }];
    },
  },

  // Reasoning
  start_trace: {
    method: "POST",
    path: "/reasoning/traces",
    body: {
      session_id: "conversationId",
      task: "task",
      metadata: "metadata",
      triggered_by_message_id: "triggeredByMessageId",
    },
    result: TRACE,
  },
  add_step: {
    method: "POST",
    path: "/reasoning/steps",
    body: { trace_id: "traceId", thought: "reasoning", action: "actionTaken", observation: "result" },
    required: ["thought", "action"],
    result: TRACE_STEP,
  },
  record_tool_call: {
    method: "POST",
    path: "/reasoning/tool-calls",
    body: {
      step_id: "stepId",
      tool_name: "toolName",
      input: "input",
      output: "output",
      status: "status",
      duration_ms: "durationMs",
      error: "error",
      message_id: "messageId",
      touched_entity_ids: "touchedEntityIds",
    },
    result: TOOL_CALL,
  },
  complete_trace: {
    method: "POST",
    path: "/reasoning/traces/{traceId}/complete",
    pathParams: { trace_id: "traceId" },
    body: {
      outcome: "outcome",
      success: "success",
      error_kind: "errorKind",
      metrics: "metrics",
      related_entity_ids: "relatedEntityIds",
    },
    result: TRACE,
  },
  get_trace_with_steps: {
    method: "GET",
    path: "/reasoning/traces/{traceId}",
    pathParams: { trace_id: "traceId" },
    result: TRACE_WITH_STEPS,
    notFoundIsNull: true,
  },
  list_traces: {
    method: "GET",
    path: "/reasoning/traces",
    query: { session_id: "conversationId", limit: "limit", offset: "offset", user_id: "userId" },
    result: { traces: ["traces", TRACE_WITH_STEPS], has_more: "hasMore" },
  },
  get_tool_stats: {
    method: "GET",
    path: "/reasoning/tools/stats",
    query: { tool_name: "toolName" },
    result: listOf("tools", TOOL_STATS),
  },
  get_similar_traces: {
    method: "POST",
    path: "/reasoning/traces/similar",
    body: {
      task: "query",
      limit: "limit",
      success_only: "successOnly",
      min_score: "minScore",
      session_id: "conversationId",
      user_id: "userId",
    },
    result: listOf("traces", TRACE_WITH_STEPS),
  },
  search_steps: {
    method: "POST",
    path: "/reasoning/steps/search",
    body: { query: "query", limit: "limit", success_only: "successOnly", min_score: "minScore", user_id: "userId" },
    result: (raw) => {
      const steps = isRecord(raw) ? raw["steps"] : undefined;
      return Array.isArray(steps) ? steps.map((item) => ({ step: read(item, TRACE_STEP), ...read(item, STEP_MATCH) })) : [];
    },
  },
  link_trace_to_message: {
    method: "PUT",
    path: "/reasoning/traces/{traceId}/message",
    pathParams: { trace_id: "traceId" },
    body: { message_id: "messageId" },
  },

  // ---- Hosted-native methods ----------------------------------------------
  create_conversation: {
    method: "POST",
    path: "/conversations",
    body: { user_id: "userId", metadata: "metadata" },
    result: CONVERSATION,
  },
  list_conversations: {
    method: "GET",
    path: "/conversations",
    query: { limit: "limit", user_id: "userId", cursor: "cursor" },
    result: (raw) => ({
      conversations: listOf("conversations", CONVERSATION)(raw),
      next_cursor: isRecord(raw) ? raw["next_cursor"] : undefined,
    }),
  },
  get_conversation_metadata: {
    method: "GET",
    path: "/conversations/{id}",
    pathParams: { conversation_id: "id" },
    result: CONVERSATION,
  },
  delete_conversation: {
    method: "DELETE",
    path: "/conversations/{id}",
    pathParams: { conversation_id: "id" },
    query: { purge: "purge" },
    result: { purged: ["purged", PURGE_COUNTS] },
  },
  get_extraction_status: {
    method: "GET",
    path: "/conversations/{id}/extraction-status",
    pathParams: { conversation_id: "id" },
    result: { messages: ["messages", MESSAGE_EXTRACTION], summary: "summary" },
  },
  get_context: {
    method: "GET",
    path: "/conversations/{id}/context",
    pathParams: { conversation_id: "id" },
    result: {
      reflections: ["reflections", REFLECTION],
      observations: ["observations", OBSERVATION],
      recent_messages: ["recentMessages", MESSAGE],
    },
  },
  bulk_add_messages: {
    method: "POST",
    path: "/conversations/{id}/messages/bulk",
    pathParams: { conversation_id: "id" },
    body: { messages: ["messages", MESSAGE_INPUT] },
    result: listOf("messages", MESSAGE),
  },
  get_observations: {
    method: "GET",
    path: "/conversations/{id}/observations",
    pathParams: { conversation_id: "id" },
    query: { limit: "limit" },
    result: listOf("observations", OBSERVATION),
  },
  get_reflections: {
    method: "GET",
    path: "/conversations/{id}/reflections",
    pathParams: { conversation_id: "id" },
    result: listOf("reflections", REFLECTION),
  },
  list_entities: {
    method: "GET",
    path: "/entities",
    query: {
      type: "type",
      limit: "limit",
      user_id: "userId",
      sort: "sort",
      order: "order",
      cursor: "cursor",
      from: "from",
      to: "to",
    },
    result: (raw) => ({
      entities: listOf("entities", ENTITY)(raw),
      next_cursor: isRecord(raw) ? raw["next_cursor"] : undefined,
    }),
  },
  get_entity: {
    method: "GET",
    path: "/entities/{id}",
    pathParams: { entity_id: "id" },
    query: { user_id: "userId" },
    result: ENTITY,
  },
  update_entity: {
    method: "PUT",
    path: "/entities/{id}",
    pathParams: { entity_id: "id" },
    body: { name: "name", description: "description" },
    result: objectOf("entity", ENTITY),
  },
  delete_entity: {
    method: "DELETE",
    path: "/entities/{id}",
    pathParams: { entity_id: "id" },
  },
  set_entity_feedback: {
    method: "PUT",
    path: "/entities/{id}/feedback",
    pathParams: { entity_id: "id" },
    body: { user_score: "userScore", confirmed: "confirmed" },
    result: { id: "id", updated: "updated" },
  },
  get_entity_history: {
    method: "GET",
    path: "/entities/{id}/history",
    pathParams: { entity_id: "id" },
    query: { user_id: "userId" },
    result: { entity_id: "entityId", mentions: ["mentions", MENTION] },
  },
  merge_entities: {
    method: "POST",
    path: "/entities/{id}/merge",
    pathParams: { source_id: "id" },
    body: { target_id: "targetId" },
    result: { source_id: "sourceId", target_id: "targetId", status: "status" },
  },
  get_entity_graph: {
    method: "GET",
    path: "/entities/graph",
    query: { limit: "limit", user_id: "userId", type: "type", from: "from", to: "to" },
    result: {
      nodes: ["nodes", { id: "id", name: "name", type: "type" }],
      edges: ["edges", GRAPH_EDGE],
      truncated: "truncated",
    },
  },
  count_entities: {
    method: "GET",
    path: "/entities/count",
    query: { user_id: "userId" },
    result: { count: "count" },
  },
  expand_graph: {
    method: "POST",
    path: "/graph/expand",
    body: { node_id: "nodeId", loaded_ids: "loadedIds", depth: "depth", user_id: "userId" },
    ranges: { depth: [1, 3] },
    result: {
      nodes: ["nodes", { id: "id", labels: "labels", properties: "properties" }],
      edges: ["edges", EXPANDED_EDGE],
      truncated: ["truncated", { shown: "shown", total: "total" }],
    },
  },
  explain_step: {
    method: "GET",
    path: "/reasoning/explain/{stepId}",
    pathParams: { step_id: "stepId" },
    result: {
      ...STEP,
      tool_calls: ["toolCalls", TOOL_CALL],
      influenced_entities: ["influencedEntities", { id: "id", name: "name", type: "type" }],
    },
  },
  get_trace_by_conversation: {
    method: "GET",
    path: "/reasoning/trace/{conversationId}",
    pathParams: { conversation_id: "conversationId" },
    result: {
      conversation_id: "conversationId",
      steps: ["steps", CONVERSATION_STEP],
      tool_calls: ["toolCalls", TOOL_CALL],
    },
  },
  get_entity_provenance: {
    method: "GET",
    path: "/reasoning/provenance/{entityId}",
    pathParams: { entity_id: "entityId" },
    result: { entity_id: "entityId", steps: ["steps", STEP] },
  },
  record_step: {
    method: "POST",
    path: "/reasoning/steps",
    body: {
      conversation_id: "conversationId",
      trace_id: "traceId",
      reasoning: "reasoning",
      action_taken: "actionTaken",
      result: "result",
      metadata: "metadata",
    },
    result: CONVERSATION_STEP,
  },
  list_steps: {
    method: "GET",
    path: "/reasoning/steps",
    query: { conversation_id: "conversation_id" },
    result: listOf("steps", CONVERSATION_STEP),
  },
  cypher_query: {
    method: "POST",
    path: "/query",
    body: { cypher: "cypher", params: "params", offset: "offset" },
    result: {
      columns: "columns",
      rows: "rows",
      stats: "stats",
      offset: "offset",
      has_more: "hasMore",
      next_offset: "nextOffset",
    },
  },

  // Auth
  list_api_keys: {
    method: "GET",
    path: "/auth/api-keys",
    accountLevel: true,
    result: (raw) => (isRecord(raw) && Array.isArray(raw["keys"]) ? raw["keys"].map(apiKey) : []),
  },
  create_api_key: {
    method: "POST",
    path: "/auth/api-keys",
    accountLevel: true,
    body: {
      label: "label",
      category: "category",
      workspace_id: "workspaceId",
      allow_provision: "allowProvision",
      expires_in_minutes: "expiresInMinutes",
    },
    ranges: { expires_in_minutes: [5, 1440] },
    result: apiKey,
  },
  revoke_api_key: {
    method: "DELETE",
    path: "/auth/api-keys/{id}",
    pathParams: { key_id: "id" },
    accountLevel: true,
  },
  reveal_api_key: {
    method: "GET",
    path: "/auth/api-keys/{id}/reveal",
    pathParams: { key_id: "id" },
    accountLevel: true,
    result: apiKey,
  },
  rotate_api_key: {
    method: "POST",
    path: "/auth/api-keys/{id}/rotate",
    pathParams: { key_id: "id" },
    accountLevel: true,
    result: apiKey,
  },
  refresh_access_token: {
    method: "POST",
    path: "/auth/refresh",
    accountLevel: true,
    body: { refresh_token: "refresh_token" },
    result: { access_token: "token", refresh_token: "refresh_token" },
  },

  // Ontologies: snake_case bodies and replies, which the namespace builds and
  // reads itself.
  list_ontologies: { method: "GET", path: "/ontologies" },
  get_ontology: { method: "GET", path: "/ontologies/{id}", pathParams: { id: "id" } },
  get_ontology_version: {
    method: "GET",
    path: "/ontologies/{id}/versions/{revision}",
    pathParams: { id: "id", revision: "revision" },
  },
  get_active_ontology: { method: "GET", path: "/ontologies/active" },
  clone_ontology: { method: "POST", path: "/ontologies/{id}/clone", pathParams: { name: "id" } },
  create_ontology: { method: "POST", path: "/ontologies", body: prebuiltBody },
  update_ontology: { method: "PUT", path: "/ontologies/{id}", pathParams: { id: "id" }, body: prebuiltBody },
  activate_ontology: { method: "POST", path: "/ontologies/active", body: prebuiltBody },
  delete_ontology: { method: "DELETE", path: "/ontologies/{id}", pathParams: { id: "id" } },
  import_ontology: { method: "POST", path: "/ontologies/import", body: prebuiltBody },
  diff_ontology: {
    method: "GET",
    path: "/ontologies/{id}/diff",
    pathParams: { id: "id" },
    query: { from: "from", to: "to" },
  },
  migrate_ontology: { method: "POST", path: "/ontologies/{id}/migrate", pathParams: { id: "id" }, body: prebuiltBody },
  get_ontology_migration: {
    method: "GET",
    path: "/ontologies/migrations/{job_id}",
    pathParams: { jobId: "job_id" },
  },
  list_pending_types: {
    method: "GET",
    path: "/ontologies/{id}/pending-types",
    pathParams: { ontologyId: "id" },
    unscoped: { method: "GET", path: "/ontologies/pending-types" },
  },
  map_pending_type: {
    method: "POST",
    path: "/ontologies/{id}/pending-types/{ptId}/map",
    pathParams: { ontologyId: "id", pendingTypeId: "ptId" },
    body: { target: "target" },
  },

  // Skills
  get_skill_capabilities: { method: "GET", path: "/skills/capabilities", result: skillResult(SKILL_CAPABILITIES) },
  generate_skill: {
    method: "POST",
    path: "/skills/generate",
    body: {
      scope: ["scope", SKILL_SCOPE],
      name_hint: "nameHint",
      skill_id: "skillId",
      procedure_format: "procedureFormat",
    },
    result: skillResult({ ...SKILL_RUN_STARTED, deduplicated: "deduplicated" }),
  },
  get_skill_run: {
    method: "GET",
    path: "/skills/runs/{id}",
    pathParams: { run_id: "id" },
    result: skillResult(SKILL_RUN),
  },
  list_skills: {
    method: "GET",
    path: "/skills",
    result: (raw) => withoutNulls(listOf("skills", SKILL_SUMMARY)(raw)),
  },
  get_skill: { method: "GET", path: "/skills/{id}", pathParams: { skill_id: "id" }, result: skillResult(SKILL_DETAIL) },
  review_skill: {
    method: "POST",
    path: "/skills/{id}/review",
    pathParams: { skill_id: "id" },
    body: { decision: "decision", feedback: "feedback" },
    result: skillResult({ reviewStatus: "reviewStatus", skillId: "skillId" }),
  },
  publish_skill: {
    method: "POST",
    path: "/skills/{id}/publish",
    pathParams: { skill_id: "id" },
    result: skillResult({ status: "status", skillId: "skillId", attested: "attested" }),
  },
  delete_skill: {
    method: "DELETE",
    path: "/skills/{id}",
    pathParams: { skill_id: "id" },
    result: skillResult({ status: "status", skillId: "skillId" }),
  },
  list_published_skills: { method: "GET", path: "/skills/published", result: skillResult(PUBLISHED_SKILLS) },
  download_skill: {
    method: "GET",
    path: "/skills/{id}/download",
    pathParams: { skill_id: "id" },
    query: { version: "version" },
    binary: true,
  },
  verify_skill: {
    method: "GET",
    path: "/skills/{id}/verify",
    pathParams: { skill_id: "id" },
    query: { version: "version" },
    result: skillResult(SKILL_VERIFICATION),
  },
  explain_skill_provenance: {
    method: "GET",
    path: "/skills/{id}/explain-provenance",
    pathParams: { skill_id: "id" },
    query: { version: "version" },
    result: skillResult(SKILL_PROVENANCE),
  },
  get_skill_drift: {
    method: "GET",
    path: "/skills/{id}/drift",
    pathParams: { skill_id: "id" },
    query: { version: "version" },
    result: skillResult(SKILL_DRIFT_REPORT),
  },
  get_skill_governance: { method: "GET", path: "/skills/governance", result: skillResult(SKILL_GOVERNANCE) },
  preview_skill_edit: {
    method: "POST",
    path: "/skills/{id}/edit",
    pathParams: { skill_id: "id" },
    body: SKILL_EDIT_BODY,
    result: skillResult(SKILL_EDIT_PREVIEW),
  },
  commit_skill_edit: {
    method: "POST",
    path: "/skills/{id}/edit/commit",
    pathParams: { skill_id: "id" },
    body: SKILL_EDIT_BODY,
    result: skillResult(SKILL_RUN_STARTED),
  },
  extract_skill_subprocedure: {
    method: "POST",
    path: "/skills/{id}/extract-subprocedure",
    pathParams: { skill_id: "id" },
    body: { step_ids: "stepIds", name: "name" },
    result: skillResult({ ...SKILL_RUN_STARTED, composeStepIds: "composeStepIds" }),
  },
  // Workspace. The routes under /users/me, and creating a workspace, act on
  // the caller rather than a workspace.
  create_workspace: {
    method: "POST",
    path: "/workspaces",
    accountLevel: true,
    body: { name: "name", delete_after_minutes: "deleteAfterMinutes" },
    ranges: { delete_after_minutes: [5, 1440] },
    result: WORKSPACE,
  },
  list_workspaces: { method: "GET", path: "/users/me/workspaces", accountLevel: true, result: listOf("workspaces", WORKSPACE) },
  get_workspace: { method: "GET", path: "/workspace", result: WORKSPACE },
  rename_workspace: { method: "PUT", path: "/workspace", body: { name: "name" } },
  delete_workspace: { method: "DELETE", path: "/workspace" },
  provision_workspace: {
    method: "POST",
    path: "/workspace/provision",
    body: { restore_from_archive: "restoreFromArchive" },
    result: PROVISION,
    minTimeout: 60_000,
  },
  reprovision_workspace: {
    method: "POST",
    path: "/workspace/reprovision",
    body: { restore_from_archive: "restoreFromArchive" },
    result: PROVISION,
    minTimeout: 60_000,
  },
  list_workspace_archives: { method: "GET", path: "/workspace/archives", result: listOf("archives", ARCHIVE) },
  list_workspace_members: { method: "GET", path: "/workspace/members", result: listOf("members", MEMBER) },
  invite_workspace_member: {
    method: "POST",
    path: "/workspace/members",
    body: invitee,
    result: {
      status: "status",
      invitation: ["invitation", INVITATION],
      invite_token: "invite_token",
      invite_url: "invite_url",
    },
  },
  remove_workspace_member: { method: "DELETE", path: "/workspace/members/{userId}", pathParams: { user_id: "userId" } },
  list_workspace_invitations: { method: "GET", path: "/workspace/invitations", result: listOf("invitations", INVITATION) },
  revoke_workspace_invitation: {
    method: "DELETE",
    path: "/workspace/invitations/{invitationId}",
    pathParams: { invitation_id: "invitationId" },
  },
  list_my_invitations: {
    method: "GET",
    path: "/users/me/invitations",
    accountLevel: true,
    result: listOf("invitations", INVITATION),
  },
  accept_invitation: {
    method: "POST",
    path: "/users/me/invitations/{invitationId}/accept",
    pathParams: { invitation_id: "invitationId" },
    accountLevel: true,
    result: objectOf("invitation", INVITATION),
  },
  decline_invitation: {
    method: "POST",
    path: "/users/me/invitations/{invitationId}/decline",
    pathParams: { invitation_id: "invitationId" },
    accountLevel: true,
  },
  leave_workspace: {
    method: "DELETE",
    path: "/users/me/workspaces/{workspaceId}",
    pathParams: { workspace_id: "workspaceId" },
    accountLevel: true,
  },
  get_workspace_database: { method: "GET", path: "/workspace/database", result: DATABASE_CONFIG },
  switch_workspace_database: {
    method: "PUT",
    path: "/workspace/database",
    body: databaseSwitch,
    result: { mode: "mode", status: "status", reused: "reused", retry: "retry", message: "message" },
    minTimeout: 60_000,
  },
  test_workspace_database_connection: {
    method: "POST",
    path: "/workspace/database/test",
    body: CONNECTION_INPUT,
    result: { success: "success", error: "error" },
  },
  reveal_workspace_database_credentials: { method: "GET", path: "/workspace/database/credentials", result: DATABASE_CONFIG },
  get_resolution_config: { method: "GET", path: "/workspace/resolution", result: RESOLUTION_CONFIG },
  set_resolution_config: { method: "PUT", path: "/workspace/resolution", body: RESOLUTION_CONFIG, result: RESOLUTION_CONFIG },
  get_relations_config: { method: "GET", path: "/workspace/relations", result: RELATIONS_CONFIG },
  set_relations_config: { method: "PUT", path: "/workspace/relations", body: RELATIONS_CONFIG_INPUT, result: RELATIONS_CONFIG },
  list_reviews: {
    method: "GET",
    path: "/reviews",
    query: { status: "status", band: "band", limit: "limit", offset: "offset" },
    result: (raw, p) => {
      const pairs = listOf("pairs", REVIEW_PAIR)(raw);
      return { pairs, truncated: filled(pairs, p, 50) };
    },
  },
  get_review_stats: { method: "GET", path: "/reviews/stats", result: REVIEW_STATS },
  decide_review: {
    method: "POST",
    path: "/reviews/{pairId}/decision",
    pathParams: { pair_id: "pairId" },
    body: {
      source_id: "sourceId",
      target_id: "targetId",
      action: "action",
      merge_into: "mergeInto",
      resolved_type: "resolvedType",
      skip_reason: "skipReason",
    },
    result: {
      status: "status",
      sourceId: "sourceId",
      targetId: "targetId",
      mergedInto: "mergedInto",
      resolvedType: "resolvedType",
      reviewedBy: "reviewedBy",
    },
  },
  reopen_review: {
    method: "POST",
    path: "/reviews/{pairId}/reopen",
    pathParams: { pair_id: "pairId" },
    body: { source_id: "sourceId", target_id: "targetId" },
    result: { status: "status", sourceId: "sourceId", targetId: "targetId", reversedMerge: "reversedMerge" },
  },
};
