using System.Text.Json.Serialization;

namespace Neo4j.Nams.Models;

/// <summary>What a skill distillation reads from the workspace's memory.</summary>
public enum SkillScopeType
{
    Workspace,
    Conversations,
    Traces,
    Entity,
    OntologyClass,
    Time
}

/// <summary>
/// The slice of memory that <see cref="Skills.SkillsClient.GenerateAsync"/> distills.
/// Each type but <see cref="SkillScopeType.Workspace"/> needs its property:
/// <see cref="ConversationIds"/>, <see cref="TraceIds"/> (reasoning traces, their
/// steps and the messages they brought), <see cref="EntityId"/>,
/// <see cref="OntologyClass"/>, or <see cref="From"/> and <see cref="To"/>.
/// </summary>
public sealed record SkillScope(SkillScopeType Type)
{
    /// <summary>Reads only this user's memory; composes with any type.</summary>
    public string? UserId { get; init; }
    public IReadOnlyList<string>? ConversationIds { get; init; }
    public IReadOnlyList<string>? TraceIds { get; init; }
    public string? EntityId { get; init; }
    public string? OntologyClass { get; init; }
    /// <summary>An ISO 8601 time.</summary>
    public string? From { get; init; }
    /// <summary>An ISO 8601 time.</summary>
    public string? To { get; init; }
    /// <summary>Narrows a re-distill to one community of steps.</summary>
    public IReadOnlyList<string>? FocusEntityIds { get; init; }
}

/// <summary>The form of a skill's procedure.</summary>
public enum SkillProcedureFormat
{
    Graph,
    Prose
}

/// <summary>Approves or rejects a skill's latest version.</summary>
public enum SkillReviewDecision
{
    Approve,
    Reject
}

/// <summary>The change that a <see cref="SkillEditOp"/> makes.</summary>
public enum SkillEditOpKind
{
    Reorder,
    Retype,
    EditCriterion,
    Remove
}

/// <summary>
/// One change of an edit, applied in order: <see cref="SkillEditOpKind.Reorder"/> needs
/// <see cref="Position"/>, <see cref="SkillEditOpKind.Retype"/> needs <see cref="Kind"/> (<c>script</c>
/// or <c>description</c>), and <see cref="SkillEditOpKind.EditCriterion"/> needs <see cref="Criterion"/>.
/// </summary>
public sealed record SkillEditOp(SkillEditOpKind Op, string StepId)
{
    public int? Position { get; init; }
    public string? Kind { get; init; }
    public string? Criterion { get; init; }
}

// Each Skills result has the fields that the pinned spec declares; a field
// that NAMS sends as null, or leaves out, is null.

/// <summary>The skill features that this NAMS enables, and the publish thresholds.</summary>
public class SkillCapabilities
{
    /// <summary>Skill generation; when off, the calls that start a run fail with HTTP 501.</summary>
    [JsonPropertyName("distillation")] public bool Distillation { get; set; }
    /// <summary>Extracting steps into a sub-procedure.</summary>
    [JsonPropertyName("composition")] public bool Composition { get; set; }
    [JsonPropertyName("autosuggest")] public bool Autosuggest { get; set; }
    /// <summary>An attestation key is configured, so publishing signs the version.</summary>
    [JsonPropertyName("attestation_configured")] public bool AttestationConfigured { get; set; }
    /// <summary>The lowest grounding score that a distilled version can have.</summary>
    [JsonPropertyName("grounding_threshold")] public double GroundingThreshold { get; set; }
    /// <summary>The lowest coverage score that a distilled version can have.</summary>
    [JsonPropertyName("coverage_threshold")] public double CoverageThreshold { get; set; }
}

/// <summary>A run that NAMS queued: follow it with <see cref="Skills.SkillsClient.GetRunAsync"/>.</summary>
public class SkillRunStarted
{
    [JsonPropertyName("run_id")] public string RunId { get; set; } = "";
    [JsonPropertyName("status")] public string Status { get; set; } = "";
}

/// <summary>The answer to <see cref="Skills.SkillsClient.GenerateAsync"/>.</summary>
public class GenerateSkillResult : SkillRunStarted
{
    /// <summary>
    /// The same scope and skill were sent less than two minutes before, and that run has not finished:
    /// <see cref="SkillRunStarted.RunId"/> is that run.
    /// </summary>
    [JsonPropertyName("deduplicated")] public bool? Deduplicated { get; set; }
}

/// <summary>The answer to <see cref="Skills.SkillsClient.ExtractSubprocedureAsync"/>.</summary>
public class ExtractSubprocedureResult : SkillRunStarted
{
    /// <summary>The steps that the run lifts out, as requested.</summary>
    [JsonPropertyName("compose_step_ids")] public List<string> ComposeStepIds { get; set; } = new();
}

/// <summary>A sub-scope to distill on its own: its ids are a scope for <see cref="Skills.SkillsClient.GenerateAsync"/>.</summary>
public class SkillSplitSuggestion
{
    [JsonPropertyName("label")] public string Label { get; set; } = "";
    [JsonPropertyName("conversation_ids")] public List<string> ConversationIds { get; set; } = new();
    [JsonPropertyName("focus_entity_ids")] public List<string> FocusEntityIds { get; set; } = new();
}

/// <summary>A distillation, scan, edit or extraction run.</summary>
public class SkillRun
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    /// <summary>
    /// <c>queued</c>, <c>snapshot_pinned</c>, <c>extracting</c>, <c>synthesizing</c>, <c>validating</c> or
    /// <c>packaging</c> while the run works; then <c>succeeded</c> or <c>failed</c>, or <c>done</c> for a scan.
    /// </summary>
    [JsonPropertyName("status")] public string Status { get; set; } = "";
    /// <summary>Percent done, from 0 to 100.</summary>
    [JsonPropertyName("progress")] public int Progress { get; set; }
    /// <summary>Why the run failed; empty when it succeeded.</summary>
    [JsonPropertyName("error")] public string? Error { get; set; }
    /// <summary>For a new skill, empty until the run succeeds.</summary>
    [JsonPropertyName("skill_id")] public string? SkillId { get; set; }
    [JsonPropertyName("skill_version_id")] public string? SkillVersionId { get; set; }
    [JsonPropertyName("grounding_score")] public double? GroundingScore { get; set; }
    [JsonPropertyName("coverage_score")] public double? CoverageScore { get; set; }
    /// <summary>The quality gate that failed the run, such as <c>multi_procedure</c>; empty otherwise.</summary>
    [JsonPropertyName("fail_code")] public string FailCode { get; set; } = "";
    /// <summary>The candidates of a scan, or the procedures that a <c>multi_procedure</c> run found.</summary>
    [JsonPropertyName("suggest_split")] public List<SkillSplitSuggestion>? SuggestSplit { get; set; }
    [JsonPropertyName("suggest_split_json")] public string? SuggestSplitJson { get; set; }
    /// <summary>The run's scope as JSON text; null for an edit, extraction or repair run.</summary>
    [JsonPropertyName("scope_json")] public string? ScopeJson { get; set; }
    [JsonPropertyName("created_at")] public string CreatedAt { get; set; } = "";
    [JsonPropertyName("completed_at")] public string? CompletedAt { get; set; }
    /// <summary><c>distill</c> or <c>scan</c>.</summary>
    [JsonPropertyName("kind")] public string Kind { get; set; } = "";
    [JsonPropertyName("batch_id")] public string? BatchId { get; set; }
}

/// <summary>A skill with a summary of its latest version.</summary>
public class SkillSummary
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("description")] public string Description { get; set; } = "";
    /// <summary><c>draft</c>, <c>in_review</c> or <c>published</c>.</summary>
    [JsonPropertyName("status")] public string Status { get; set; } = "";
    [JsonPropertyName("latest_version_id")] public string LatestVersionId { get; set; } = "";
    [JsonPropertyName("updated_at")] public string UpdatedAt { get; set; } = "";
    /// <summary>The latest version's number, null when that version is missing, as are its score and review status.</summary>
    [JsonPropertyName("latest_version")] public string? LatestVersion { get; set; }
    [JsonPropertyName("grounding_score")] public double? GroundingScore { get; set; }
    [JsonPropertyName("review_status")] public string? ReviewStatus { get; set; }
    [JsonPropertyName("attested")] public bool Attested { get; set; }
    /// <summary><c>current</c>, <c>drifted</c>, or <c>unknown</c> until the drift check has run.</summary>
    [JsonPropertyName("drift_status")] public string DriftStatus { get; set; } = "";
    /// <summary>What the last drift check found; null before the first.</summary>
    [JsonPropertyName("drift_stale_claims")] public int? DriftStaleClaims { get; set; }
    [JsonPropertyName("drift_checked_at")] public string? DriftCheckedAt { get; set; }
}

/// <summary>A finding of the skill-quality lint.</summary>
public class SkillQualityFinding
{
    [JsonPropertyName("severity")] public string Severity { get; set; } = "";
    [JsonPropertyName("code")] public string Code { get; set; } = "";
    [JsonPropertyName("message")] public string Message { get; set; } = "";
}

/// <summary>
/// A skill and its served version: the published one, else the latest. The served version's properties are null
/// when that version is missing.
/// </summary>
public class Skill
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("description")] public string Description { get; set; } = "";
    [JsonPropertyName("status")] public string Status { get; set; } = "";
    [JsonPropertyName("latest_version_id")] public string LatestVersionId { get; set; } = "";
    /// <summary>Null until the skill is published.</summary>
    [JsonPropertyName("published_version_id")] public string? PublishedVersionId { get; set; }
    [JsonPropertyName("served_version_id")] public string? ServedVersionId { get; set; }
    /// <summary>The served version's <c>SKILL.md</c>.</summary>
    [JsonPropertyName("skill_md")] public string? SkillMd { get; set; }
    /// <summary><c>graph</c> or <c>prose</c>.</summary>
    [JsonPropertyName("procedure_format")] public string ProcedureFormat { get; set; } = "";
    /// <summary><c>graph</c>, <c>prose</c> or <c>auto</c>; empty when the version does not record it.</summary>
    [JsonPropertyName("requested_procedure_format")] public string RequestedProcedureFormat { get; set; } = "";
    /// <summary>Why a requested graph became prose; empty otherwise.</summary>
    [JsonPropertyName("procedure_degrade_reason")] public string ProcedureDegradeReason { get; set; } = "";
    [JsonPropertyName("coherence_score")] public double? CoherenceScore { get; set; }
    [JsonPropertyName("coherence_communities")] public int CoherenceCommunities { get; set; }
    [JsonPropertyName("coherence_cluster_conv_ids")] public List<string> CoherenceClusterConvIds { get; set; } = new();
    [JsonPropertyName("attested")] public bool Attested { get; set; }
    [JsonPropertyName("leading_word")] public string? LeadingWord { get; set; }
    [JsonPropertyName("quality_report")] public List<SkillQualityFinding>? QualityReport { get; set; }
    [JsonPropertyName("drift_status")] public string DriftStatus { get; set; } = "";
    [JsonPropertyName("drift_stale_claims")] public int? DriftStaleClaims { get; set; }
    [JsonPropertyName("drift_checked_at")] public string? DriftCheckedAt { get; set; }
    [JsonPropertyName("created_at")] public string CreatedAt { get; set; } = "";
    [JsonPropertyName("updated_at")] public string UpdatedAt { get; set; } = "";
}

/// <summary>A version of a skill.</summary>
public class SkillVersion
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("version")] public string Version { get; set; } = "";
    [JsonPropertyName("grounding_score")] public double GroundingScore { get; set; }
    [JsonPropertyName("coverage_score")] public double CoverageScore { get; set; }
    /// <summary><c>pending</c>, <c>approved</c> or <c>rejected</c>.</summary>
    [JsonPropertyName("review_status")] public string ReviewStatus { get; set; } = "";
    /// <summary>Null until the version is reviewed.</summary>
    [JsonPropertyName("review_feedback")] public string? ReviewFeedback { get; set; }
    [JsonPropertyName("spec_lint_status")] public string SpecLintStatus { get; set; } = "";
    [JsonPropertyName("pii_scan_status")] public string PiiScanStatus { get; set; } = "";
    /// <summary>The number of PII matches redacted from the version.</summary>
    [JsonPropertyName("pii_findings")] public int PiiFindings { get; set; }
    [JsonPropertyName("digest")] public string Digest { get; set; } = "";
    [JsonPropertyName("attested")] public bool Attested { get; set; }
    [JsonPropertyName("distilled_at")] public string DistilledAt { get; set; } = "";
    /// <summary>Null until the version is published.</summary>
    [JsonPropertyName("published_at")] public string? PublishedAt { get; set; }
}

/// <summary>A node that a skill step is grounded in; <see cref="Kind"/> is its label.</summary>
public class SkillGroundingRef
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("kind")] public string Kind { get; set; } = "";
}

/// <summary>A step of a skill's procedure.</summary>
public class SkillStep
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("description")] public string Description { get; set; } = "";
    /// <summary><c>script</c>, <c>description</c>, or <c>call</c>, which runs another skill.</summary>
    [JsonPropertyName("kind")] public string Kind { get; set; } = "";
    /// <summary>Empty but for a script step, as is <see cref="ExpectStatus"/>.</summary>
    [JsonPropertyName("tool")] public string Tool { get; set; } = "";
    [JsonPropertyName("inputs")] public List<string> Inputs { get; set; } = new();
    [JsonPropertyName("outputs")] public List<string> Outputs { get; set; } = new();
    [JsonPropertyName("expect_status")] public string ExpectStatus { get; set; } = "";
    [JsonPropertyName("completion_criterion")] public string CompletionCriterion { get; set; } = "";
    [JsonPropertyName("position")] public int Position { get; set; }
    [JsonPropertyName("depends_on")] public List<string> DependsOn { get; set; } = new();
    [JsonPropertyName("branch_type")] public string BranchType { get; set; } = "";
    /// <summary>The guard of a <c>one_of</c> or <c>retry</c> branch; empty otherwise.</summary>
    [JsonPropertyName("condition")] public string Condition { get; set; } = "";
    [JsonPropertyName("grounded")] public List<SkillGroundingRef> Grounded { get; set; } = new();
}

/// <summary>A skill, every version of it (the newest first), and its served version's steps, in order.</summary>
public class SkillDetail
{
    [JsonPropertyName("skill")] public Skill Skill { get; set; } = new();
    [JsonPropertyName("versions")] public List<SkillVersion> Versions { get; set; } = new();
    [JsonPropertyName("steps")] public List<SkillStep> Steps { get; set; } = new();
}

/// <summary>The answer to <see cref="Skills.SkillsClient.ReviewAsync"/>.</summary>
public class ReviewSkillResult
{
    /// <summary><c>approved</c> or <c>rejected</c>.</summary>
    [JsonPropertyName("review_status")] public string ReviewStatus { get; set; } = "";
    [JsonPropertyName("skill_id")] public string SkillId { get; set; } = "";
}

/// <summary>The answer to <see cref="Skills.SkillsClient.PublishAsync"/>.</summary>
public class PublishSkillResult
{
    [JsonPropertyName("status")] public string Status { get; set; } = "";
    [JsonPropertyName("skill_id")] public string SkillId { get; set; } = "";
    /// <summary>False when NAMS has no attestation key, or signing failed.</summary>
    [JsonPropertyName("attested")] public bool Attested { get; set; }
}

/// <summary>The answer to <see cref="Skills.SkillsClient.DeleteAsync"/>.</summary>
public class DeleteSkillResult
{
    [JsonPropertyName("status")] public string Status { get; set; } = "";
    [JsonPropertyName("skill_id")] public string SkillId { get; set; } = "";
}

/// <summary>A published skill of the discovery manifest, as its served version.</summary>
public class PublishedSkill
{
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("type")] public string Type { get; set; } = "";
    [JsonPropertyName("description")] public string Description { get; set; } = "";
    [JsonPropertyName("version")] public string Version { get; set; } = "";
    [JsonPropertyName("digest")] public string Digest { get; set; } = "";
    [JsonPropertyName("procedure_format")] public string ProcedureFormat { get; set; } = "";
    [JsonPropertyName("attested")] public bool Attested { get; set; }
    [JsonPropertyName("download_url")] public string DownloadUrl { get; set; } = "";
    [JsonPropertyName("explain_url")] public string ExplainUrl { get; set; } = "";
}

/// <summary>The workspace's published skills as an agentskills.io discovery manifest.</summary>
public class PublishedSkills
{
    /// <summary>The manifest's <c>$schema</c>.</summary>
    [JsonPropertyName("schema")] public string Schema { get; set; } = "";
    [JsonPropertyName("workspace_id")] public string WorkspaceId { get; set; } = "";
    [JsonPropertyName("skills")] public List<PublishedSkill> Skills { get; set; } = new();
}

/// <summary>
/// A version's attestation check. A verified one has <see cref="VersionId"/>, <see cref="Digest"/> and
/// <see cref="WorkspaceId"/>; one that is not has <see cref="Reason"/>.
/// </summary>
public class SkillVerification
{
    [JsonPropertyName("verified")] public bool Verified { get; set; }
    [JsonPropertyName("reason")] public string? Reason { get; set; }
    [JsonPropertyName("version_id")] public string? VersionId { get; set; }
    [JsonPropertyName("digest")] public string? Digest { get; set; }
    [JsonPropertyName("workspace_id")] public string? WorkspaceId { get; set; }
}

/// <summary>A node that grounds a claim or a step, with its text, PII redacted.</summary>
public class SkillProvenanceSource
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("kind")] public string Kind { get; set; } = "";
    [JsonPropertyName("summary")] public string Summary { get; set; } = "";
}

/// <summary>A claim of a version and the memory that grounds it.</summary>
public class SkillClaimProvenance
{
    [JsonPropertyName("claim_id")] public string ClaimId { get; set; } = "";
    /// <summary><c>procedure</c>, <c>domain_model</c>, <c>exemplar</c>, <c>success_criteria</c> or <c>anti_pattern</c>.</summary>
    [JsonPropertyName("component")] public string Component { get; set; } = "";
    [JsonPropertyName("text")] public string Text { get; set; } = "";
    [JsonPropertyName("grounded_in")] public List<SkillProvenanceSource> GroundedIn { get; set; } = new();
}

/// <summary>A procedure step of a version and what grounds it.</summary>
public class SkillStepProvenance
{
    [JsonPropertyName("step_id")] public string StepId { get; set; } = "";
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("kind")] public string Kind { get; set; } = "";
    [JsonPropertyName("tool")] public string Tool { get; set; } = "";
    [JsonPropertyName("completion_criterion")] public string CompletionCriterion { get; set; } = "";
    [JsonPropertyName("grounded_in")] public List<SkillProvenanceSource> GroundedIn { get; set; } = new();
}

/// <summary>The provenance of each claim and step of a version.</summary>
public class SkillProvenance
{
    [JsonPropertyName("skill_id")] public string SkillId { get; set; } = "";
    [JsonPropertyName("claims")] public List<SkillClaimProvenance> Claims { get; set; } = new();
    [JsonPropertyName("steps")] public List<SkillStepProvenance> Steps { get; set; } = new();
}

/// <summary>
/// A claim (<see cref="ClaimId"/>) or a step (<see cref="StepId"/>) whose sources were deleted
/// (<see cref="MissingSources"/>) or merged into another node (<see cref="ChangedSources"/>).
/// </summary>
public class SkillStaleEntry
{
    [JsonPropertyName("claim_id")] public string? ClaimId { get; set; }
    [JsonPropertyName("step_id")] public string? StepId { get; set; }
    [JsonPropertyName("missing_sources")] public List<string>? MissingSources { get; set; }
    [JsonPropertyName("changed_sources")] public List<string>? ChangedSources { get; set; }
}

/// <summary>A script step whose grounded tool calls no longer end in the status that it expects.</summary>
public class SkillContradiction
{
    [JsonPropertyName("step_id")] public string StepId { get; set; } = "";
    [JsonPropertyName("expect_status")] public string ExpectStatus { get; set; } = "";
    [JsonPropertyName("live_status")] public string LiveStatus { get; set; } = "";
}

/// <summary>A version's provenance checked against the memory now.</summary>
public class SkillDriftReport
{
    [JsonPropertyName("skill_version_id")] public string SkillVersionId { get; set; } = "";
    /// <summary><c>current</c> or <c>drifted</c>.</summary>
    [JsonPropertyName("status")] public string Status { get; set; } = "";
    [JsonPropertyName("total_claims")] public int TotalClaims { get; set; }
    /// <summary>Null when there are none, as are the steps.</summary>
    [JsonPropertyName("stale_claims")] public List<SkillStaleEntry>? StaleClaims { get; set; }
    /// <summary>0 for a prose skill.</summary>
    [JsonPropertyName("total_steps")] public int TotalSteps { get; set; }
    [JsonPropertyName("stale_steps")] public List<SkillStaleEntry>? StaleSteps { get; set; }
    [JsonPropertyName("contradicted_steps")] public List<SkillContradiction>? ContradictedSteps { get; set; }
}

/// <summary>A skill, by id and name.</summary>
public class SkillRef
{
    [JsonPropertyName("skill_id")] public string SkillId { get; set; } = "";
    [JsonPropertyName("skill_name")] public string SkillName { get; set; } = "";
}

/// <summary>A step that lost its grounding.</summary>
public class SkillUngroundedStep : SkillRef
{
    [JsonPropertyName("step_id")] public string StepId { get; set; } = "";
    [JsonPropertyName("step_name")] public string StepName { get; set; } = "";
}

/// <summary>A skill that the last drift check found drifted, with the stale claims and steps that it found.</summary>
public class SkillDriftedRef : SkillRef
{
    [JsonPropertyName("stale_claims")] public int StaleClaims { get; set; }
}

/// <summary>A source node of a skill's grounding; <see cref="SourceLabel"/> is its label.</summary>
public class SkillSourceRef
{
    [JsonPropertyName("source_id")] public string SourceId { get; set; } = "";
    [JsonPropertyName("source_label")] public string SourceLabel { get; set; } = "";
}

/// <summary>Skills whose steps are grounded in the same sources.</summary>
public class SkillOverlapGroup
{
    [JsonPropertyName("skill_ids")] public List<string> SkillIds { get; set; } = new();
    [JsonPropertyName("skill_names")] public List<string> SkillNames { get; set; } = new();
    [JsonPropertyName("shared_source_count")] public int SharedSourceCount { get; set; }
    /// <summary>Up to five of the shared sources.</summary>
    [JsonPropertyName("sample_sources")] public List<SkillSourceRef> SampleSources { get; set; } = new();
    /// <summary><see cref="SharedSourceCount"/> over the source count of the group's smallest skill.</summary>
    [JsonPropertyName("overlap_ratio")] public double OverlapRatio { get; set; }
}

/// <summary>An audit of the latest version of each skill of the workspace.</summary>
public class SkillGovernance
{
    [JsonPropertyName("ungrounded_steps")] public List<SkillUngroundedStep> UngroundedSteps { get; set; } = new();
    /// <summary>Published skills with no <c>success_criteria</c> component.</summary>
    [JsonPropertyName("missing_validation")] public List<SkillRef> MissingValidation { get; set; } = new();
    /// <summary>An overlap ratio below 0.8, the highest first.</summary>
    [JsonPropertyName("reuse_candidates")] public List<SkillOverlapGroup> ReuseCandidates { get; set; } = new();
    /// <summary>An overlap ratio of 0.8 or more, the highest first.</summary>
    [JsonPropertyName("duplicate_skills")] public List<SkillOverlapGroup> DuplicateSkills { get; set; } = new();
    [JsonPropertyName("drifted")] public List<SkillDriftedRef> Drifted { get; set; } = new();
}

/// <summary>A step of a version with an edit applied.</summary>
public class SkillEditStep
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("kind")] public string Kind { get; set; } = "";
    [JsonPropertyName("position")] public int Position { get; set; }
    /// <summary>Null when the step runs after no other.</summary>
    [JsonPropertyName("depends_on")] public List<string>? DependsOn { get; set; }
    [JsonPropertyName("branch_type")] public string BranchType { get; set; } = "";
    [JsonPropertyName("completion_criterion")] public string CompletionCriterion { get; set; } = "";
}

/// <summary>The answer to <see cref="Skills.SkillsClient.PreviewEditAsync"/>.</summary>
public class SkillEditPreview
{
    [JsonPropertyName("valid")] public bool Valid { get; set; }
    /// <summary>What makes the edited procedure invalid; null when it is valid.</summary>
    [JsonPropertyName("errors")] public List<string>? Errors { get; set; }
    [JsonPropertyName("steps")] public List<SkillEditStep> Steps { get; set; } = new();
}
