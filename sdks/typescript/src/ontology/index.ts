/**
 * NAMS ontology surface — typed, versioned, validated domain schemas
 * extending POLE+O. Hosted service only: on the bridge transport each method
 * fails with `NotSupportedError` before any request.
 *
 * The ontology endpoints use the service’s snake_case contract, which this
 * module writes and reads field by field. The active response carries its
 * bound version, which can be older than the latest revision.
 *
 *   GET    /ontologies                          → list (summaries)
 *   GET    /ontologies/{id}                      → { record, versions[] }
 *   GET    /ontologies/active                    → { ontology, version }
 *   POST   /ontologies/{name}/clone              → version
 *   POST   /ontologies        { ontology, validation_mode?, message? } → version
 *   PUT    /ontologies/{id}    { ontology, validation_mode?, message? } → new revision
 *   POST   /ontologies/active { version_id }                         → version
 *   DELETE /ontologies/{id}                      → 204
 *   POST   /ontologies/import                    → draft (not persisted)
 *   GET    /ontologies/{id}/diff?from&to         → diff
 *   POST   /ontologies/{id}/migrate { spec }     → job
 *   GET    /ontologies/migrations/{job_id}       → job
 *   GET    /ontologies/pending-types             → { pending_types[] }
 *   GET    /ontologies/{id}/pending-types        → { pending_types[] }
 *   POST   /ontologies/{id}/pending-types/{ptId}/map { target } → version
 */

import { ValidationError } from "../errors.js";
import type { Transport } from "../transport/index.js";

export interface PropertyDef {
  name: string;
  type: string; // string | datetime | date | float | integer
  required?: boolean;
  unique?: boolean;
  enum?: string[];
  /** Values are transformed by the workspace's PII action wherever they flow. */
  pii?: boolean;
  /** Any JSON value, passed as it is. */
  default?: unknown;
}

export interface EntityTypeDef {
  label: string;
  poleType: string; // PERSON | ORGANIZATION | LOCATION | EVENT | OBJECT
  subtype?: string;
  description?: string;
  color?: string;
  icon?: string;
  /** Entities of this type are subject to redaction policies. */
  piiSensitive?: boolean;
  properties: PropertyDef[];
}

export interface RelationshipDef {
  type: string;
  source: string;
  target: string;
  description?: string;
  cardinality?: string;
  properties?: PropertyDef[];
}

export interface DomainInfo {
  id: string;
  name: string;
  description?: string;
  tagline?: string;
  emoji?: string;
}

export interface OntologyDocument {
  /** Absent only on a document that NAMS sends without one. */
  domain?: DomainInfo;
  entityTypes: EntityTypeDef[];
  relationships: RelationshipDef[];
  /** Extraction surface form → declared entity-type label. */
  extractionAliases?: Record<string, string>;
}

export interface OntologySummary {
  id: string;
  name: string;
  displayName?: string;
  description?: string;
  emoji?: string;
  tagline?: string;
  isSystem: boolean;
  currentRevision?: number;
  isActive: boolean;
}

export interface OntologyVersion {
  id: string;
  ontologyId: string;
  revision: number;
  validationMode: string; // strict | permissive | review
  document?: OntologyDocument;
  schemaHash?: string;
  createdBy?: string;
  createdAt?: string;
  message?: string;
}

export interface OntologyRecord {
  id: string;
  name: string;
  description?: string;
  workspaceId?: string;
  isSystem: boolean;
  sourceSha?: string;
  createdBy?: string;
  createdAt?: string;
  /** Set on a deleted ontology. */
  deletedAt?: string;
}

export interface Ontology {
  record: OntologyRecord;
  versions: OntologyVersion[];
}

/**
 * The active ontology document plus the version it is bound to.
 *
 * The binding metadata comes from the `version` object on the active
 * response, and a legacy document-only response leaves it all undefined.
 */
export interface ActiveOntology {
  /** Absent when NAMS sends no ontology. */
  document?: OntologyDocument;
  validationMode?: string;
  revision?: number;
  ontologyId?: string;
  versionId?: string;
  schemaHash?: string;
}

export interface CreateOntologyOptions {
  /**
   * Not sent: NAMS takes the ontology's identity from `schema.domain`.
   * @deprecated
   */
  name?: string;
  schema: OntologyDocument;
  validationMode?: string;
  /** A commit-style note on the revision. */
  message?: string;
}

export interface UpdateOntologyOptions {
  id: string;
  schema: OntologyDocument;
  validationMode?: string;
  /** A commit-style note on the revision. */
  message?: string;
}

export interface ImportWarning {
  code?: string;
  message?: string;
  path?: string;
}

/** A non-persisted ontology draft converted from an external format. */
export interface OntologyImportResult {
  document?: OntologyDocument;
  warnings: ImportWarning[];
  detectedFormat?: string;
  suggestedName?: string;
}

export interface ImportOntologyOptions {
  /** Inline source document. Mutually exclusive with `url`. */
  content?: string;
  /** URL fetched server-side (https only, SSRF-guarded). Mutually exclusive with `content`. */
  url?: string;
  /** Explicit converter id (e.g. "arrows", "rdf") or "auto"/undefined to detect. */
  format?: string;
}

export interface EntityTypeChange {
  label: string;
  /** The names of the fields that changed. */
  fields: string[];
}

export interface TypeRename {
  from: string;
  to: string;
}

export interface EntityTypeDiff {
  added: EntityTypeDef[];
  removed: EntityTypeDef[];
  modified: EntityTypeChange[];
  renamed: TypeRename[];
}

export interface RelationshipDiff {
  added: RelationshipDef[];
  removed: RelationshipDef[];
}

export interface ModeChange {
  from: string;
  to: string;
}

/** Structural diff between two ontology revisions. */
export interface OntologyDiff {
  fromRevision?: number;
  toRevision?: number;
  entityTypes: EntityTypeDiff;
  relationships: RelationshipDiff;
  /** Absent when the validation mode did not change. */
  modeChange?: ModeChange;
}

export interface TypeMapping {
  from: string;
  to: string;
  /** "label" (the default) matches nodes by label; "property" by `Entity.type`. */
  matchBy?: string;
  /** The POLE base label to add in property mode. */
  toPole?: string;
}

export interface MigrateOptions {
  fromVersionId: string;
  toVersionId: string;
  typeMappings: TypeMapping[];
  /** Report counts without mutating the graph. */
  dryRun?: boolean;
  /** Per-transaction node cap (0 → server default 1000). */
  batchSize?: number;
  /** After the mappings, merge same-name entities of the same type. */
  dedupByName?: boolean;
}

/** The migration a job runs, as NAMS reports it. */
export interface MigrationSpec {
  fromVersionId?: string;
  toVersionId?: string;
  typeMappings: TypeMapping[];
  dryRun?: boolean;
  batchSize?: number;
  dedupByName?: boolean;
}

/** An asynchronous label-rename migration job. */
export interface MigrationJob {
  id: string;
  ontologyId?: string;
  workspaceId?: string;
  status?: string; // pending | running | completed | failed | paused
  total?: number;
  processed?: number;
  errored?: number;
  errorMessage?: string;
  spec?: MigrationSpec;
  createdAt?: string;
  updatedAt?: string;
  startedAt?: string;
  completedAt?: string;
  createdBy?: string;
}

/**
 * A type that extraction met and the ontology version did not declare, in the
 * ontology's review queue.
 */
export interface PendingType {
  id: string;
  /** The type as extraction named it. */
  label: string;
  /** pending, review, rejected or mapped, as NAMS names it; a status that NAMS adds reads as it is. */
  status: string;
  /** How many times extraction has met the type. */
  count: number;
  /** The ontology version that extraction met the type under. */
  versionId: string;
  firstSeenEntityId: string;
  firstSeenAt: string;
}

export interface ListPendingTypesOptions {
  /** List across every version of this ontology, not only the workspace's active version. Blank is refused. */
  ontologyId?: string;
}

// ---- snake_case wire shapes -------------------------------------------------

interface WireProperty {
  name: string;
  type: string;
  required?: boolean;
  unique?: boolean;
  enum?: string[] | null;
  pii?: boolean;
  default?: unknown;
}
interface WireEntityType {
  label: string;
  pole_type: string;
  subtype?: string;
  description?: string;
  color?: string;
  icon?: string;
  pii_sensitive?: boolean;
  properties?: WireProperty[] | null;
}
interface WireRelationship {
  type: string;
  source: string;
  target: string;
  description?: string;
  cardinality?: string;
  properties?: WireProperty[] | null;
}
interface WireDomain {
  id: string;
  name: string;
  description?: string;
  tagline?: string;
  emoji?: string;
}
interface WireDocument {
  domain?: WireDomain | null;
  entity_types?: WireEntityType[] | null;
  relationships?: WireRelationship[] | null;
  extraction_aliases?: Record<string, string> | null;
}
interface WireVersion {
  id: string;
  ontology_id: string;
  revision: number;
  validation_mode: string;
  schema_json?: string | null;
  schema_hash?: string;
  created_by?: string;
  created_at?: string;
  message?: string;
}
interface WireSummary {
  id: string;
  name: string;
  display_name?: string;
  description?: string;
  emoji?: string;
  tagline?: string;
  is_system?: boolean;
  current_revision?: number;
  is_active?: boolean;
}
interface WireRecord {
  id: string;
  name: string;
  description?: string;
  workspace_id?: string;
  is_system?: boolean;
  source_sha?: string;
  created_by?: string;
  created_at?: string;
  deleted_at?: string;
}
interface WireTypeMapping {
  from: string;
  to: string;
  match_by?: string;
  to_pole?: string;
}
interface WirePendingType {
  id: string;
  version_id: string;
  label: string;
  status: string;
  count: number;
  first_seen_entity_id: string;
  first_seen_at: string;
}
interface WireMigrationSpec {
  from_version_id?: string;
  to_version_id?: string;
  type_mappings?: WireTypeMapping[] | null;
  dry_run?: boolean;
  batch_size?: number;
  dedup_by_name?: boolean;
}

const VALIDATION_MODES = new Set(["strict", "permissive", "review"]);

function isObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function toDomain(raw: WireDomain): DomainInfo {
  return {
    id: raw.id,
    name: raw.name,
    description: raw.description,
    tagline: raw.tagline,
    emoji: raw.emoji,
  };
}

function toProperty(p: WireProperty): PropertyDef {
  return {
    name: p.name,
    type: p.type,
    required: p.required,
    unique: p.unique,
    enum: p.enum ?? undefined,
    pii: p.pii,
    default: p.default,
  };
}

function toEntityType(e: WireEntityType): EntityTypeDef {
  return {
    label: e.label,
    poleType: e.pole_type,
    subtype: e.subtype,
    description: e.description,
    color: e.color,
    icon: e.icon,
    piiSensitive: e.pii_sensitive,
    properties: (e.properties ?? []).map(toProperty),
  };
}

function toRelationship(r: WireRelationship): RelationshipDef {
  return {
    type: r.type,
    source: r.source,
    target: r.target,
    description: r.description,
    cardinality: r.cardinality,
    properties: r.properties ? r.properties.map(toProperty) : undefined,
  };
}

function toDocument(raw: WireDocument | null | undefined): OntologyDocument | undefined {
  if (!raw || !isObject(raw as unknown)) return undefined;
  return {
    domain: raw.domain ? toDomain(raw.domain) : undefined,
    entityTypes: (raw.entity_types ?? []).map(toEntityType),
    relationships: (raw.relationships ?? []).map(toRelationship),
    extractionAliases: raw.extraction_aliases ?? undefined,
  };
}

function toDocumentFromJson(schemaJson: string | null | undefined): OntologyDocument | undefined {
  if (schemaJson == null) return undefined;
  try {
    return toDocument(JSON.parse(schemaJson) as WireDocument);
  } catch {
    return undefined;
  }
}

function toVersion(raw: WireVersion): OntologyVersion {
  return {
    id: raw.id,
    ontologyId: raw.ontology_id,
    revision: raw.revision,
    message: raw.message,
    schemaHash: raw.schema_hash,
    validationMode: raw.validation_mode,
    createdBy: raw.created_by,
    createdAt: raw.created_at,
    document: toDocumentFromJson(raw.schema_json),
  };
}

/** Validate the supplied binding without tightening unrelated version parsing. */
function toActiveVersion(raw: unknown): OntologyVersion {
  if (!isObject(raw)) {
    throw new Error("Invalid active ontology version metadata: expected an object.");
  }
  const value = raw;
  for (const key of ["id", "ontology_id"]) {
    if (typeof value[key] !== "string" || !value[key].trim()) {
      throw new Error(`Invalid active ontology version metadata: ${key} is required.`);
    }
  }
  if (typeof value.revision !== "number" || !Number.isSafeInteger(value.revision) || value.revision < 1) {
    throw new Error("Invalid active ontology version metadata: revision must be a positive integer.");
  }
  if (typeof value.validation_mode !== "string" || !VALIDATION_MODES.has(value.validation_mode)) {
    throw new Error("Invalid active ontology version metadata: unknown validation_mode.");
  }
  for (const key of ["schema_hash", "created_at", "message"]) {
    if (value[key] != null && typeof value[key] !== "string") {
      throw new Error(`Invalid active ontology version metadata: ${key} must be a string.`);
    }
  }
  if (value.schema_json != null && typeof value.schema_json !== "string") {
    throw new Error("Invalid active ontology version metadata: schema_json must be a string.");
  }
  const version = toVersion(value as unknown as WireVersion);
  if (value.schema_json != null && !version.document?.domain) {
    throw new Error("Invalid active ontology version metadata: schema_json is not a document.");
  }
  return version;
}

/** Compare parsed fields with their defaults, independent of JSON key order. */
function normalizedDocument(doc: OntologyDocument): string {
  return JSON.stringify({
    domain: {
      id: doc.domain?.id ?? null,
      name: doc.domain?.name ?? null,
      description: doc.domain?.description ?? null,
      tagline: doc.domain?.tagline ?? null,
      emoji: doc.domain?.emoji ?? null,
    },
    entityTypes: doc.entityTypes.map((e) => ({
      label: e.label,
      poleType: e.poleType,
      subtype: e.subtype ?? null,
      color: e.color ?? null,
      icon: e.icon ?? null,
      properties: e.properties.map((p) => ({
        name: p.name,
        type: p.type,
        required: p.required ?? false,
        unique: p.unique ?? false,
        enum: p.enum ?? null,
      })),
    })),
    relationships: doc.relationships.map((r) => ({ type: r.type, source: r.source, target: r.target })),
  });
}

function toSummary(raw: WireSummary): OntologySummary {
  return {
    id: raw.id,
    name: raw.name,
    displayName: raw.display_name,
    description: raw.description,
    emoji: raw.emoji,
    tagline: raw.tagline,
    isSystem: raw.is_system ?? false,
    currentRevision: raw.current_revision,
    isActive: raw.is_active ?? false,
  };
}

function toRecord(r: WireRecord): OntologyRecord {
  return {
    id: r.id,
    name: r.name,
    description: r.description,
    workspaceId: r.workspace_id,
    isSystem: r.is_system ?? false,
    sourceSha: r.source_sha,
    createdBy: r.created_by,
    createdAt: r.created_at,
    deletedAt: r.deleted_at,
  };
}

/** The wire object of `fields`, without the fields that are undefined. */
function defined<T extends object>(fields: T): T {
  return Object.fromEntries(Object.entries(fields).filter(([, value]) => value !== undefined)) as T;
}

function propertyToWire(p: PropertyDef): WireProperty {
  return defined({
    name: p.name,
    type: p.type,
    required: p.required,
    unique: p.unique,
    enum: p.enum,
    pii: p.pii,
    default: p.default,
  });
}

function docToWire(doc: OntologyDocument): WireDocument {
  return defined({
    domain: doc.domain && defined({ ...doc.domain }),
    entity_types: doc.entityTypes.map((e) =>
      defined({
        label: e.label,
        pole_type: e.poleType,
        subtype: e.subtype,
        description: e.description,
        color: e.color,
        icon: e.icon,
        pii_sensitive: e.piiSensitive,
        properties: (e.properties ?? []).map(propertyToWire),
      }),
    ),
    relationships: doc.relationships.map((r) =>
      defined({
        type: r.type,
        source: r.source,
        target: r.target,
        description: r.description,
        cardinality: r.cardinality,
        properties: r.properties?.map(propertyToWire),
      }),
    ),
    extraction_aliases: doc.extractionAliases,
  });
}

function revisionBody(options: { schema: OntologyDocument; validationMode?: string; message?: string }) {
  return defined({
    ontology: docToWire(options.schema),
    validation_mode: options.validationMode,
    message: options.message,
  });
}

interface WireImportResult {
  ontology?: WireDocument | null;
  warnings?: { code?: string; message?: string; path?: string }[] | null;
  detected_format?: string;
  suggested_name?: string;
}

interface WireDiff {
  from_revision?: number;
  to_revision?: number;
  entity_types?: {
    added?: WireEntityType[] | null;
    removed?: WireEntityType[] | null;
    modified?: { label: string; fields?: string[] | null }[] | null;
    renamed?: TypeRename[] | null;
  } | null;
  relationships?: { added?: WireRelationship[] | null; removed?: WireRelationship[] | null } | null;
  mode_change?: ModeChange | null;
}

interface WireMigrationJob {
  id: string;
  ontology_id?: string;
  workspace_id?: string;
  status?: string;
  total?: number;
  processed?: number;
  errored?: number;
  error_message?: string;
  spec?: WireMigrationSpec | null;
  created_at?: string;
  updated_at?: string;
  started_at?: string;
  completed_at?: string;
  created_by?: string;
}

function toPendingType(raw: WirePendingType): PendingType {
  return {
    id: raw.id,
    label: raw.label,
    status: raw.status,
    count: raw.count,
    versionId: raw.version_id,
    firstSeenEntityId: raw.first_seen_entity_id,
    firstSeenAt: raw.first_seen_at,
  };
}

function toTypeMapping(m: WireTypeMapping): TypeMapping {
  return { from: m.from, to: m.to, matchBy: m.match_by, toPole: m.to_pole };
}

function toMigrationSpec(s: WireMigrationSpec): MigrationSpec {
  return {
    fromVersionId: s.from_version_id,
    toVersionId: s.to_version_id,
    typeMappings: (s.type_mappings ?? []).map(toTypeMapping),
    batchSize: s.batch_size,
    dryRun: s.dry_run,
    dedupByName: s.dedup_by_name,
  };
}

function toMigrationJob(raw: WireMigrationJob): MigrationJob {
  return {
    id: raw.id,
    ontologyId: raw.ontology_id,
    workspaceId: raw.workspace_id,
    spec: isObject(raw.spec) ? toMigrationSpec(raw.spec) : undefined,
    status: raw.status,
    total: raw.total,
    processed: raw.processed,
    errored: raw.errored,
    errorMessage: raw.error_message,
    createdBy: raw.created_by,
    createdAt: raw.created_at,
    updatedAt: raw.updated_at,
    startedAt: raw.started_at,
    completedAt: raw.completed_at,
  };
}

export class OntologyClient {
  constructor(private readonly transport: Transport) {}

  async list(): Promise<OntologySummary[]> {
    const raw = await this.transport.request<{ ontologies?: WireSummary[] }>(
      "list_ontologies",
      {},
    );
    return (raw.ontologies ?? []).map(toSummary);
  }

  /** One ontology, system or workspace-owned, with its version history. */
  async get(id: string): Promise<Ontology> {
    const raw = await this.transport.request<{ record: WireRecord; versions?: WireVersion[] }>(
      "get_ontology",
      { id },
    );
    return {
      record: toRecord(raw.record ?? ({} as WireRecord)),
      versions: (raw.versions ?? []).map(toVersion),
    };
  }

  /** One revision of an ontology, with its document. */
  async getVersion(id: string, revision: number): Promise<OntologyVersion> {
    const raw = await this.transport.request<{ version: WireVersion; ontology?: WireDocument }>("get_ontology_version", {
      id,
      revision,
    });
    const { document, ...version } = toVersion(raw.version);
    return { ...version, document: toDocument(raw.ontology) ?? document };
  }

  /**
   * Return the active document and the version it is bound to, read from the
   * active response (which can be older than the latest revision).
   *
   * Malformed version metadata, or a version whose schema conflicts with the
   * active document, throws a plain `Error` (not a `MemoryError` subclass).
   */
  async getActive(): Promise<ActiveOntology> {
    const raw = await this.transport.request<{ ontology?: WireDocument; version?: unknown }>(
      "get_active_ontology",
      {},
    );
    const document = toDocument(raw.ontology);
    if (raw.version == null) return { document };
    const version = toActiveVersion(raw.version);
    if (
      document &&
      version.document &&
      normalizedDocument(version.document) !== normalizedDocument(document)
    ) {
      throw new Error("Active ontology version schema conflicts with the active document.");
    }
    return {
      document,
      ontologyId: version.ontologyId,
      versionId: version.id,
      revision: version.revision,
      validationMode: version.validationMode,
      schemaHash: version.schemaHash,
    };
  }

  /** Copy a system template into a workspace-owned ontology; returns its first revision. */
  async cloneTemplate(templateName: string): Promise<OntologyVersion> {
    const raw = await this.transport.request<WireVersion>("clone_ontology", { name: templateName });
    return toVersion(raw);
  }

  async create(options: CreateOntologyOptions): Promise<OntologyVersion> {
    const raw = await this.transport.request<WireVersion>("create_ontology", { body: revisionBody(options) });
    return toVersion(raw);
  }

  /** Mint a new revision of a workspace-owned ontology. */
  async update(options: UpdateOntologyOptions): Promise<OntologyVersion> {
    const raw = await this.transport.request<WireVersion>("update_ontology", {
      id: options.id,
      body: revisionBody(options),
    });
    return toVersion(raw);
  }

  async activate(versionId: string): Promise<OntologyVersion> {
    const raw = await this.transport.request<WireVersion>("activate_ontology", {
      body: { version_id: versionId },
    });
    return toVersion(raw);
  }

  async delete(id: string): Promise<void> {
    await this.transport.request("delete_ontology", { id });
  }

  /**
   * Convert an external graph/ontology document (Arrows / Neo4j Data Importer /
   * RDF / GraphQL / Cypher / LinkML / native) into a non-persisted draft.
   * Supply exactly one of `content` or `url`. Persist via {@link create}
   * (pass `result.document`). Extraction-backed formats and URL fetches are
   * rate-limited per workspace.
   */
  async importDocument(options: ImportOntologyOptions): Promise<OntologyImportResult> {
    if (!options.content && !options.url) {
      throw new ValidationError("importDocument requires either content or url.");
    }
    const body = defined({ format: options.format, content: options.content, url: options.url });
    const raw = await this.transport.request<WireImportResult>("import_ontology", { body });
    return {
      document: toDocument(raw.ontology),
      warnings: (raw.warnings ?? []).map((w) => ({
        code: w.code,
        message: w.message,
        path: w.path,
      })),
      detectedFormat: raw.detected_format,
      suggestedName: raw.suggested_name,
    };
  }

  /** Diff two revisions of an ontology (added / removed / renamed / modified). */
  async diff(id: string, fromRevision: number, toRevision: number): Promise<OntologyDiff> {
    const raw = await this.transport.request<WireDiff>("diff_ontology", {
      id,
      from: fromRevision,
      to: toRevision,
    });
    const types = raw.entity_types ?? {};
    const relationships = raw.relationships ?? {};
    return {
      fromRevision: raw.from_revision,
      toRevision: raw.to_revision,
      entityTypes: {
        added: (types.added ?? []).map(toEntityType),
        removed: (types.removed ?? []).map(toEntityType),
        modified: (types.modified ?? []).map((m) => ({ label: m.label, fields: m.fields ?? [] })),
        renamed: (types.renamed ?? []).map((r) => ({ from: r.from, to: r.to })),
      },
      relationships: {
        added: (relationships.added ?? []).map(toRelationship),
        removed: (relationships.removed ?? []).map(toRelationship),
      },
      modeChange: raw.mode_change ? { from: raw.mode_change.from, to: raw.mode_change.to } : undefined,
    };
  }

  /**
   * Enqueue an asynchronous label-rename migration; returns the job. Poll
   * {@link getMigration} for status. With `dryRun: true` the job reports
   * counts without mutating the graph.
   */
  async migrate(id: string, options: MigrateOptions): Promise<MigrationJob> {
    const spec: WireMigrationSpec = defined({
      from_version_id: options.fromVersionId,
      to_version_id: options.toVersionId,
      type_mappings: options.typeMappings.map((m) =>
        defined({ from: m.from, to: m.to, match_by: m.matchBy, to_pole: m.toPole }),
      ),
      batch_size: options.batchSize,
      dry_run: options.dryRun ?? false,
      dedup_by_name: options.dedupByName,
    });
    const raw = await this.transport.request<WireMigrationJob>("migrate_ontology", {
      id,
      body: { spec },
    });
    return toMigrationJob(raw);
  }

  /** Return one migration job's current status. */
  async getMigration(jobId: string): Promise<MigrationJob> {
    const raw = await this.transport.request<WireMigrationJob>("get_ontology_migration", {
      jobId,
    });
    return toMigrationJob(raw);
  }

  /**
   * The pending types that extraction met under the workspace's active
   * version, or with `ontologyId` under any version of that ontology, the
   * most often seen first. A blank `ontologyId` throws `ValidationError`
   * before any request.
   */
  async listPendingTypes(options: ListPendingTypesOptions = {}): Promise<PendingType[]> {
    // The transport reads an empty id as none, which would list the active version's types instead.
    if (options.ontologyId !== undefined && options.ontologyId.trim() === "") {
      throw new ValidationError("listPendingTypes: ontologyId must not be blank");
    }
    const raw = await this.transport.request<{ pending_types?: WirePendingType[] | null }>("list_pending_types", {
      ontologyId: options.ontologyId,
    });
    return (raw.pending_types ?? []).map(toPendingType);
  }

  /**
   * Map a pending type to `target`, an entity type that the ontology declares:
   * NAMS stores a new revision with the type's label as an extraction alias of
   * `target`, and marks the type mapped. The revision is not active until
   * {@link activate} binds it. A pending type that was not met under a
   * version of this ontology fails with NAMS's 404, a system template with
   * `ForbiddenError`, and a target that the ontology does not declare with
   * `UnprocessableEntityError`.
   */
  async mapPendingType(ontologyId: string, pendingTypeId: string, target: string): Promise<OntologyVersion> {
    const raw = await this.transport.request<WireVersion>("map_pending_type", {
      ontologyId,
      pendingTypeId,
      target,
    });
    return toVersion(raw);
  }
}
