/**
 * Skills: procedures that NAMS distills from a workspace's memory, each
 * grounded in the reasoning, messages and entities it came from, and served as
 * an agentskills.io `SKILL.md` package once a person approves and publishes it.
 * REST only: the bridge transport has none of these methods.
 *
 * The pinned spec declares each Skills response as an open object, with no
 * fields, so each method returns the JSON object as NAMS sends it.
 */

import type { Transport } from "../transport/index.js";

/** A Skills response as NAMS sends it: the pinned spec declares no fields for it. */
export type SkillsResponse = Record<string, unknown>;

/** What a distillation reads from the workspace's memory. */
export type SkillScopeType = "workspace" | "conversations" | "traces" | "entity" | "ontology_class" | "time";

/**
 * The slice of memory to distill. Each type but `workspace` needs its field:
 * `conversationIds`, `traceIds` (reasoning traces, their steps and the
 * messages they brought), `entityId`, `ontologyClass`, or `from` and `to`.
 */
export interface SkillScope {
  type: SkillScopeType;
  /** Reads only this user's memory; composes with any type. */
  userId?: string;
  conversationIds?: string[];
  traceIds?: string[];
  entityId?: string;
  ontologyClass?: string;
  /** ISO 8601. */
  from?: string;
  /** ISO 8601. */
  to?: string;
  /** Narrows a re-distill to one community of steps. */
  focusEntityIds?: string[];
}

export interface GenerateSkillOptions {
  /** A suggested name for the skill. */
  nameHint?: string;
  /** Distills a new version of this skill instead of a new skill. */
  skillId?: string;
  /** Overrides the procedure format of this run. */
  procedureFormat?: "graph" | "prose";
}

export type SkillReviewDecision = "approve" | "reject";

export interface ReviewSkillOptions {
  /** Kept with the version. */
  feedback?: string;
}

export interface SkillVersionOptions {
  /** A version id of the skill. */
  version?: string;
}

export class SkillsClient {
  constructor(private readonly transport: Transport) {}

  /**
   * The skill features that this NAMS enables (`distillation`,
   * `composition`, `autosuggest`, `attestationConfigured`) and the publish
   * thresholds (`groundingThreshold`, `coverageThreshold`). A call to a
   * feature that is off fails with HTTP 501.
   */
  async getCapabilities(): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("get_skill_capabilities", {});
  }

  /**
   * Start distilling a skill from `scope`. NAMS answers at once with the
   * `runId` to follow with {@link getRun}. The same scope and skill sent again
   * within two minutes, while that run is in flight, return that run with
   * `deduplicated`.
   */
  async generate(scope: SkillScope, options: GenerateSkillOptions = {}): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("generate_skill", {
      scope: {
        type: scope.type,
        user_id: scope.userId,
        conversation_ids: scope.conversationIds,
        trace_ids: scope.traceIds,
        entity_id: scope.entityId,
        ontology_class: scope.ontologyClass,
        from: scope.from,
        to: scope.to,
        focus_entity_ids: scope.focusEntityIds,
      },
      name_hint: options.nameHint,
      skill_id: options.skillId,
      procedure_format: options.procedureFormat,
    });
  }

  /**
   * A distillation run: its `status` (`queued`, then the stage it is in, then
   * `succeeded` or `failed`), its `progress`, and once it succeeds its scores
   * and the `skillId` and `skillVersionId` it made.
   */
  async getRun(runId: string): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("get_skill_run", { run_id: runId });
  }

  /** The workspace's skills, each with a summary of its latest version, under `skills`. */
  async list(): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("list_skills", {});
  }

  /**
   * A skill (`skill`, with the `SKILL.md` of its served version), its
   * `versions`, and the `steps` of its served version.
   */
  async get(skillId: string): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("get_skill", { skill_id: skillId });
  }

  /**
   * Approve or reject the latest version of a skill, which must be pending
   * review: a second decision fails with HTTP 409. An approved version can be
   * published; a rejected skill returns to draft.
   */
  async review(skillId: string, decision: SkillReviewDecision, options: ReviewSkillOptions = {}): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("review_skill", {
      skill_id: skillId,
      decision,
      feedback: options.feedback,
    });
  }

  /**
   * Publish the latest version of a skill, which must be approved, as must
   * every skill that it calls (HTTP 409 otherwise). NAMS signs it when it has
   * an attestation key.
   */
  async publish(skillId: string): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("publish_skill", { skill_id: skillId });
  }

  /**
   * Delete a skill with all its versions; the memory it came from stays. NAMS
   * refuses with HTTP 409 while another skill calls it or a run for it is in
   * flight.
   */
  async delete(skillId: string): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("delete_skill", { skill_id: skillId });
  }

  /**
   * The workspace's published skills as an agentskills.io discovery list:
   * each with its served version, digest, whether it is attested, and its
   * download path.
   */
  async listPublished(): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("list_published_skills", {});
  }

  /**
   * The skill's package as zip bytes: `SKILL.md`, `references/*.md` and
   * `provenance.json`, and `attestation.jws` when the version was signed.
   * Without `version`, the served version: the published one, else the latest.
   */
  async download(skillId: string, options: SkillVersionOptions = {}): Promise<Uint8Array> {
    return this.transport.request<Uint8Array>("download_skill", { skill_id: skillId, version: options.version });
  }

  /**
   * Whether a version's attestation verifies and binds its current digest:
   * `verified`, and a `reason` when it does not. Without `version`, the served
   * version.
   */
  async verify(skillId: string, options: SkillVersionOptions = {}): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("verify_skill", { skill_id: skillId, version: options.version });
  }

  /**
   * Each claim and step of a version with the decisions, entities and
   * messages that ground it. Without `version`, the served version.
   */
  async explainProvenance(skillId: string, options: SkillVersionOptions = {}): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("explain_skill_provenance", {
      skill_id: skillId,
      version: options.version,
    });
  }

  /**
   * A version's provenance checked against the memory now: the claims and
   * steps whose sources were deleted or merged, a sign to distill it again.
   * Without `version`, the served version.
   */
  async getDrift(skillId: string, options: SkillVersionOptions = {}): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("get_skill_drift", { skill_id: skillId, version: options.version });
  }

  /**
   * An audit of the workspace's skills: ungrounded steps, published skills
   * with no validation, skills that share sources (`reuseCandidates`) or
   * nearly all of them (`duplicateSkills`), and the drifted ones.
   */
  async getGovernance(): Promise<SkillsResponse> {
    return this.transport.request<SkillsResponse>("get_skill_governance", {});
  }
}
