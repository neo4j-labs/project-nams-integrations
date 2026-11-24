/**
 * Long-term memory operations.
 *
 * Bridge methods (Silver tier) plus Volume 5 / hosted-native methods for
 * entity feedback, history, merge-by-id, graph view, and provenance.
 */

import { TransportError, ValidationError } from "../errors.js";
import type { Transport } from "../transport/index.js";
import { userParam } from "../user-id.js";
import type {
  AddRelationshipOptions,
  BulkEntitiesResult,
  BulkRelationshipsResult,
  CountEntitiesOptions,
  Entity,
  EntityFeedbackResult,
  EntityResolution,
  EntityGraph,
  EntityGraphEdge,
  EntityGraphNode,
  EntityPage,
  ExpandedGraph,
  ExpandedNode,
  ExpandGraphOptions,
  EntityHistory,
  EntityMention,
  EntityMergeResult,
  EntityRelationshipRef,
  Fact,
  GetEntityByNameOptions,
  GetEntityGraphOptions,
  GetEntityHistoryOptions,
  GetEntityOptions,
  GetRelatedEntitiesOptions,
  ListEntitiesOptions,
  NewEntity,
  NewRelationship,
  Preference,
  RelatedEntity,
  RelatedEntityList,
  Relationship,
  SearchEntitiesOptions,
  SearchPreferencesOptions,
  SetEntityFeedbackOptions,
  UpdateEntityOptions,
  WaitForExtractionOptions,
} from "../types.js";

interface WireEntity {
  id: string;
  name: string;
  type: string;
  subtype?: string | null;
  description?: string | null;
  embedding?: number[] | null;
  canonical_name?: string | null;
  created_at?: string | null;
  updated_at?: string | null;
  confidence?: number | null;
  source_stage?: string | null;
  relationships?: WireEntityRelRef[] | null;
  user_id?: string | null;
  metadata?: Record<string, unknown> | null;
}

/**
 * Hosted NAMS names the type `relationship_type` (with the deprecated alias
 * `rel_type`) and reports each edge relative to the entity (`direction`); the
 * bridge sends `type`.
 */
interface WireEntityRelRef {
  id: string;
  relationship_type?: string | null;
  rel_type?: string | null;
  type?: string | null;
  direction?: string | null;
  target_id: string;
  target_name?: string | null;
  target_type?: string | null;
  confidence?: number | null;
  predicate?: string | null;
  properties?: Record<string, unknown> | null;
}

/**
 * Hosted create response when NAMS resolves-before-create merges the new
 * name onto an existing entity: `{id, resolution: "merged", merged_into,
 * confidence}` — no name/type fields.
 */
interface WireMergedResolution {
  id?: string;
  resolution: string;
  merged_into?: string;
  confidence?: unknown;
  metadata?: Record<string, unknown> | null;
}

interface WirePreference {
  id: string;
  category: string;
  preference: string;
  context?: string | null;
  embedding?: number[] | null;
}

interface WireFact {
  id: string;
  subject: string;
  predicate: string;
  object: string;
  embedding?: number[] | null;
}

interface WireRelationship {
  id: string;
  source_id: string;
  target_id: string;
  relationship_type: string;
  properties?: Record<string, unknown> | null;
  predicate?: string | null;
  confidence?: number | null;
  created?: boolean | null;
}

interface WireEntityHistory {
  entity_id: string;
  mentions: WireMention[];
}

interface WireMention {
  conversation_id: string;
  message_id?: string | null;
  content: string;
  timestamp: string;
}

interface WireGraphNode {
  id: string;
  name: string;
  type: string;
}

interface WireGraphEdge {
  id: string;
  source: string;
  target: string;
  type: string;
}

interface WireGraph {
  nodes?: WireGraphNode[];
  edges?: WireGraphEdge[];
  truncated?: boolean;
}

/** REST answers with the page and its cursor; the bridge with the entities alone. */
type WireEntityPage = WireEntity[] | { entities?: WireEntity[]; next_cursor?: string };

interface WireRelatedEntity extends WireEntity {
  hops?: number | null;
}

/** REST answers with the entities and whether NAMS reached more; the bridge with the entities alone. */
type WireRelatedEntityList = WireRelatedEntity[] | { entities?: WireRelatedEntity[]; truncated?: boolean };

interface WireBulkEntities {
  created?: number;
  merged?: number;
  review_pending?: number;
  failed?: number;
  results?: Array<{
    index: number;
    name: string;
    type: string;
    id?: string;
    resolution?: string;
    merged_into?: string;
    duplicate_of?: string;
    user_id?: string;
    error?: string;
  }>;
}

interface WireBulkRelationships {
  created?: number;
  reasserted?: number;
  failed?: number;
  results?: Array<Partial<WireRelationship> & { index: number; source_id: string; target_id: string; error?: string }>;
}

interface WireExpandedGraph {
  nodes?: ExpandedNode[];
  edges?: Array<{
    id: string;
    source_id: string;
    target_id: string;
    type: string;
    legacy_type?: string;
    confidence?: number;
    method?: string;
    predicate?: string;
    source_message_count?: number;
  }>;
  truncated?: { shown?: number; total?: number };
}

// NAMS projects unset node properties as JSON null (e.g. `confidence` on a
// manually-created entity) — normalize those to undefined so Entity's
// optional fields stay `T | undefined` at runtime, matching their types.
function toEntity(w: WireEntity): Entity {
  return {
    id: w.id,
    name: w.name,
    type: w.type,
    subtype: w.subtype ?? undefined,
    description: w.description ?? undefined,
    embedding: w.embedding ?? undefined,
    canonicalName: w.canonical_name ?? undefined,
    createdAt: w.created_at ?? "",
    updatedAt: w.updated_at ?? undefined,
    confidence: w.confidence ?? undefined,
    sourceStage: w.source_stage ?? undefined,
    relationships: w.relationships?.map(toRelRef) ?? undefined,
    userId: w.user_id || undefined,
    metadata: w.metadata ?? undefined,
  };
}

/** A time bound as RFC 3339 in UTC, which NAMS reads with Cypher `datetime()`. */
function timeParam(method: string, name: string, value: Date | undefined): string | undefined {
  if (value === undefined) return undefined;
  if (!(value instanceof Date) || Number.isNaN(value.getTime())) {
    throw new ValidationError(`${method}: ${name} must be a valid Date`);
  }
  return value.toISOString();
}

function toRelatedEntity(w: WireRelatedEntity): RelatedEntity {
  return { ...toEntity(w), hops: w.hops ?? undefined };
}

function relRefType(w: Record<string, unknown>): string | undefined {
  return [w.relationship_type, w.rel_type, w.type].find(isNonemptyString);
}

function toRelRef(w: WireEntityRelRef): EntityRelationshipRef {
  return {
    id: w.id,
    type: relRefType(w as unknown as Record<string, unknown>) as string,
    direction: w.direction === "out" || w.direction === "in" ? w.direction : undefined,
    targetId: w.target_id,
    targetName: w.target_name ?? undefined,
    targetType: w.target_type ?? undefined,
    confidence: w.confidence ?? undefined,
    // The service sends "" when the type was stored as written.
    predicate: w.predicate || undefined,
    properties: w.properties ?? undefined,
  };
}

function toPreference(w: WirePreference): Preference {
  return {
    id: w.id,
    category: w.category,
    preference: w.preference,
    context: w.context ?? undefined,
    embedding: w.embedding ?? undefined,
  };
}

function toFact(w: WireFact): Fact {
  return {
    id: w.id,
    subject: w.subject,
    predicate: w.predicate,
    object: w.object,
    embedding: w.embedding ?? undefined,
  };
}

function toRelationship(w: WireRelationship): Relationship {
  return {
    id: w.id,
    sourceId: w.source_id,
    targetId: w.target_id,
    relationshipType: w.relationship_type,
    properties: w.properties ?? {},
    predicate: w.predicate || undefined,
    confidence: w.confidence ?? undefined,
    created: w.created ?? undefined,
  };
}

function toMention(w: WireMention): EntityMention {
  return {
    conversationId: w.conversation_id,
    messageId: w.message_id ?? undefined,
    content: w.content,
    timestamp: w.timestamp,
  };
}

function toGraphNode(w: WireGraphNode): EntityGraphNode {
  return { id: w.id, name: w.name, type: w.type };
}

function toGraphEdge(w: WireGraphEdge): EntityGraphEdge {
  return { id: w.id, source: w.source, target: w.target, type: w.type };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function isNonemptyString(value: unknown): value is string {
  return typeof value === "string" && value.trim().length > 0;
}

function isConfidence(value: unknown): value is number {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 && value <= 1;
}

function isIsoTimestamp(value: unknown): value is string {
  if (typeof value !== "string") return false;
  const parts = /^(\d{4})-(\d{2})-(\d{2})T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.exec(value);
  if (!parts || !Number.isFinite(Date.parse(value))) return false;
  const year = Number(parts[1]);
  const month = Number(parts[2]);
  const day = Number(parts[3]);
  const leap = year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0);
  const days = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];
  return month >= 1 && month <= 12 && day >= 1 && day <= days[month - 1]!;
}

function requireMergedField(valid: boolean, field: string): asserts valid {
  if (!valid) throw new ValidationError(`Invalid merged entity response: ${field}`);
}

/** Validate populated fields before deciding whether an incomplete GET can fall back. */
function mergedEntityDetail(detail: unknown, mergedId: string): WireEntity | undefined {
  if (detail === undefined || detail === null) return undefined;
  requireMergedField(isRecord(detail), "expected an entity object");
  if ("id" in detail) {
    requireMergedField(isNonemptyString(detail.id) && detail.id === mergedId, "canonical id");
  }
  if ("type" in detail) requireMergedField(isNonemptyString(detail.type), "type");
  if (detail.name !== undefined && detail.name !== null) {
    requireMergedField(typeof detail.name === "string", "name");
  }
  if ("created_at" in detail) {
    requireMergedField(isIsoTimestamp(detail.created_at), "created_at");
  }
  if (detail.updated_at != null) {
    requireMergedField(isIsoTimestamp(detail.updated_at), "updated_at");
  }
  for (const field of ["subtype", "description", "canonical_name", "source_stage"]) {
    if (detail[field] != null) requireMergedField(typeof detail[field] === "string", field);
  }
  if (detail.confidence != null) requireMergedField(isConfidence(detail.confidence), "confidence");
  if (detail.embedding != null) {
    requireMergedField(
      Array.isArray(detail.embedding) &&
        detail.embedding.every((value) => typeof value === "number" && Number.isFinite(value)),
      "embedding",
    );
  }
  if (detail.metadata != null) requireMergedField(isRecord(detail.metadata), "metadata");
  if (detail.relationships != null) {
    requireMergedField(Array.isArray(detail.relationships), "relationships");
    for (const ref of detail.relationships) {
      requireMergedField(isRecord(ref), "relationship reference");
      for (const field of ["id", "target_id"]) {
        requireMergedField(isNonemptyString(ref[field]), `relationship ${field}`);
      }
      requireMergedField(relRefType(ref) !== undefined, "relationship type");
      if (ref.direction != null) {
        requireMergedField(ref.direction === "out" || ref.direction === "in", "relationship direction");
      }
      for (const field of ["target_name", "target_type", "predicate"]) {
        if (ref[field] != null) {
          requireMergedField(typeof ref[field] === "string", `relationship ${field}`);
        }
      }
      if (ref.confidence != null) {
        requireMergedField(isConfidence(ref.confidence), "relationship confidence");
      }
      if (ref.properties != null) {
        requireMergedField(isRecord(ref.properties), "relationship properties");
      }
    }
  }
  if (!isNonemptyString(detail.name)) return undefined;
  requireMergedField(isNonemptyString(detail.id), "missing canonical id");
  requireMergedField(isNonemptyString(detail.type), "missing type");
  return detail as unknown as WireEntity;
}

/** NAMS stores entity properties as strings: any other value is refused before any request. */
function stringProperties(
  method: string,
  properties: Record<string, string> | undefined,
): Record<string, string> | undefined {
  for (const [key, value] of Object.entries(properties ?? {})) {
    if (typeof value !== "string") throw new ValidationError(`${method}: property "${key}" must be a string`);
  }
  return properties;
}

/** NAMS refuses a relationship confidence of 0 or below or above 1, and JSON has no NaN or Infinity. */
function relationshipConfidence(method: string, confidence: number | undefined): number | undefined {
  if (confidence !== undefined && !(Number.isFinite(confidence) && confidence > 0 && confidence <= 1)) {
    throw new ValidationError(`${method}: confidence must be above 0 and at most 1`);
  }
  return confidence;
}

export class LongTermMemory {
  constructor(private readonly transport: Transport) {}

  // ---- Silver tier (bridge) ----------------------------------------------

  async addEntity(
    name: string,
    entityType: string,
    options?: {
      description?: string;
      /**
       * Typed property values, with their keys as written; the active
       * ontology's required properties must be present. String values only:
       * any other value is refused with `ValidationError`. REST only.
       */
      properties?: Record<string, string>;
      /**
       * The user whose memory the entity belongs to. It is deduplicated only
       * against that user's entities. Left out, the entity is shared and
       * deduplicated only against shared ones. REST only; blank is refused.
       */
      userId?: string;
    },
  ): Promise<Entity> {
    const wire = await this.transport.request<WireEntity | WireMergedResolution>("add_entity", {
      name,
      entity_type: entityType,
      type: entityType,
      description: options?.description,
      properties: stringProperties("addEntity", options?.properties),
      user_id: userParam("addEntity", options?.userId),
    });
    // A merged answer carries no name or type.
    if (wire && typeof wire === "object" && "resolution" in wire && wire.resolution === "merged") {
      return this.resolveMergedEntity(wire, name, entityType, options?.userId);
    }
    return toEntity(wire as WireEntity);
  }

  /**
   * Turn a `resolution: "merged"` create response into the canonical Entity,
   * with its `resolution` set.
   *
   * A 404 or an empty/missing-name canonical response falls back to the name
   * and type sent, provided the response includes a valid merge identifier.
   * Other failures propagate. A fallback's createdAt is its local
   * construction time.
   */
  private async resolveMergedEntity(
    wire: WireMergedResolution,
    name: string,
    entityType: string,
    userId: string | undefined,
  ): Promise<Entity> {
    const mergedId = [wire.merged_into, wire.id].find(
      (value) => value != null && !(typeof value === "string" && value.trim() === ""),
    );
    requireMergedField(isNonemptyString(mergedId), "missing merge identifier");
    if (wire.metadata != null) requireMergedField(isRecord(wire.metadata), "metadata");
    if (wire.confidence != null) requireMergedField(isConfidence(wire.confidence), "merge confidence");
    const resolution: EntityResolution = {
      outcome: "merged",
      mergedInto: mergedId,
      ...(wire.confidence == null ? {} : { confidence: wire.confidence }),
    };

    let detail: unknown;
    try {
      detail = await this.transport.request<unknown>("get_entity", { entity_id: mergedId, user_id: userId });
    } catch (error) {
      if (!(error instanceof TransportError) || error.statusCode !== 404) throw error;
    }
    const canonical = mergedEntityDetail(detail, mergedId);
    const canonicalMetadata = isRecord(detail) && isRecord(detail.metadata) ? detail.metadata : undefined;
    const entity = canonical ?? {
      id: mergedId,
      name,
      type: entityType,
      created_at: new Date().toISOString(),
      user_id: userId,
    };
    const metadata = wire.metadata || canonicalMetadata ? { ...wire.metadata, ...canonicalMetadata } : undefined;
    return { ...toEntity({ ...entity, metadata }), resolution };
  }

  async addPreference(
    category: string,
    preference: string,
    options?: { context?: string },
  ): Promise<Preference> {
    const wire = await this.transport.request<WirePreference>("add_preference", {
      category,
      preference,
      context: options?.context,
    });
    return toPreference(wire);
  }

  async addFact(subject: string, predicate: string, obj: string): Promise<Fact> {
    const wire = await this.transport.request<WireFact>("add_fact", {
      subject,
      predicate,
      obj,
    });
    return toFact(wire);
  }

  async searchEntities(query: string, options?: SearchEntitiesOptions): Promise<Entity[]> {
    const wire = await this.transport.request<WireEntity[]>("search_entities", {
      query,
      type: options?.type,
      limit: options?.limit ?? 10,
      user_id: userParam("searchEntities", options?.userId),
    });
    return wire.map(toEntity);
  }

  /**
   * Poll entity search until async extraction has caught up, or time out.
   *
   * NAMS extracts entities in a background pipeline, so writes return before
   * the entities are searchable. This helper lets application and test code
   * await consistency explicitly instead of racing a fixed delay.
   *
   * Provide one of:
   * - `predicate` — called with the current results; return true when satisfied.
   * - `expectedNames` — succeed once every name appears (case-insensitive).
   *   **Recommended**: NAMS entity search is vector/nearest-neighbor, so a
   *   `minResults` threshold is satisfied almost immediately on a non-empty
   *   workspace; prefer `expectedNames`/`predicate` to confirm a *specific*
   *   extraction landed.
   * - otherwise — succeed once at least `minResults` entities match.
   *
   * Returns `true` if satisfied within `timeoutMs`, `false` on timeout.
   * Validation and transport errors propagate to the caller.
   */
  async waitForExtraction(options: WaitForExtractionOptions): Promise<boolean> {
    const {
      query,
      expectedNames,
      minResults = 1,
      predicate,
      timeoutMs = 30_000,
      intervalMs = 1_000,
    } = options;
    const q = query ?? (expectedNames && expectedNames.length > 0 ? expectedNames[0] : undefined);
    if (q === undefined && predicate === undefined) {
      throw new ValidationError(
        "waitForExtraction requires one of: query, expectedNames, or predicate.",
      );
    }
    const want = (expectedNames ?? []).map((n) => n.toLowerCase());
    const fetch = Math.max(minResults, want.length, options.limit ?? 10);
    const deadline = Date.now() + timeoutMs;
    for (;;) {
      const results = await this.searchEntities(q ?? "", { limit: fetch });
      let ok: boolean;
      if (predicate !== undefined) {
        ok = predicate(results);
      } else if (want.length > 0) {
        const found = new Set(results.map((e) => e.name.toLowerCase()));
        ok = want.every((n) => found.has(n));
      } else {
        ok = results.length >= minResults;
      }
      if (ok) return true;
      if (Date.now() >= deadline) return false;
      await new Promise((r) => setTimeout(r, intervalMs));
    }
  }

  async searchPreferences(
    query: string,
    options?: SearchPreferencesOptions,
  ): Promise<Preference[]> {
    const wire = await this.transport.request<WirePreference[]>("search_preferences", {
      query,
      category: options?.category,
      limit: options?.limit ?? 10,
    });
    return wire.map(toPreference);
  }

  /**
   * Look up an entity by name. On the hosted service the match follows the
   * resolver (case, punctuation and corporate suffixes are ignored, aliases
   * count), one name can match entities of several types, and the best match
   * is returned.
   */
  async getEntityByName(name: string, options?: GetEntityByNameOptions): Promise<Entity | null> {
    const wire = await this.transport.request<WireEntity | null>("get_entity_by_name", {
      name,
      type: options?.type,
      user_id: userParam("getEntityByName", options?.userId),
    });
    return wire ? toEntity(wire) : null;
  }

  /**
   * The entities that relationships between entities reach from `entityId`,
   * in both directions, up to `depth` hops. The hosted service returns them
   * nearest first, each with its `hops`, at most `limit` of them, and sets
   * `truncated` when it reached more. An unknown entity, or one outside the
   * memory of `userId`, fails with the service's 404.
   */
  async getRelatedEntities(
    entityId: string,
    options?: GetRelatedEntitiesOptions,
  ): Promise<RelatedEntityList> {
    const wire = await this.transport.request<WireRelatedEntityList>("get_related_entities", {
      entity_id: entityId,
      relationship_type: options?.relationshipType,
      depth: options?.depth ?? 1,
      limit: options?.limit,
      user_id: userParam("getRelatedEntities", options?.userId),
    });
    if (Array.isArray(wire)) return { entities: wire.map(toRelatedEntity) };
    return { entities: (wire.entities ?? []).map(toRelatedEntity), truncated: wire.truncated };
  }

  async addRelationship(
    sourceId: string,
    targetId: string,
    relationshipType: string,
    options?: AddRelationshipOptions,
  ): Promise<Relationship> {
    const wire = await this.transport.request<WireRelationship>("add_relationship", {
      source_id: sourceId,
      target_id: targetId,
      relationship_type: relationshipType,
      confidence: relationshipConfidence("addRelationship", options?.confidence),
      properties: options?.properties,
      user_id: userParam("addRelationship", options?.userId),
    });
    return toRelationship(wire);
  }

  /**
   * Create entities in one request, in order: each one is resolved against
   * those before it, so a duplicate in the list merges. An entity that NAMS
   * does not write is reported in its outcome, with `error`, and the others are
   * written. NAMS takes at most 100 entities per call, and refuses a longer or
   * empty list with `BadRequestError`. REST only: the bridge transport refuses
   * it with `NotSupportedError`.
   */
  async bulkAddEntities(entities: NewEntity[]): Promise<BulkEntitiesResult> {
    const wire = await this.transport.request<WireBulkEntities>("bulk_add_entities", {
      entities: entities.map((e) => ({
        name: e.name,
        type: e.type,
        description: e.description,
        properties: stringProperties("bulkAddEntities", e.properties),
        user_id: userParam("bulkAddEntities", e.userId),
      })),
    });
    return {
      created: wire.created ?? 0,
      merged: wire.merged ?? 0,
      reviewPending: wire.review_pending ?? 0,
      failed: wire.failed ?? 0,
      results: (wire.results ?? []).map((r) => ({
        index: r.index,
        name: r.name,
        type: r.type,
        id: r.id,
        resolution: r.resolution,
        mergedInto: r.merged_into,
        duplicateOf: r.duplicate_of,
        userId: r.user_id,
        error: r.error,
      })),
    };
  }

  /**
   * Create relationships in one request. A relationship that NAMS does not
   * write is reported in its outcome, with `error`, and the others are
   * written. NAMS takes at most 100 relationships per call, and refuses a
   * longer or empty list with `BadRequestError`. REST only: the bridge
   * transport refuses it with `NotSupportedError`.
   */
  async bulkAddRelationships(relationships: NewRelationship[]): Promise<BulkRelationshipsResult> {
    const wire = await this.transport.request<WireBulkRelationships>("bulk_add_relationships", {
      relationships: relationships.map((r) => ({
        source_id: r.sourceId,
        target_id: r.targetId,
        relationship_type: r.relationshipType,
        confidence: relationshipConfidence("bulkAddRelationships", r.confidence),
        properties: r.properties,
        user_id: userParam("bulkAddRelationships", r.userId),
      })),
    });
    return {
      created: wire.created ?? 0,
      reasserted: wire.reasserted ?? 0,
      failed: wire.failed ?? 0,
      results: (wire.results ?? []).map((r) => ({
        index: r.index,
        sourceId: r.source_id,
        targetId: r.target_id,
        id: r.id,
        relationshipType: r.relationship_type,
        predicate: r.predicate ?? undefined,
        confidence: r.confidence ?? undefined,
        created: r.created ?? false,
        error: r.error,
      })),
    };
  }

  /**
   * Merge `sourceId` into `targetId`, and return the entity that remains.
   *
   * On the REST transport this is two requests when `canonicalName` is given:
   * the merge, then a PUT that names the entity that remains. NAMS may resolve
   * the target to its canonical entity, which is then the entity that remains
   * and gets the name. When the PUT fails, the merge has happened, and the call
   * fails with the error of the PUT.
   */
  async mergeDuplicateEntities(
    sourceId: string,
    targetId: string,
    options?: { canonicalName?: string },
  ): Promise<Entity> {
    const wire = await this.transport.request<WireEntity>("merge_duplicate_entities", {
      source_id: sourceId,
      target_id: targetId,
      canonical_name: options?.canonicalName,
    });
    return toEntity(wire);
  }

  // ---- Volume 5 / hosted-native methods -----------------------------------

  /**
   * One page of entities, most recently updated first unless `sort` and
   * `order` say otherwise, leaving out those merged into another. NAMS returns
   * at most `limit` of them (50 by default, 200 at most); pass the page's
   * `nextCursor` as `cursor` to read the next one.
   */
  async listEntities(options?: ListEntitiesOptions): Promise<EntityPage> {
    const wire = await this.transport.request<WireEntityPage>("list_entities", {
      type: options?.type,
      limit: options?.limit,
      user_id: userParam("listEntities", options?.userId),
      sort: options?.sort,
      order: options?.order,
      cursor: options?.cursor,
      from: timeParam("listEntities", "from", options?.from),
      to: timeParam("listEntities", "to", options?.to),
    });
    if (Array.isArray(wire)) return { entities: wire.map(toEntity) };
    return { entities: (wire.entities ?? []).map(toEntity), nextCursor: wire.next_cursor || undefined };
  }

  /**
   * Fetch one entity (with relationships) by id. With `userId` (hosted service),
   * an entity outside that user's memory is not found, and only relationships
   * to that user's entities are returned.
   */
  async getEntity(entityId: string, options?: GetEntityOptions): Promise<Entity> {
    const wire = await this.transport.request<WireEntity>("get_entity", {
      entity_id: entityId,
      user_id: userParam("getEntity", options?.userId),
    });
    return toEntity(wire);
  }

  /** Update an existing entity's name and/or description, and return it as it is after the update. */
  async updateEntity(entityId: string, options: UpdateEntityOptions): Promise<Entity> {
    const wire = await this.transport.request<WireEntity>("update_entity", {
      entity_id: entityId,
      name: options.name,
      description: options.description,
    });
    return toEntity(wire);
  }

  /** Delete an entity and its relationships. */
  async deleteEntity(entityId: string): Promise<void> {
    await this.transport.request("delete_entity", { entity_id: entityId });
  }

  /** Score an entity 0-1 and optionally mark it human-confirmed. */
  async setEntityFeedback(
    entityId: string,
    options: SetEntityFeedbackOptions,
  ): Promise<EntityFeedbackResult> {
    const result = await this.transport.request<{ id: string; updated: boolean }>(
      "set_entity_feedback",
      {
        entity_id: entityId,
        user_score: options.userScore,
        confirmed: options.confirmed,
      },
    );
    return { id: result.id, updated: result.updated };
  }

  /**
   * All cross-conversation mentions of this entity. With `userId` (hosted
   * service), an entity outside that user's memory has no history, and only
   * that user's conversations are read.
   */
  async getEntityHistory(entityId: string, options?: GetEntityHistoryOptions): Promise<EntityHistory> {
    const wire = await this.transport.request<WireEntityHistory>("get_entity_history", {
      entity_id: entityId,
      user_id: userParam("getEntityHistory", options?.userId),
    });
    return {
      entityId: wire.entity_id,
      mentions: (wire.mentions ?? []).map(toMention),
    };
  }

  /** Merge `sourceId` into `targetId`, leaving a SAME_AS provenance link. */
  async mergeEntities(sourceId: string, targetId: string): Promise<EntityMergeResult> {
    const wire = await this.transport.request<{
      source_id: string;
      target_id: string;
      status: string;
    }>("merge_entities", {
      source_id: sourceId,
      target_id: targetId,
    });
    return { sourceId: wire.source_id, targetId: wire.target_id, status: wire.status };
  }

  /**
   * Graph view of the entities and their edges. Pair with NVL for
   * visualization. NAMS returns at most `limit` nodes (250 by default, 1000 at
   * most); `truncated` tells that the graph may have more.
   */
  async getEntityGraph(options?: GetEntityGraphOptions): Promise<EntityGraph> {
    const wire = await this.transport.request<WireGraph>("get_entity_graph", {
      limit: options?.limit,
      user_id: userParam("getEntityGraph", options?.userId),
      type: options?.type,
      from: timeParam("getEntityGraph", "from", options?.from),
      to: timeParam("getEntityGraph", "to", options?.to),
    });
    return {
      nodes: (wire.nodes ?? []).map(toGraphNode),
      edges: (wire.edges ?? []).map(toGraphEdge),
      truncated: wire.truncated,
    };
  }

  /**
   * The number of entities, leaving out those merged into another. REST only:
   * the bridge transport refuses it with `NotSupportedError`.
   */
  async countEntities(options?: CountEntitiesOptions): Promise<number> {
    const wire = await this.transport.request<{ count: number }>("count_entities", {
      user_id: userParam("countEntities", options?.userId),
    });
    return wire.count;
  }

  /**
   * The neighbourhood of a node of any memory label, up to `depth` hops, for
   * graph views: its new neighbours and the relationships among them, the node
   * and `loadedIds`. Pass the ids already on screen as `loadedIds` to fetch
   * only what is new. NAMS returns 200 new neighbours at most, and takes 1000
   * `loadedIds` at most. REST only: the bridge transport refuses it with
   * `NotSupportedError`.
   */
  async expandGraph(nodeId: string, loadedIds: string[] = [], options?: ExpandGraphOptions): Promise<ExpandedGraph> {
    const wire = await this.transport.request<WireExpandedGraph>("expand_graph", {
      node_id: nodeId,
      loaded_ids: loadedIds,
      depth: options?.depth,
      user_id: userParam("expandGraph", options?.userId),
    });
    const total = wire.truncated?.total ?? 0;
    const shown = wire.truncated?.shown ?? 0;
    return {
      nodes: (wire.nodes ?? []).map((n) => ({ id: n.id, labels: n.labels ?? [], properties: n.properties ?? {} })),
      edges: (wire.edges ?? []).map((e) => ({
        id: e.id,
        sourceId: e.source_id,
        targetId: e.target_id,
        type: e.type,
        legacyType: e.legacy_type,
        confidence: e.confidence,
        method: e.method,
        predicate: e.predicate,
        sourceMessageCount: e.source_message_count,
      })),
      truncated: total > shown,
      total,
      shown,
    };
  }
}
