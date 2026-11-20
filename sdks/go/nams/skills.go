package nams

import "context"

// SkillsClient reads and manages the skills that NAMS distills from a
// workspace's memory: procedures grounded in the reasoning, messages and
// entities they came from, served as agentskills.io SKILL.md packages once a
// person approves and publishes them. Hosted only: on the bridge transport
// each method fails with a *NotSupportedError before any request.
type SkillsClient struct {
	transport Transport
}

// SkillCapabilities are the skill features that this NAMS enables, and the
// publish thresholds.
type SkillCapabilities struct {
	// Distillation is skill generation; when it is off, the calls that start
	// a run fail with HTTP 501.
	Distillation bool `json:"distillation"`
	// Composition is extracting steps into a sub-procedure.
	Composition bool `json:"composition"`
	Autosuggest bool `json:"autosuggest"`
	// AttestationConfigured reports an attestation key, so publishing signs
	// the version.
	AttestationConfigured bool `json:"attestation_configured"`
	// GroundingThreshold and CoverageThreshold are the lowest scores that a
	// distilled version can have.
	GroundingThreshold float64 `json:"grounding_threshold"`
	CoverageThreshold  float64 `json:"coverage_threshold"`
}

// SkillRunStarted is a run that NAMS queued: follow it with GetRun.
type SkillRunStarted struct {
	RunID  string `json:"run_id"`
	Status string `json:"status"`
}

// GenerateSkillResult is the answer to Generate.
type GenerateSkillResult struct {
	RunID  string `json:"run_id"`
	Status string `json:"status"`
	// Deduplicated reports that the same scope and skill were sent less than
	// two minutes before, and that run has not finished: RunID is that run,
	// and Status its status.
	Deduplicated bool `json:"deduplicated,omitempty"`
}

// ExtractSubprocedureResult is the answer to ExtractSubprocedure.
type ExtractSubprocedureResult struct {
	RunID  string `json:"run_id"`
	Status string `json:"status"`
	// ComposeStepIDs are the steps that the run lifts out, as requested.
	ComposeStepIDs []string `json:"compose_step_ids"`
}

// SkillSplitSuggestion is a sub-scope to distill on its own: its ids are a
// scope for Generate.
type SkillSplitSuggestion struct {
	Label           string   `json:"label"`
	ConversationIDs []string `json:"conversation_ids"`
	FocusEntityIDs  []string `json:"focus_entity_ids"`
}

// SkillRun is a distillation, scan, edit or extraction run.
type SkillRun struct {
	ID string `json:"id"`
	// Status is queued, snapshot_pinned, extracting, synthesizing, validating
	// or packaging while the run works; then succeeded or failed, or done for
	// a scan.
	Status string `json:"status"`
	// Progress is the percent done, from 0 to 100.
	Progress int `json:"progress"`
	// Error is why the run failed; empty when it succeeded.
	Error string `json:"error,omitempty"`
	// SkillID is empty for a new skill until the run succeeds.
	SkillID        string   `json:"skill_id,omitempty"`
	SkillVersionID string   `json:"skill_version_id,omitempty"`
	GroundingScore *float64 `json:"grounding_score,omitempty"`
	CoverageScore  *float64 `json:"coverage_score,omitempty"`
	// FailCode is the quality gate that failed the run, such as
	// multi_procedure; empty otherwise.
	FailCode string `json:"fail_code"`
	// SuggestSplit holds the candidates of a scan, or the procedures that a
	// multi_procedure run found.
	SuggestSplit     []SkillSplitSuggestion `json:"suggest_split,omitempty"`
	SuggestSplitJSON string                 `json:"suggest_split_json,omitempty"`
	// ScopeJSON is the run's scope as JSON text; empty for an edit,
	// extraction or repair run.
	ScopeJSON   string `json:"scope_json,omitempty"`
	CreatedAt   string `json:"created_at"`
	CompletedAt string `json:"completed_at,omitempty"`
	// Kind is distill or scan.
	Kind    string `json:"kind"`
	BatchID string `json:"batch_id,omitempty"`
}

// SkillSummary is a skill with a summary of its latest version.
type SkillSummary struct {
	ID          string `json:"id"`
	Name        string `json:"name"`
	Description string `json:"description"`
	// Status is draft, in_review or published.
	Status          string `json:"status"`
	LatestVersionID string `json:"latest_version_id"`
	UpdatedAt       string `json:"updated_at"`
	// LatestVersion, GroundingScore and ReviewStatus are empty when the
	// latest version is missing.
	LatestVersion  string   `json:"latest_version,omitempty"`
	GroundingScore *float64 `json:"grounding_score,omitempty"`
	ReviewStatus   string   `json:"review_status,omitempty"`
	Attested       bool     `json:"attested"`
	// DriftStatus is current, drifted, or unknown until the drift check has
	// run.
	DriftStatus string `json:"drift_status"`
	// DriftStaleClaims and DriftCheckedAt are what the last drift check
	// found; empty before the first.
	DriftStaleClaims *int   `json:"drift_stale_claims,omitempty"`
	DriftCheckedAt   string `json:"drift_checked_at,omitempty"`
}

// SkillQualityFinding is a finding of the skill-quality lint.
type SkillQualityFinding struct {
	Severity string `json:"severity"`
	Code     string `json:"code"`
	Message  string `json:"message"`
}

// Skill is a skill and its served version: the published one, else the
// latest. The served version's fields are empty when that version is
// missing.
type Skill struct {
	ID              string `json:"id"`
	Name            string `json:"name"`
	Description     string `json:"description"`
	Status          string `json:"status"`
	LatestVersionID string `json:"latest_version_id"`
	// PublishedVersionID is empty until the skill is published.
	PublishedVersionID string `json:"published_version_id,omitempty"`
	ServedVersionID    string `json:"served_version_id,omitempty"`
	// SkillMd is the served version's SKILL.md.
	SkillMd         string               `json:"skill_md,omitempty"`
	ProcedureFormat SkillProcedureFormat `json:"procedure_format"`
	// RequestedProcedureFormat is graph, prose or auto; empty when the
	// version does not record it.
	RequestedProcedureFormat string `json:"requested_procedure_format"`
	// ProcedureDegradeReason is why a requested graph became prose; empty
	// otherwise.
	ProcedureDegradeReason  string                `json:"procedure_degrade_reason"`
	CoherenceScore          *float64              `json:"coherence_score,omitempty"`
	CoherenceCommunities    int                   `json:"coherence_communities"`
	CoherenceClusterConvIDs []string              `json:"coherence_cluster_conv_ids"`
	Attested                bool                  `json:"attested"`
	LeadingWord             string                `json:"leading_word,omitempty"`
	QualityReport           []SkillQualityFinding `json:"quality_report,omitempty"`
	DriftStatus             string                `json:"drift_status"`
	DriftStaleClaims        *int                  `json:"drift_stale_claims,omitempty"`
	DriftCheckedAt          string                `json:"drift_checked_at,omitempty"`
	CreatedAt               string                `json:"created_at"`
	UpdatedAt               string                `json:"updated_at"`
}

// SkillVersion is a version of a skill.
type SkillVersion struct {
	ID             string  `json:"id"`
	Version        string  `json:"version"`
	GroundingScore float64 `json:"grounding_score"`
	CoverageScore  float64 `json:"coverage_score"`
	// ReviewStatus is pending, approved or rejected.
	ReviewStatus string `json:"review_status"`
	// ReviewFeedback is empty until the version is reviewed.
	ReviewFeedback string `json:"review_feedback,omitempty"`
	SpecLintStatus string `json:"spec_lint_status"`
	PIIScanStatus  string `json:"pii_scan_status"`
	// PIIFindings is the number of PII matches redacted from the version.
	PIIFindings int    `json:"pii_findings"`
	Digest      string `json:"digest"`
	Attested    bool   `json:"attested"`
	DistilledAt string `json:"distilled_at"`
	// PublishedAt is empty until the version is published.
	PublishedAt string `json:"published_at,omitempty"`
}

// SkillGroundingRef is a node that a skill step is grounded in; Kind is its
// label.
type SkillGroundingRef struct {
	ID   string `json:"id"`
	Kind string `json:"kind"`
}

// SkillStep is a step of a skill's procedure.
type SkillStep struct {
	ID          string `json:"id"`
	Name        string `json:"name"`
	Description string `json:"description"`
	// Kind is script, description, or call, which runs another skill.
	Kind string `json:"kind"`
	// Tool and ExpectStatus are empty but for a script step.
	Tool                string   `json:"tool"`
	Inputs              []string `json:"inputs"`
	Outputs             []string `json:"outputs"`
	ExpectStatus        string   `json:"expect_status"`
	CompletionCriterion string   `json:"completion_criterion"`
	Position            int      `json:"position"`
	DependsOn           []string `json:"depends_on"`
	BranchType          string   `json:"branch_type"`
	// Condition is the guard of a one_of or retry branch; empty otherwise.
	Condition string              `json:"condition"`
	Grounded  []SkillGroundingRef `json:"grounded"`
}

// SkillDetail is a skill, every version of it (the newest first), and its
// served version's steps, in order.
type SkillDetail struct {
	Skill    Skill          `json:"skill"`
	Versions []SkillVersion `json:"versions"`
	Steps    []SkillStep    `json:"steps"`
}

// ReviewSkillResult is the answer to Review.
type ReviewSkillResult struct {
	// ReviewStatus is approved or rejected.
	ReviewStatus string `json:"review_status"`
	SkillID      string `json:"skill_id"`
}

// PublishSkillResult is the answer to Publish.
type PublishSkillResult struct {
	Status  string `json:"status"`
	SkillID string `json:"skill_id"`
	// Attested is false when NAMS has no attestation key, or signing failed.
	Attested bool `json:"attested"`
}

// DeleteSkillResult is the answer to Delete.
type DeleteSkillResult struct {
	Status  string `json:"status"`
	SkillID string `json:"skill_id"`
}

// PublishedSkill is a published skill of the discovery manifest, as its
// served version.
type PublishedSkill struct {
	Name            string               `json:"name"`
	Type            string               `json:"type"`
	Description     string               `json:"description"`
	Version         string               `json:"version"`
	Digest          string               `json:"digest"`
	ProcedureFormat SkillProcedureFormat `json:"procedure_format"`
	Attested        bool                 `json:"attested"`
	DownloadURL     string               `json:"download_url"`
	ExplainURL      string               `json:"explain_url"`
}

// PublishedSkills is the workspace's published skills as an agentskills.io
// discovery manifest.
type PublishedSkills struct {
	// Schema is the manifest's $schema.
	Schema      string           `json:"schema"`
	WorkspaceID string           `json:"workspace_id"`
	Skills      []PublishedSkill `json:"skills"`
}

// SkillVerification is a version's attestation check. A verified one has
// VersionID, Digest and WorkspaceID; one that is not has Reason.
type SkillVerification struct {
	Verified    bool   `json:"verified"`
	Reason      string `json:"reason,omitempty"`
	VersionID   string `json:"version_id,omitempty"`
	Digest      string `json:"digest,omitempty"`
	WorkspaceID string `json:"workspace_id,omitempty"`
}

// SkillProvenanceSource is a node that grounds a claim or a step, with its
// text, PII redacted.
type SkillProvenanceSource struct {
	ID      string `json:"id"`
	Kind    string `json:"kind"`
	Summary string `json:"summary"`
}

// SkillClaimProvenance is a claim of a version and the memory that grounds
// it.
type SkillClaimProvenance struct {
	ClaimID string `json:"claim_id"`
	// Component is procedure, domain_model, exemplar, success_criteria or
	// anti_pattern.
	Component  string                  `json:"component"`
	Text       string                  `json:"text"`
	GroundedIn []SkillProvenanceSource `json:"grounded_in"`
}

// SkillStepProvenance is a procedure step of a version and what grounds it.
type SkillStepProvenance struct {
	StepID              string                  `json:"step_id"`
	Name                string                  `json:"name"`
	Kind                string                  `json:"kind"`
	Tool                string                  `json:"tool"`
	CompletionCriterion string                  `json:"completion_criterion"`
	GroundedIn          []SkillProvenanceSource `json:"grounded_in"`
}

// SkillProvenance is the provenance of each claim and step of a version.
type SkillProvenance struct {
	SkillID string                 `json:"skill_id"`
	Claims  []SkillClaimProvenance `json:"claims"`
	Steps   []SkillStepProvenance  `json:"steps"`
}

// SkillStaleEntry is a claim (ClaimID) or a step (StepID) whose sources were
// deleted (MissingSources) or merged into another node (ChangedSources).
type SkillStaleEntry struct {
	ClaimID        string   `json:"claim_id,omitempty"`
	StepID         string   `json:"step_id,omitempty"`
	MissingSources []string `json:"missing_sources,omitempty"`
	ChangedSources []string `json:"changed_sources,omitempty"`
}

// SkillContradiction is a script step whose grounded tool calls no longer
// end in the status that it expects.
type SkillContradiction struct {
	StepID       string `json:"step_id"`
	ExpectStatus string `json:"expect_status"`
	LiveStatus   string `json:"live_status"`
}

// SkillDriftReport is a version's provenance checked against the memory now.
type SkillDriftReport struct {
	SkillVersionID string `json:"skill_version_id"`
	// Status is current or drifted.
	Status      string            `json:"status"`
	TotalClaims int               `json:"total_claims"`
	StaleClaims []SkillStaleEntry `json:"stale_claims,omitempty"`
	// TotalSteps is 0 for a prose skill.
	TotalSteps        int                  `json:"total_steps"`
	StaleSteps        []SkillStaleEntry    `json:"stale_steps,omitempty"`
	ContradictedSteps []SkillContradiction `json:"contradicted_steps,omitempty"`
}

// SkillRef names a skill.
type SkillRef struct {
	SkillID   string `json:"skill_id"`
	SkillName string `json:"skill_name"`
}

// SkillUngroundedStep is a step that lost its grounding.
type SkillUngroundedStep struct {
	SkillID   string `json:"skill_id"`
	SkillName string `json:"skill_name"`
	StepID    string `json:"step_id"`
	StepName  string `json:"step_name"`
}

// SkillDriftedRef is a skill that the last drift check found drifted, with
// the stale claims and steps that it found.
type SkillDriftedRef struct {
	SkillID     string `json:"skill_id"`
	SkillName   string `json:"skill_name"`
	StaleClaims int    `json:"stale_claims"`
}

// SkillSourceRef is a source node of a skill's grounding; SourceLabel is its
// label.
type SkillSourceRef struct {
	SourceID    string `json:"source_id"`
	SourceLabel string `json:"source_label"`
}

// SkillOverlapGroup is skills whose steps are grounded in the same sources.
type SkillOverlapGroup struct {
	SkillIDs          []string `json:"skill_ids"`
	SkillNames        []string `json:"skill_names"`
	SharedSourceCount int      `json:"shared_source_count"`
	// SampleSources holds up to five of the shared sources.
	SampleSources []SkillSourceRef `json:"sample_sources"`
	// OverlapRatio is SharedSourceCount over the source count of the group's
	// smallest skill.
	OverlapRatio float64 `json:"overlap_ratio"`
}

// SkillGovernance is an audit of the latest version of each skill of the
// workspace.
type SkillGovernance struct {
	UngroundedSteps []SkillUngroundedStep `json:"ungrounded_steps"`
	// MissingValidation holds the published skills with no success_criteria
	// component.
	MissingValidation []SkillRef `json:"missing_validation"`
	// ReuseCandidates have an OverlapRatio below 0.8, and DuplicateSkills one
	// of 0.8 or more, the highest first.
	ReuseCandidates []SkillOverlapGroup `json:"reuse_candidates"`
	DuplicateSkills []SkillOverlapGroup `json:"duplicate_skills"`
	Drifted         []SkillDriftedRef   `json:"drifted"`
}

// SkillEditOpKind is the change that a SkillEditOp makes.
type SkillEditOpKind string

// The edit ops.
const (
	SkillEditReorder   SkillEditOpKind = "reorder"
	SkillEditRetype    SkillEditOpKind = "retype"
	SkillEditCriterion SkillEditOpKind = "edit_criterion"
	SkillEditRemove    SkillEditOpKind = "remove"
)

// SkillEditOp is one change of an edit, applied in order: SkillEditReorder
// needs Position, SkillEditRetype needs Kind (script or description), and
// SkillEditCriterion needs Criterion.
type SkillEditOp struct {
	Op        SkillEditOpKind
	StepID    string
	Position  *int
	Kind      string
	Criterion string
}

// SkillEditStep is a step of a version with an edit applied.
type SkillEditStep struct {
	ID   string `json:"id"`
	Kind string `json:"kind"`
	// Position is the step's place in the procedure.
	Position int `json:"position"`
	// DependsOn is nil when the step runs after no other.
	DependsOn           []string `json:"depends_on,omitempty"`
	BranchType          string   `json:"branch_type"`
	CompletionCriterion string   `json:"completion_criterion"`
}

// SkillEditPreview is the answer to PreviewEdit.
type SkillEditPreview struct {
	Valid bool `json:"valid"`
	// Errors is what makes the edited procedure invalid; nil when it is
	// valid.
	Errors []string        `json:"errors,omitempty"`
	Steps  []SkillEditStep `json:"steps"`
}

// SkillScopeType is what a distillation reads from the workspace's memory.
type SkillScopeType string

// The scope types.
const (
	SkillScopeWorkspace     SkillScopeType = "workspace"
	SkillScopeConversations SkillScopeType = "conversations"
	SkillScopeTraces        SkillScopeType = "traces"
	SkillScopeEntity        SkillScopeType = "entity"
	SkillScopeOntologyClass SkillScopeType = "ontology_class"
	SkillScopeTime          SkillScopeType = "time"
)

// SkillScope is the slice of memory that Generate distills. Each type but
// SkillScopeWorkspace needs its field: ConversationIDs, TraceIDs (reasoning
// traces, their steps and the messages they brought), EntityID,
// OntologyClass, or From and To.
type SkillScope struct {
	Type SkillScopeType
	// UserID reads only this user's memory; it composes with any type.
	UserID          string
	ConversationIDs []string
	TraceIDs        []string
	EntityID        string
	OntologyClass   string
	// From and To are ISO 8601 times.
	From string
	To   string
	// FocusEntityIDs narrows a re-distill to one community of steps.
	FocusEntityIDs []string
}

// SkillProcedureFormat is the form of a skill's procedure.
type SkillProcedureFormat string

// The procedure formats.
const (
	SkillProcedureGraph SkillProcedureFormat = "graph"
	SkillProcedureProse SkillProcedureFormat = "prose"
)

// SkillReviewDecision approves or rejects a skill's latest version.
type SkillReviewDecision string

// The review decisions.
const (
	SkillReviewApprove SkillReviewDecision = "approve"
	SkillReviewReject  SkillReviewDecision = "reject"
)

// GetCapabilities reports the skill features that this NAMS enables
// (distillation, composition, autosuggest, attestationConfigured) and the
// publish thresholds (groundingThreshold, coverageThreshold). A call to a
// feature that is off fails with HTTP 501.
func (s *SkillsClient) GetCapabilities(ctx context.Context) (*SkillCapabilities, error) {
	return call[SkillCapabilities](ctx, s.transport, "get_skill_capabilities", map[string]any{})
}

// GenerateSkillOption configures Generate.
type GenerateSkillOption func(*generateSkillParams)

type generateSkillParams struct {
	nameHint        string
	skillID         string
	procedureFormat SkillProcedureFormat
}

// WithSkillNameHint suggests a name for the skill.
func WithSkillNameHint(name string) GenerateSkillOption {
	return func(p *generateSkillParams) { p.nameHint = name }
}

// WithSkillID distills a new version of the skill skillID instead of a new
// skill.
func WithSkillID(skillID string) GenerateSkillOption {
	return func(p *generateSkillParams) { p.skillID = skillID }
}

// WithProcedureFormat overrides the procedure format of the run.
func WithProcedureFormat(format SkillProcedureFormat) GenerateSkillOption {
	return func(p *generateSkillParams) { p.procedureFormat = format }
}

// Generate starts distilling a skill from scope. NAMS answers at once with
// the runId to follow with GetRun. The same scope and skill sent again within
// two minutes, while that run is in flight, return that run with
// deduplicated.
func (s *SkillsClient) Generate(ctx context.Context, scope SkillScope, opts ...GenerateSkillOption) (*GenerateSkillResult, error) {
	var o generateSkillParams
	for _, opt := range opts {
		opt(&o)
	}
	params := map[string]any{"scope": scopeParams(scope)}
	if o.nameHint != "" {
		params["name_hint"] = o.nameHint
	}
	if o.skillID != "" {
		params["skill_id"] = o.skillID
	}
	if o.procedureFormat != "" {
		params["procedure_format"] = o.procedureFormat
	}
	return call[GenerateSkillResult](ctx, s.transport, "generate_skill", params)
}

func scopeParams(scope SkillScope) map[string]any {
	p := map[string]any{"type": scope.Type}
	set := func(name, value string) {
		if value != "" {
			p[name] = value
		}
	}
	list := func(name string, values []string) {
		if len(values) > 0 {
			p[name] = values
		}
	}
	set("user_id", scope.UserID)
	list("conversation_ids", scope.ConversationIDs)
	list("trace_ids", scope.TraceIDs)
	set("entity_id", scope.EntityID)
	set("ontology_class", scope.OntologyClass)
	set("from", scope.From)
	set("to", scope.To)
	list("focus_entity_ids", scope.FocusEntityIDs)
	return p
}

// GetRun reads a distillation run: its status (queued, then the stage it is
// in, then succeeded or failed), its progress, and once it succeeds its
// scores and the skillId and skillVersionId it made.
func (s *SkillsClient) GetRun(ctx context.Context, runID string) (*SkillRun, error) {
	return call[SkillRun](ctx, s.transport, "get_skill_run", map[string]any{"run_id": runID})
}

// List lists the workspace's skills, each with a summary of its latest
// version, the most recently updated first.
func (s *SkillsClient) List(ctx context.Context) ([]SkillSummary, error) {
	var result []SkillSummary
	if err := s.transport.Call(ctx, "list_skills", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// Get reads a skill (skill, with the SKILL.md of its served version), its
// versions, and the steps of its served version.
func (s *SkillsClient) Get(ctx context.Context, skillID string) (*SkillDetail, error) {
	return call[SkillDetail](ctx, s.transport, "get_skill", map[string]any{"skill_id": skillID})
}

// ReviewSkillOption configures Review.
type ReviewSkillOption func(*reviewSkillParams)

type reviewSkillParams struct{ feedback string }

// WithReviewFeedback keeps feedback with the reviewed version.
func WithReviewFeedback(feedback string) ReviewSkillOption {
	return func(p *reviewSkillParams) { p.feedback = feedback }
}

// Review approves or rejects the latest version of a skill, which must be
// pending review: a second decision fails with HTTP 409. An approved version
// can be published; a rejected skill returns to draft.
func (s *SkillsClient) Review(ctx context.Context, skillID string, decision SkillReviewDecision, opts ...ReviewSkillOption) (*ReviewSkillResult, error) {
	var o reviewSkillParams
	for _, opt := range opts {
		opt(&o)
	}
	params := map[string]any{"skill_id": skillID, "decision": decision}
	if o.feedback != "" {
		params["feedback"] = o.feedback
	}
	return call[ReviewSkillResult](ctx, s.transport, "review_skill", params)
}

// Publish publishes the latest version of a skill, which must be approved,
// as must every skill that it calls (HTTP 409 otherwise). NAMS signs it when
// it has an attestation key.
func (s *SkillsClient) Publish(ctx context.Context, skillID string) (*PublishSkillResult, error) {
	return call[PublishSkillResult](ctx, s.transport, "publish_skill", map[string]any{"skill_id": skillID})
}

// Delete deletes a skill with all its versions; the memory it came from
// stays. NAMS refuses with HTTP 409 while another skill calls it or a run
// for it is in flight.
func (s *SkillsClient) Delete(ctx context.Context, skillID string) (*DeleteSkillResult, error) {
	return call[DeleteSkillResult](ctx, s.transport, "delete_skill", map[string]any{"skill_id": skillID})
}

// ListPublished lists the workspace's published skills as an agentskills.io
// discovery list: each with its served version, digest, whether it is
// attested, and its download path.
func (s *SkillsClient) ListPublished(ctx context.Context) (*PublishedSkills, error) {
	return call[PublishedSkills](ctx, s.transport, "list_published_skills", map[string]any{})
}

// SkillVersionOption picks the version that a call reads. Without one, NAMS
// reads the served version: the published one, else the latest.
type SkillVersionOption func(*skillVersionParams)

type skillVersionParams struct{ version string }

// WithSkillVersion reads the version versionID of the skill.
func WithSkillVersion(versionID string) SkillVersionOption {
	return func(p *skillVersionParams) { p.version = versionID }
}

func versionParams(skillID string, opts []SkillVersionOption) map[string]any {
	var o skillVersionParams
	for _, opt := range opts {
		opt(&o)
	}
	params := map[string]any{"skill_id": skillID}
	if o.version != "" {
		params["version"] = o.version
	}
	return params
}

// Download returns the skill's package as zip bytes: SKILL.md,
// references/*.md and provenance.json, and attestation.jws when the version
// was signed.
func (s *SkillsClient) Download(ctx context.Context, skillID string, opts ...SkillVersionOption) ([]byte, error) {
	var zip []byte
	if err := s.transport.Call(ctx, "download_skill", versionParams(skillID, opts), &zip); err != nil {
		return nil, err
	}
	return zip, nil
}

// Verify reports whether a version's attestation verifies and binds its
// current digest: verified, and a reason when it does not.
func (s *SkillsClient) Verify(ctx context.Context, skillID string, opts ...SkillVersionOption) (*SkillVerification, error) {
	return call[SkillVerification](ctx, s.transport, "verify_skill", versionParams(skillID, opts))
}

// ExplainProvenance lists each claim and step of a version with the
// decisions, entities and messages that ground it.
func (s *SkillsClient) ExplainProvenance(ctx context.Context, skillID string, opts ...SkillVersionOption) (*SkillProvenance, error) {
	return call[SkillProvenance](ctx, s.transport, "explain_skill_provenance", versionParams(skillID, opts))
}

// GetDrift checks a version's provenance against the memory now: the claims
// and steps whose sources were deleted or merged, a sign to distill it again.
func (s *SkillsClient) GetDrift(ctx context.Context, skillID string, opts ...SkillVersionOption) (*SkillDriftReport, error) {
	return call[SkillDriftReport](ctx, s.transport, "get_skill_drift", versionParams(skillID, opts))
}

// GetGovernance audits the workspace's skills: ungrounded steps, published
// skills with no validation, skills that share sources (reuseCandidates) or
// nearly all of them (duplicateSkills), and the drifted ones.
func (s *SkillsClient) GetGovernance(ctx context.Context) (*SkillGovernance, error) {
	return call[SkillGovernance](ctx, s.transport, "get_skill_governance", map[string]any{})
}

// PreviewEdit checks an edit of a skill's procedure against its graph, and
// returns the steps with the edit applied, without changing the skill.
// WithSkillVersion edits that version instead of the served one.
func (s *SkillsClient) PreviewEdit(ctx context.Context, skillID string, ops []SkillEditOp, opts ...SkillVersionOption) (*SkillEditPreview, error) {
	return call[SkillEditPreview](ctx, s.transport, "preview_skill_edit", editParams(skillID, ops, opts))
}

// CommitEdit checks an edit again and queues a run that applies it as a new
// version for review; the published version serves until that one is
// published. NAMS refuses an empty or invalid edit with HTTP 400.
func (s *SkillsClient) CommitEdit(ctx context.Context, skillID string, ops []SkillEditOp, opts ...SkillVersionOption) (*SkillRunStarted, error) {
	return call[SkillRunStarted](ctx, s.transport, "commit_skill_edit", editParams(skillID, ops, opts))
}

func editParams(skillID string, ops []SkillEditOp, opts []SkillVersionOption) map[string]any {
	params := versionParams(skillID, opts)
	items := make([]any, 0, len(ops))
	for _, op := range ops {
		item := map[string]any{"op": op.Op, "step_id": op.StepID}
		if op.Position != nil {
			item["position"] = *op.Position
		}
		if op.Kind != "" {
			item["kind"] = op.Kind
		}
		if op.Criterion != "" {
			item["criterion"] = op.Criterion
		}
		items = append(items, item)
	}
	params["ops"] = items
	return params
}

// ExtractSubprocedureOption configures ExtractSubprocedure.
type ExtractSubprocedureOption func(*extractParams)

type extractParams struct{ name string }

// WithSubprocedureName names the new sub-procedure skill.
func WithSubprocedureName(name string) ExtractSubprocedureOption {
	return func(p *extractParams) { p.name = name }
}

// ExtractSubprocedure queues a run that lifts steps of the served version,
// none of them a call step, into a new sub-procedure skill, which the parent
// then calls. NAMS answers HTTP 501 when composition is off.
func (s *SkillsClient) ExtractSubprocedure(ctx context.Context, skillID string, stepIDs []string, opts ...ExtractSubprocedureOption) (*ExtractSubprocedureResult, error) {
	var o extractParams
	for _, opt := range opts {
		opt(&o)
	}
	params := map[string]any{"skill_id": skillID, "step_ids": stepIDs}
	if o.name != "" {
		params["name"] = o.name
	}
	return call[ExtractSubprocedureResult](ctx, s.transport, "extract_skill_subprocedure", params)
}

func call[T any](ctx context.Context, transport Transport, method string, params map[string]any) (*T, error) {
	var result T
	if err := transport.Call(ctx, method, params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}
