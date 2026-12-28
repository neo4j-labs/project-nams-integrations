/**
 * Workspace administration: creating and provisioning workspaces, their
 * members and invitations, their database, and their resolution and relations
 * settings. REST only: the bridge transport has none of these methods.
 *
 * NAMS decides which credential may call each method. Most refuse an API key
 * with HTTP 403 (`ForbiddenError`) and need a user token, which the client
 * sends where it sends an API key: `apiKey`, or `tokenProvider`.
 */

import type { Transport } from "../transport/index.js";

export type WorkspaceRole = "owner" | "admin" | "developer" | "viewer";

/** A workspace. Each method fills the fields that its NAMS operation returns. */
export interface Workspace {
  id: string;
  name: string;
  /** `pending`, `active`, `restoring` or `error`. */
  status?: string;
  /** Why the workspace is in `error`. */
  statusMessage?: string;
  /** The caller's role, from {@link WorkspaceClient.list}. */
  role?: WorkspaceRole;
  /** `managed` or `external`. */
  dbMode?: string;
  plan?: string;
  createdAt?: string;
  /** The time from which NAMS deletes the workspace; absent for a workspace that stays. */
  deleteAt?: string;
  /** Days without activity after which NAMS deletes a managed database, keeping a snapshot. */
  managedDbInactivityDays?: number;
}

export interface CreateWorkspaceOptions {
  /**
   * Makes the workspace temporary: once this many minutes have passed, NAMS
   * deletes it and its database, with no snapshot. NAMS looks for such
   * workspaces about once an hour, so one can live longer. A whole number from
   * 5 to 1440; another value throws `ValidationError`.
   */
  deleteAfterMinutes?: number;
}

export interface ProvisionOptions {
  /** A snapshot id from {@link WorkspaceClient.listArchives}, restored into the new database. */
  restoreFromArchive?: string;
}

/** The answer to provision or reprovision. */
export interface ProvisionResult {
  /** `active`, `restoring` or `provisioning`. */
  status: string;
  /** Whether NAMS reused a database that it had already started. */
  adopted?: boolean;
  /** The database is still starting: call again, and that call continues the work. */
  retry?: boolean;
  message?: string;
}

/** A snapshot of the workspace's database, written when NAMS deleted it for inactivity. */
export interface WorkspaceArchive {
  id: string;
  createdAt?: string;
  expiresAt?: string;
  nodes?: number;
  relationships?: number;
}

/** A member of a workspace. NAMS may have no email, name, role or join time for a member. */
export interface WorkspaceMember {
  /** The member's user id. */
  id: string;
  email?: string;
  name?: string;
  role?: WorkspaceRole;
  joinedAt?: string;
}

export interface WorkspaceInvitation {
  id: string;
  workspaceId: string;
  workspaceName?: string;
  /** The invitee, by email or by user id. */
  email?: string;
  inviteeUserId?: string;
  role: WorkspaceRole;
  /** `pending`, `accepted`, `declined`, `revoked` or `expired`. */
  status: string;
  invitedBy?: string;
  invitedByName?: string;
  createdAt?: string;
  expiresAt?: string;
}

/** Whom to invite: exactly one of `email` or `userId`. */
export interface InviteMemberInput {
  role: Exclude<WorkspaceRole, "owner">;
  email?: string;
  userId?: string;
}

/**
 * The answer to {@link WorkspaceClient.inviteMember}: `invited`, with the
 * invitation, or `updated` when the user was a member and has the new role.
 */
export interface MemberInvite {
  status: "invited" | "updated";
  invitation?: WorkspaceInvitation;
  /** Accepts the invitation for whoever holds it: send it only to the invitee. */
  inviteToken?: string;
  inviteUrl?: string;
}

/** A connection to the workspace's database, as NAMS reports it. */
export interface DatabaseConnection {
  uri?: string;
  database?: string;
  username?: string;
  /** Only {@link WorkspaceClient.revealDatabaseCredentials} returns it. */
  password?: string;
}

/** The workspace's database: `connections` for a managed one, `connection` for an external one. */
export interface DatabaseConfig {
  mode: string;
  connection?: DatabaseConnection;
  connections?: { rw?: DatabaseConnection };
}

/** An external Neo4j. A blank `database` is the instance's home database. */
export interface DatabaseConnectionInput {
  uri: string;
  username: string;
  password: string;
  database?: string;
}

/**
 * The answer to {@link WorkspaceClient.switchDatabase}. A switch to managed
 * whose database is still starting has `retry`: the workspace is already
 * managed, and {@link WorkspaceClient.provision} continues the work.
 */
export interface DatabaseSwitch {
  mode: string;
  /** `active`, or `provisioning` while the managed database starts. */
  status?: string;
  /** Whether a switch to managed reused the workspace's earlier managed database. */
  reused?: boolean;
  /** The managed database is still starting: call {@link WorkspaceClient.provision} to continue. */
  retry?: boolean;
  message?: string;
}

export interface DatabaseConnectionTest {
  success: boolean;
  error?: string;
}

/** Entity-resolution thresholds. */
export interface ResolutionConfig {
  enabled?: boolean;
  autoMergeThreshold?: number;
  reviewThreshold?: number;
  embeddingWeight?: number;
  fuzzyWeight?: number;
  fuzzyMinScore?: number;
  semanticMinScore?: number;
  topK?: number;
  typeStrict?: boolean;
  /** Merge an entity into the one that a coreference resolves it to. */
  corefMerge?: boolean;
  /** How many more vector candidates than `topK` NAMS reads before it scores them. */
  vectorOverfetch?: number;
}

/** The typed-relation allowlist. */
export interface RelationsConfig {
  enabled?: boolean;
  allowedTypes?: string[];
  fallbackType?: string;
  minConfidence?: number;
  /** Keyed by relation type, as written. */
  customDescriptions?: Record<string, string>;
  /** Read-only: what the active ontology declares. */
  ontologyTypes?: string[];
  /** Read-only: `allowedTypes` and `ontologyTypes` together. */
  effectiveAllowedTypes?: string[];
}

interface WireWorkspace {
  id: string;
  name: string;
  status?: string | null;
  status_message?: string | null;
  role?: WorkspaceRole | null;
  db_mode?: string;
  plan?: string | null;
  created_at?: string;
  delete_at?: string | null;
  managed_db_inactivity_days?: number;
}

interface WireArchive {
  id: string;
  created_at?: string;
  expires_at?: string;
  nodes?: number;
  relationships?: number;
}

interface WireMember {
  id: string;
  email?: string | null;
  name?: string | null;
  role?: WorkspaceRole | null;
  joined_at?: string | null;
}

interface WireInvitation {
  id: string;
  workspace_id: string;
  workspace_name?: string;
  email?: string;
  invitee_user_id?: string;
  role: WorkspaceRole;
  status: string;
  invited_by?: string;
  invited_by_name?: string;
  created_at?: string;
  expires_at?: string;
}

interface WireMemberInvite {
  status: "invited" | "updated";
  invitation?: WireInvitation;
  invite_token?: string;
  invite_url?: string;
}

interface WireConnection {
  uri?: string;
  database?: string;
  username?: string;
  password?: string;
}

interface WireDatabaseConfig {
  mode: string;
  connection?: WireConnection;
  connections?: { rw?: WireConnection };
}

interface WireResolutionConfig {
  enabled?: boolean;
  auto_merge_threshold?: number;
  review_threshold?: number;
  embedding_weight?: number;
  fuzzy_weight?: number;
  fuzzy_min_score?: number;
  semantic_min_score?: number;
  top_k?: number;
  type_strict?: boolean;
  coref_merge?: boolean;
  vector_overfetch?: number;
}

interface WireRelationsConfig {
  enabled?: boolean;
  allowed_types?: string[];
  fallback_type?: string;
  min_confidence?: number;
  custom_descriptions?: Record<string, string>;
  ontology_types?: string[];
  effective_allowed_types?: string[];
}

/** `fields` without the ones left undefined, so an absent value stays an absent property. */
function defined<T extends object>(fields: T): T {
  return Object.fromEntries(Object.entries(fields).filter(([, value]) => value !== undefined)) as T;
}

function toWorkspace(w: WireWorkspace): Workspace {
  return defined({
    id: w.id,
    name: w.name,
    status: w.status ?? undefined,
    statusMessage: w.status_message ?? undefined,
    role: w.role ?? undefined,
    dbMode: w.db_mode,
    plan: w.plan ?? undefined,
    createdAt: w.created_at,
    deleteAt: w.delete_at ?? undefined,
    managedDbInactivityDays: w.managed_db_inactivity_days,
  });
}

function toArchive(w: WireArchive): WorkspaceArchive {
  return defined({
    id: w.id,
    createdAt: w.created_at,
    expiresAt: w.expires_at,
    nodes: w.nodes,
    relationships: w.relationships,
  });
}

function toMember(w: WireMember): WorkspaceMember {
  return defined({
    id: w.id,
    email: w.email ?? undefined,
    name: w.name ?? undefined,
    role: w.role ?? undefined,
    joinedAt: w.joined_at ?? undefined,
  });
}

function toInvitation(w: WireInvitation): WorkspaceInvitation {
  return defined({
    id: w.id,
    workspaceId: w.workspace_id,
    workspaceName: w.workspace_name,
    email: w.email,
    inviteeUserId: w.invitee_user_id,
    role: w.role,
    status: w.status,
    invitedBy: w.invited_by,
    invitedByName: w.invited_by_name,
    createdAt: w.created_at,
    expiresAt: w.expires_at,
  });
}

function toConnection(w: WireConnection | undefined): DatabaseConnection | undefined {
  if (!w) return undefined;
  return defined({
    uri: w.uri,
    database: w.database,
    username: w.username,
    password: w.password,
  });
}

function toDatabaseConfig(w: WireDatabaseConfig): DatabaseConfig {
  return defined({
    mode: w.mode,
    connection: toConnection(w.connection),
    connections: w.connections && defined({ rw: toConnection(w.connections.rw) }),
  });
}

function toResolutionConfig(w: WireResolutionConfig): ResolutionConfig {
  return defined({
    enabled: w.enabled,
    autoMergeThreshold: w.auto_merge_threshold,
    reviewThreshold: w.review_threshold,
    embeddingWeight: w.embedding_weight,
    fuzzyWeight: w.fuzzy_weight,
    fuzzyMinScore: w.fuzzy_min_score,
    semanticMinScore: w.semantic_min_score,
    topK: w.top_k,
    typeStrict: w.type_strict,
    corefMerge: w.coref_merge,
    vectorOverfetch: w.vector_overfetch,
  });
}

function toRelationsConfig(w: WireRelationsConfig): RelationsConfig {
  return defined({
    enabled: w.enabled,
    allowedTypes: w.allowed_types,
    fallbackType: w.fallback_type,
    minConfidence: w.min_confidence,
    customDescriptions: w.custom_descriptions,
    ontologyTypes: w.ontology_types,
    effectiveAllowedTypes: w.effective_allowed_types,
  });
}

function connectionParams(connection: DatabaseConnectionInput | undefined): Record<string, unknown> | undefined {
  if (!connection) return undefined;
  return {
    uri: connection.uri,
    username: connection.username,
    password: connection.password,
    database: connection.database,
  };
}

export class WorkspaceClient {
  constructor(private readonly transport: Transport) {}

  /**
   * Create a workspace, owned by the caller, with status `pending`. A managed
   * workspace has no database until {@link provision}. A name is unique per
   * owner, and a deleted workspace keeps its own: NAMS answers 409 `name_taken`
   * (`ConflictError`) for a name that is in use or was.
   *
   * Needs a user token, an Admin API key or a Lifecycle API key. A Lifecycle
   * API key must send `deleteAfterMinutes`: without it NAMS answers 400
   * `invalid_delete_after_minutes` (`BadRequestError`). A self-hosted NAMS
   * answers a deadline, and a Lifecycle API key, with 409
   * `managed_provisioning_disabled` (`ConflictError`).
   */
  async create(name: string, options: CreateWorkspaceOptions = {}): Promise<Workspace> {
    return toWorkspace(
      await this.transport.request<WireWorkspace>("create_workspace", {
        name,
        delete_after_minutes: options.deleteAfterMinutes,
      }),
    );
  }

  /**
   * The workspaces that the caller is a member of, with the caller's role. A
   * Workspace API key sees only its own workspace.
   */
  async list(): Promise<Workspace[]> {
    const wire = await this.transport.request<WireWorkspace[]>("list_workspaces", {});
    return wire.map(toWorkspace);
  }

  /** The client's workspace. Needs a user token or an Admin API key. */
  async get(): Promise<Workspace> {
    return toWorkspace(await this.transport.request<WireWorkspace>("get_workspace", {}));
  }

  /** Rename the client's workspace. Needs a user token of an owner or admin. */
  async rename(name: string): Promise<void> {
    await this.transport.request("rename_workspace", { name });
  }

  /**
   * Delete the client's workspace, and a managed database with it,
   * permanently, and revoke the API keys bound to it. NAMS keeps a user's last
   * workspace.
   *
   * Needs a user token of an owner, or an API key of one: the key that created
   * the workspace, or a key rotated from it. An Admin API key also deletes a
   * workspace that has no creating key on record, such as one that a user made.
   */
  async delete(): Promise<void> {
    await this.transport.request("delete_workspace", {});
  }

  /**
   * Create the workspace's managed database, and answer once it serves. When
   * it is still starting, the result has `retry`: call again, and that call
   * continues. A self-hosted NAMS has no managed database, and answers 409
   * `managed_provisioning_disabled` (`ConflictError`).
   *
   * Needs a user token or an Admin API key of an owner or admin; a Workspace
   * API key created with `allowProvision`; or the Lifecycle API key that
   * created the workspace, or a key rotated from it. A Workspace or Lifecycle
   * API key cannot choose a snapshot.
   */
  async provision(options: ProvisionOptions = {}): Promise<ProvisionResult> {
    return this.transport.request<ProvisionResult>("provision_workspace", {
      restore_from_archive: options.restoreFromArchive,
    });
  }

  /**
   * Bring back a workspace whose database failed or was deleted for
   * inactivity, as {@link provision} does, from `restoreFromArchive` when it
   * is given. A Workspace or Lifecycle API key restores the newest snapshot,
   * and cannot choose one.
   */
  async reprovision(options: ProvisionOptions = {}): Promise<ProvisionResult> {
    return this.transport.request<ProvisionResult>("reprovision_workspace", {
      restore_from_archive: options.restoreFromArchive,
    });
  }

  /** The snapshots that {@link provision} can restore, newest first. Needs a user token or an Admin API key. */
  async listArchives(): Promise<WorkspaceArchive[]> {
    const wire = await this.transport.request<WireArchive[]>("list_workspace_archives", {});
    return wire.map(toArchive);
  }

  /** The workspace's members. Needs a user token or an Admin API key. */
  async listMembers(): Promise<WorkspaceMember[]> {
    const wire = await this.transport.request<WireMember[]>("list_workspace_members", {});
    return wire.map(toMember);
  }

  /**
   * Invite a user by email or by user id, or give a member a new role. A user
   * becomes a member only by accepting. Needs a user token of an owner or
   * admin. On the REST transport, a call with neither or both of `email` and
   * `userId` is refused with `ValidationError` before any request.
   */
  async inviteMember(input: InviteMemberInput): Promise<MemberInvite> {
    const wire = await this.transport.request<WireMemberInvite>("invite_workspace_member", {
      role: input.role,
      email: input.email,
      user_id: input.userId,
    });
    return defined({
      status: wire.status,
      invitation: wire.invitation && toInvitation(wire.invitation),
      inviteToken: wire.invite_token,
      inviteUrl: wire.invite_url,
    });
  }

  /** Remove a member. Needs a user token of an owner or admin. */
  async removeMember(userId: string): Promise<void> {
    await this.transport.request("remove_workspace_member", { user_id: userId });
  }

  /** The workspace's open invitations, newest first. Needs a user token of an owner or admin. */
  async listInvitations(): Promise<WorkspaceInvitation[]> {
    const wire = await this.transport.request<WireInvitation[]>("list_workspace_invitations", {});
    return wire.map(toInvitation);
  }

  /** Close a pending invitation. Needs a user token of an owner or admin. */
  async revokeInvitation(invitationId: string): Promise<void> {
    await this.transport.request("revoke_workspace_invitation", { invitation_id: invitationId });
  }

  /** The invitations that the caller can accept. An API key lists those of its owner. */
  async listMyInvitations(): Promise<WorkspaceInvitation[]> {
    const wire = await this.transport.request<WireInvitation[]>("list_my_invitations", {});
    return wire.map(toInvitation);
  }

  /** Join the workspace of an invitation addressed to the caller. Needs a user token. */
  async acceptInvitation(invitationId: string): Promise<WorkspaceInvitation> {
    return toInvitation(await this.transport.request<WireInvitation>("accept_invitation", { invitation_id: invitationId }));
  }

  /** Close an invitation addressed to the caller. Needs a user token. */
  async declineInvitation(invitationId: string): Promise<void> {
    await this.transport.request("decline_invitation", { invitation_id: invitationId });
  }

  /** Leave a workspace. Needs a user token. NAMS keeps a workspace's last owner. */
  async leave(workspaceId: string): Promise<void> {
    await this.transport.request("leave_workspace", { workspace_id: workspaceId });
  }

  /** The workspace's database mode and connection, without the password. Needs a user token or an Admin API key. */
  async getDatabase(): Promise<DatabaseConfig> {
    return toDatabaseConfig(await this.transport.request<WireDatabaseConfig>("get_workspace_database", {}));
  }

  /**
   * Switch between a managed database and an external Neo4j. NAMS tests an
   * external one before it switches, and copies no data. When a managed
   * database is still starting, the result has `retry`: the workspace is
   * managed, and {@link provision} continues the work. A self-hosted NAMS
   * answers a switch to managed with 409 `managed_provisioning_disabled`.
   * Needs a user token of an owner or admin. On the REST transport, a switch
   * to external without `connection` is refused with `ValidationError` before
   * any request.
   */
  async switchDatabase(mode: "managed" | "external", connection?: DatabaseConnectionInput): Promise<DatabaseSwitch> {
    return this.transport.request<DatabaseSwitch>("switch_workspace_database", {
      mode,
      connection: connectionParams(connection),
    });
  }

  /** Test an external Neo4j without storing anything. Needs a user token of an owner or admin. */
  async testDatabaseConnection(connection: DatabaseConnectionInput): Promise<DatabaseConnectionTest> {
    return this.transport.request<DatabaseConnectionTest>("test_workspace_database_connection", connectionParams(connection) ?? {});
  }

  /**
   * The workspace's database with its password. NAMS audits each call. The
   * client never logs a response body, and keeps no copy: do not log the
   * result. Needs a user token of an owner or admin.
   */
  async revealDatabaseCredentials(): Promise<DatabaseConfig> {
    return toDatabaseConfig(await this.transport.request<WireDatabaseConfig>("reveal_workspace_database_credentials", {}));
  }

  /** The workspace's entity-resolution thresholds, or NAMS's defaults. */
  async getResolutionConfig(): Promise<ResolutionConfig> {
    return toResolutionConfig(await this.transport.request<WireResolutionConfig>("get_resolution_config", {}));
  }

  /**
   * Set the entity-resolution thresholds. A field left out takes NAMS's
   * default, not its stored value. NAMS corrects a combination that cannot
   * work, and returns what it stored. Needs a user token of an owner or admin.
   */
  async setResolutionConfig(config: ResolutionConfig): Promise<ResolutionConfig> {
    const wire = await this.transport.request<WireResolutionConfig>("set_resolution_config", {
      enabled: config.enabled,
      auto_merge_threshold: config.autoMergeThreshold,
      review_threshold: config.reviewThreshold,
      embedding_weight: config.embeddingWeight,
      fuzzy_weight: config.fuzzyWeight,
      fuzzy_min_score: config.fuzzyMinScore,
      semantic_min_score: config.semanticMinScore,
      top_k: config.topK,
      type_strict: config.typeStrict,
      coref_merge: config.corefMerge,
      vector_overfetch: config.vectorOverfetch,
    });
    return toResolutionConfig(wire);
  }

  /** The workspace's typed-relation allowlist, or NAMS's defaults, with what the active ontology adds. */
  async getRelationsConfig(): Promise<RelationsConfig> {
    return toRelationsConfig(await this.transport.request<WireRelationsConfig>("get_relations_config", {}));
  }

  /**
   * Set the typed-relation allowlist. A field left out takes NAMS's default,
   * not its stored value; `ontologyTypes` and `effectiveAllowedTypes` are
   * not sent. Needs a user token of an owner or admin.
   */
  async setRelationsConfig(config: RelationsConfig): Promise<RelationsConfig> {
    const wire = await this.transport.request<WireRelationsConfig>("set_relations_config", {
      enabled: config.enabled,
      allowed_types: config.allowedTypes,
      fallback_type: config.fallbackType,
      min_confidence: config.minConfidence,
      custom_descriptions: config.customDescriptions,
    });
    return toRelationsConfig(wire);
  }
}
