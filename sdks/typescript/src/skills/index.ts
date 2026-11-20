/**
 * Skills: procedures that NAMS distills from a workspace's memory, each
 * grounded in the reasoning, messages and entities it came from, and served as
 * an agentskills.io `SKILL.md` package once a person approves and publishes it.
 * REST only: the bridge transport has none of these methods.
 *
 * Each result has the fields that the pinned spec declares, named as NAMS
 * names them. A field that NAMS sends as null is left out.
 */

import type { Transport } from "../transport/index.js";

/** The skill features that this NAMS enables, and the publish thresholds. */
export interface SkillCapabilities {
  /** Skill generation; when off, the calls that start a run fail with HTTP 501. */
  distillation: boolean;
  /** Extracting steps into a sub-procedure. */
  composition: boolean;
  /** The auto-suggest scan. */
  autosuggest: boolean;
  /** An attestation key is configured, so publishing signs the version. */
  attestationConfigured: boolean;
  /** The lowest grounding score that a distilled version can have. */
  groundingThreshold: number;
  /** The lowest coverage score that a distilled version can have. */
  coverageThreshold: number;
}

/** A run that NAMS queued: follow it with {@link SkillsClient.getRun}. */
export interface SkillRunStarted {
  runId: string;
  status: string;
}

export interface GenerateSkillResult extends SkillRunStarted {
  /**
   * The same scope and skill were sent less than two minutes before, and that
   * run has not finished: `runId` is that run, and `status` its status.
   */
  deduplicated?: boolean;
}

export interface ExtractSubprocedureResult extends SkillRunStarted {
  /** The steps that the run lifts out, as requested. */
  composeStepIds: string[];
}

/** A sub-scope to distill on its own: its ids are a scope for {@link SkillsClient.generate}. */
export interface SkillSplitSuggestion {
  /** The concept that the sub-scope is about. */
  label: string;
  conversationIds: string[];
  focusEntityIds: string[];
}

/** A distillation, scan, edit or extraction run. */
export interface SkillRun {
  id: string;
  /**
   * `queued`, `snapshot_pinned`, `extracting`, `synthesizing`, `validating` or
   * `packaging` while the run works; then `succeeded` or `failed`, or `done`
   * for a scan.
   */
  status: string;
  /** Percent done, from 0 to 100. */
  progress: number;
  /** Why the run failed; empty when it succeeded. */
  error?: string;
  /** For a new skill, empty until the run succeeds. */
  skillId?: string;
  /** The version that the run made, once it succeeds. */
  skillVersionId?: string;
  groundingScore?: number;
  coverageScore?: number;
  /** The quality gate that failed the run, such as `multi_procedure` or `low_coverage`; empty otherwise. */
  failCode: string;
  /** The candidates of a scan, or the procedures that a `multi_procedure` run found. */
  suggestSplit?: SkillSplitSuggestion[];
  suggestSplitJson?: string;
  /** The run's scope as JSON text; absent for an edit, extraction or repair run. */
  scopeJson?: string;
  createdAt: string;
  /** When the run succeeded, or the scan ended. */
  completedAt?: string;
  /** `distill` or `scan`. */
  kind: string;
  /** The create-all batch of the run. */
  batchId?: string;
}

/** A skill with a summary of its latest version. */
export interface SkillSummary {
  id: string;
  name: string;
  description: string;
  /** `draft`, `in_review` or `published`; `published` while a published version serves. */
  status: string;
  latestVersionId: string;
  updatedAt: string;
  /** The latest version's number, absent when that version is missing, as are its score and review status. */
  latestVersion?: string;
  groundingScore?: number;
  /** `pending`, `approved` or `rejected`. */
  reviewStatus?: string;
  /** The served version was signed at publish time. */
  attested: boolean;
  /** `current`, `drifted`, or `unknown` until the drift check has run. */
  driftStatus: string;
  /** The stale claims and steps that the last drift check found, absent before the first. */
  driftStaleClaims?: number;
  driftCheckedAt?: string;
}

/** A finding of the skill-quality lint. */
export interface SkillQualityFinding {
  severity: string;
  code: string;
  message: string;
}

/**
 * A skill and its served version: the published one, else the latest. The
 * served version's fields are absent when that version is missing.
 */
export interface Skill {
  id: string;
  name: string;
  description: string;
  /** `draft`, `in_review` or `published`. */
  status: string;
  latestVersionId: string;
  /** Absent until the skill is published. */
  publishedVersionId?: string;
  servedVersionId?: string;
  /** The served version's `SKILL.md`. */
  skillMd?: string;
  /** `graph` or `prose`. */
  procedureFormat: string;
  /** The format that the run asked for (`graph`, `prose` or `auto`); empty when the version does not record it. */
  requestedProcedureFormat: string;
  /** Why a requested graph became prose, such as `below_min_steps`; empty otherwise. */
  procedureDegradeReason: string;
  coherenceScore?: number;
  /** The number of step communities that the distiller found. */
  coherenceCommunities: number;
  /** The conversations of the cluster that the skill was distilled from. */
  coherenceClusterConvIds: string[];
  attested: boolean;
  /** The concept that the description leads with. */
  leadingWord?: string;
  qualityReport?: SkillQualityFinding[];
  /** `current`, `drifted` or `unknown`. */
  driftStatus: string;
  driftStaleClaims?: number;
  driftCheckedAt?: string;
  createdAt: string;
  updatedAt: string;
}

/** A version of a skill. */
export interface SkillVersion {
  id: string;
  version: string;
  groundingScore: number;
  coverageScore: number;
  /** `pending`, `approved` or `rejected`. */
  reviewStatus: string;
  /** The reviewer's note, absent until the version is reviewed. */
  reviewFeedback?: string;
  specLintStatus: string;
  piiScanStatus: string;
  /** The number of PII matches redacted from the version. */
  piiFindings: number;
  digest: string;
  attested: boolean;
  distilledAt: string;
  /** Absent until the version is published. */
  publishedAt?: string;
}

/** A node that a skill step is grounded in. */
export interface SkillGroundingRef {
  id: string;
  /** The node's label, such as `AgentStep`, `ToolCall`, `Entity`, or `Skill` for the skill a call step runs. */
  kind: string;
}

/** A step of a skill's procedure. */
export interface SkillStep {
  id: string;
  name: string;
  description: string;
  /** `script`, `description`, or `call`, which runs another skill. */
  kind: string;
  /** The tool that a script step runs; empty for other kinds. */
  tool: string;
  inputs: string[];
  outputs: string[];
  /** The status that a script step's tool call ends in; empty for other kinds. */
  expectStatus: string;
  completionCriterion: string;
  position: number;
  dependsOn: string[];
  branchType: string;
  /** The guard of a `one_of` or `retry` branch; empty otherwise. */
  condition: string;
  grounded: SkillGroundingRef[];
}

/** A skill, every version of it (the newest first), and its served version's steps. */
export interface SkillDetail {
  skill: Skill;
  versions: SkillVersion[];
  /** In order; empty for a prose skill. */
  steps: SkillStep[];
}

export interface ReviewSkillResult {
  /** The latest version's review status after the decision: `approved` or `rejected`. */
  reviewStatus: string;
  skillId: string;
}

export interface PublishSkillResult {
  /** `published`. */
  status: string;
  skillId: string;
  /** The version was signed; false when NAMS has no attestation key, or signing failed. */
  attested: boolean;
}

export interface DeleteSkillResult {
  /** `deleted`. */
  status: string;
  skillId: string;
}

/** A published skill of the discovery manifest; its fields describe the served version. */
export interface PublishedSkill {
  name: string;
  /** `skill-md`. */
  type: string;
  description: string;
  version: string;
  digest: string;
  /** `graph` or `prose`. */
  procedureFormat: string;
  attested: boolean;
  /** The path of the download. */
  downloadUrl: string;
  /** The path of the provenance. */
  explainUrl: string;
}

/** The workspace's published skills as an agentskills.io discovery manifest. */
export interface PublishedSkills {
  /** The manifest's `$schema`. */
  schema: string;
  workspaceId: string;
  skills: PublishedSkill[];
}

/**
 * A version's attestation check. A verified one has `versionId`, `digest` and
 * `workspaceId`; one that is not has `reason`.
 */
export interface SkillVerification {
  verified: boolean;
  /** Such as `not attested`, `no attestation key configured`, an invalid signature or a binding mismatch. */
  reason?: string;
  versionId?: string;
  digest?: string;
  workspaceId?: string;
}

/** A node that grounds a claim or a step. */
export interface SkillProvenanceSource {
  id: string;
  /**
   * For a claim, the kind of memory: `decision`, `tool_call`, `entity`,
   * `message`, `observation` or `reflection`. For a step, the node's label.
   */
  kind: string;
  /** The source's name or text, with PII redacted. */
  summary: string;
}

/** A claim of a version and the memory that grounds it. */
export interface SkillClaimProvenance {
  claimId: string;
  /** The `SKILL.md` component: `procedure`, `domain_model`, `exemplar`, `success_criteria` or `anti_pattern`. */
  component: string;
  text: string;
  groundedIn: SkillProvenanceSource[];
}

/** A procedure step of a version and what grounds it. */
export interface SkillStepProvenance {
  stepId: string;
  name: string;
  /** `script`, `description` or `call`. */
  kind: string;
  tool: string;
  completionCriterion: string;
  groundedIn: SkillProvenanceSource[];
}

export interface SkillProvenance {
  skillId: string;
  claims: SkillClaimProvenance[];
  /** In order; empty for a prose skill. */
  steps: SkillStepProvenance[];
}

/** A claim (`claimId`) or a step (`stepId`) whose grounding has drifted. */
export interface SkillStaleEntry {
  claimId?: string;
  stepId?: string;
  /** Sources that were deleted. */
  missingSources?: string[];
  /** Sources that were merged into another node. */
  changedSources?: string[];
}

/** A script step whose grounded tool calls no longer end in the status that it expects. */
export interface SkillContradiction {
  stepId: string;
  expectStatus: string;
  liveStatus: string;
}

export interface SkillDriftReport {
  skillVersionId: string;
  /** `drifted` when a claim or step lost a source, or a step's tool now ends in another status; else `current`. */
  status: string;
  totalClaims: number;
  /** The claims whose sources were deleted or merged; absent when there are none, as are the steps. */
  staleClaims?: SkillStaleEntry[];
  /** The procedure steps that the version recorded; 0 for a prose skill. */
  totalSteps: number;
  staleSteps?: SkillStaleEntry[];
  contradictedSteps?: SkillContradiction[];
}

/** A skill, by id and name. */
export interface SkillRef {
  skillId: string;
  skillName: string;
}

/** A step that lost its grounding. */
export interface SkillUngroundedStep extends SkillRef {
  stepId: string;
  stepName: string;
}

/** A skill that the last drift check found drifted. */
export interface SkillDriftedRef extends SkillRef {
  /** The stale claims and steps that the check found. */
  staleClaims: number;
}

/** A source node of a skill's grounding. */
export interface SkillSourceRef {
  sourceId: string;
  /** The node's label. */
  sourceLabel: string;
}

/** Skills whose steps are grounded in the same sources. */
export interface SkillOverlapGroup {
  skillIds: string[];
  skillNames: string[];
  /** The number of sources that exactly the skills of the group are grounded in. */
  sharedSourceCount: number;
  /** Up to five of the shared sources. */
  sampleSources: SkillSourceRef[];
  /** `sharedSourceCount` divided by the source count of the group's smallest skill. */
  overlapRatio: number;
}

/** An audit of the latest version of each skill of the workspace. */
export interface SkillGovernance {
  /** Steps with no grounding and no called skill. */
  ungroundedSteps: SkillUngroundedStep[];
  /** Published skills with no `success_criteria` component. */
  missingValidation: SkillRef[];
  /** Skills that share part of their grounding (`overlapRatio` below 0.8), the highest first. */
  reuseCandidates: SkillOverlapGroup[];
  /** Skills whose grounding is mostly the same (`overlapRatio` of 0.8 or more), the highest first. */
  duplicateSkills: SkillOverlapGroup[];
  drifted: SkillDriftedRef[];
}

/**
 * One change of an edit, applied in order: `reorder` needs `position`,
 * `retype` needs `kind`, and `edit_criterion` needs `criterion`.
 */
export interface SkillEditOp {
  op: "reorder" | "retype" | "edit_criterion" | "remove";
  stepId: string;
  position?: number;
  kind?: "script" | "description";
  criterion?: string;
}

/** A step of a version with an edit applied. */
export interface SkillEditStep {
  id: string;
  kind: string;
  position: number;
  /** The steps that this one runs after; absent when there are none. */
  dependsOn?: string[];
  branchType: string;
  completionCriterion: string;
}

export interface SkillEditPreview {
  valid: boolean;
  /** What makes the edited procedure invalid; absent when it is valid. */
  errors?: string[];
  steps: SkillEditStep[];
}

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

export interface SkillEditOptions {
  /** The version to edit; the served version when left out. */
  version?: string;
}

export interface ExtractSubprocedureOptions {
  /** A name for the new sub-procedure skill. */
  name?: string;
}

export class SkillsClient {
  constructor(private readonly transport: Transport) {}

  /**
   * The skill features that this NAMS enables (`distillation`,
   * `composition`, `autosuggest`, `attestationConfigured`) and the publish
   * thresholds (`groundingThreshold`, `coverageThreshold`). A call to a
   * feature that is off fails with HTTP 501.
   */
  async getCapabilities(): Promise<SkillCapabilities> {
    return this.transport.request<SkillCapabilities>("get_skill_capabilities", {});
  }

  /**
   * Start distilling a skill from `scope`. NAMS answers at once with the
   * `runId` to follow with {@link getRun}. The same scope and skill sent again
   * within two minutes, while that run is in flight, return that run with
   * `deduplicated`.
   */
  async generate(scope: SkillScope, options: GenerateSkillOptions = {}): Promise<GenerateSkillResult> {
    return this.transport.request<GenerateSkillResult>("generate_skill", {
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
  async getRun(runId: string): Promise<SkillRun> {
    return this.transport.request<SkillRun>("get_skill_run", { run_id: runId });
  }

  /** The workspace's skills, each with a summary of its latest version, the most recently updated first. */
  async list(): Promise<SkillSummary[]> {
    return this.transport.request<SkillSummary[]>("list_skills", {});
  }

  /**
   * A skill (`skill`, with the `SKILL.md` of its served version), its
   * `versions`, and the `steps` of its served version.
   */
  async get(skillId: string): Promise<SkillDetail> {
    return this.transport.request<SkillDetail>("get_skill", { skill_id: skillId });
  }

  /**
   * Approve or reject the latest version of a skill, which must be pending
   * review: a second decision fails with HTTP 409. An approved version can be
   * published; a rejected skill returns to draft.
   */
  async review(
    skillId: string,
    decision: SkillReviewDecision,
    options: ReviewSkillOptions = {},
  ): Promise<ReviewSkillResult> {
    return this.transport.request<ReviewSkillResult>("review_skill", {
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
  async publish(skillId: string): Promise<PublishSkillResult> {
    return this.transport.request<PublishSkillResult>("publish_skill", { skill_id: skillId });
  }

  /**
   * Delete a skill with all its versions; the memory it came from stays. NAMS
   * refuses with HTTP 409 while another skill calls it or a run for it is in
   * flight.
   */
  async delete(skillId: string): Promise<DeleteSkillResult> {
    return this.transport.request<DeleteSkillResult>("delete_skill", { skill_id: skillId });
  }

  /**
   * The workspace's published skills as an agentskills.io discovery list:
   * each with its served version, digest, whether it is attested, and its
   * download path.
   */
  async listPublished(): Promise<PublishedSkills> {
    return this.transport.request<PublishedSkills>("list_published_skills", {});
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
  async verify(skillId: string, options: SkillVersionOptions = {}): Promise<SkillVerification> {
    return this.transport.request<SkillVerification>("verify_skill", { skill_id: skillId, version: options.version });
  }

  /**
   * Each claim and step of a version with the decisions, entities and
   * messages that ground it. Without `version`, the served version.
   */
  async explainProvenance(skillId: string, options: SkillVersionOptions = {}): Promise<SkillProvenance> {
    return this.transport.request<SkillProvenance>("explain_skill_provenance", {
      skill_id: skillId,
      version: options.version,
    });
  }

  /**
   * A version's provenance checked against the memory now: the claims and
   * steps whose sources were deleted or merged, a sign to distill it again.
   * Without `version`, the served version.
   */
  async getDrift(skillId: string, options: SkillVersionOptions = {}): Promise<SkillDriftReport> {
    return this.transport.request<SkillDriftReport>("get_skill_drift", { skill_id: skillId, version: options.version });
  }

  /**
   * An audit of the workspace's skills: ungrounded steps, published skills
   * with no validation, skills that share sources (`reuseCandidates`) or
   * nearly all of them (`duplicateSkills`), and the drifted ones.
   */
  async getGovernance(): Promise<SkillGovernance> {
    return this.transport.request<SkillGovernance>("get_skill_governance", {});
  }

  /**
   * Check an edit of a skill's procedure against its graph, and return the
   * steps with the edit applied, without changing the skill. Without
   * `version`, the served version.
   */
  async previewEdit(skillId: string, ops: SkillEditOp[], options: SkillEditOptions = {}): Promise<SkillEditPreview> {
    return this.transport.request<SkillEditPreview>("preview_skill_edit", {
      skill_id: skillId,
      ops: editOps(ops),
      version: options.version,
    });
  }

  /**
   * Check an edit again and queue a run that applies it as a new version for
   * review; the published version serves until that one is published. NAMS
   * refuses an empty or invalid edit with HTTP 400.
   */
  async commitEdit(skillId: string, ops: SkillEditOp[], options: SkillEditOptions = {}): Promise<SkillRunStarted> {
    return this.transport.request<SkillRunStarted>("commit_skill_edit", {
      skill_id: skillId,
      ops: editOps(ops),
      version: options.version,
    });
  }

  /**
   * Queue a run that lifts steps of the served version, none of them a call
   * step, into a new sub-procedure skill, which the parent then calls. NAMS
   * answers HTTP 501 when composition is off.
   */
  async extractSubprocedure(
    skillId: string,
    stepIds: string[],
    options: ExtractSubprocedureOptions = {},
  ): Promise<ExtractSubprocedureResult> {
    return this.transport.request<ExtractSubprocedureResult>("extract_skill_subprocedure", {
      skill_id: skillId,
      step_ids: stepIds,
      name: options.name,
    });
  }
}

function editOps(ops: SkillEditOp[]): Record<string, unknown>[] {
  return ops.map((op) => ({
    op: op.op,
    step_id: op.stepId,
    position: op.position,
    kind: op.kind,
    criterion: op.criterion,
  }));
}
