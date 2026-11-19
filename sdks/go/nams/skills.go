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

// SkillsResponse is a Skills response as NAMS sends it. The pinned spec
// declares each one as an open object with no fields, so the SDK reads none
// of them.
type SkillsResponse map[string]any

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
func (s *SkillsClient) GetCapabilities(ctx context.Context) (SkillsResponse, error) {
	return s.call(ctx, "get_skill_capabilities", map[string]any{})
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
func (s *SkillsClient) Generate(ctx context.Context, scope SkillScope, opts ...GenerateSkillOption) (SkillsResponse, error) {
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
	return s.call(ctx, "generate_skill", params)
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
func (s *SkillsClient) GetRun(ctx context.Context, runID string) (SkillsResponse, error) {
	return s.call(ctx, "get_skill_run", map[string]any{"run_id": runID})
}

// List lists the workspace's skills, each with a summary of its latest
// version, under skills.
func (s *SkillsClient) List(ctx context.Context) (SkillsResponse, error) {
	return s.call(ctx, "list_skills", map[string]any{})
}

// Get reads a skill (skill, with the SKILL.md of its served version), its
// versions, and the steps of its served version.
func (s *SkillsClient) Get(ctx context.Context, skillID string) (SkillsResponse, error) {
	return s.call(ctx, "get_skill", map[string]any{"skill_id": skillID})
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
func (s *SkillsClient) Review(ctx context.Context, skillID string, decision SkillReviewDecision, opts ...ReviewSkillOption) (SkillsResponse, error) {
	var o reviewSkillParams
	for _, opt := range opts {
		opt(&o)
	}
	params := map[string]any{"skill_id": skillID, "decision": decision}
	if o.feedback != "" {
		params["feedback"] = o.feedback
	}
	return s.call(ctx, "review_skill", params)
}

// Publish publishes the latest version of a skill, which must be approved,
// as must every skill that it calls (HTTP 409 otherwise). NAMS signs it when
// it has an attestation key.
func (s *SkillsClient) Publish(ctx context.Context, skillID string) (SkillsResponse, error) {
	return s.call(ctx, "publish_skill", map[string]any{"skill_id": skillID})
}

// Delete deletes a skill with all its versions; the memory it came from
// stays. NAMS refuses with HTTP 409 while another skill calls it or a run
// for it is in flight.
func (s *SkillsClient) Delete(ctx context.Context, skillID string) (SkillsResponse, error) {
	return s.call(ctx, "delete_skill", map[string]any{"skill_id": skillID})
}

// ListPublished lists the workspace's published skills as an agentskills.io
// discovery list: each with its served version, digest, whether it is
// attested, and its download path.
func (s *SkillsClient) ListPublished(ctx context.Context) (SkillsResponse, error) {
	return s.call(ctx, "list_published_skills", map[string]any{})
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
func (s *SkillsClient) Verify(ctx context.Context, skillID string, opts ...SkillVersionOption) (SkillsResponse, error) {
	return s.call(ctx, "verify_skill", versionParams(skillID, opts))
}

// ExplainProvenance lists each claim and step of a version with the
// decisions, entities and messages that ground it.
func (s *SkillsClient) ExplainProvenance(ctx context.Context, skillID string, opts ...SkillVersionOption) (SkillsResponse, error) {
	return s.call(ctx, "explain_skill_provenance", versionParams(skillID, opts))
}

// GetDrift checks a version's provenance against the memory now: the claims
// and steps whose sources were deleted or merged, a sign to distill it again.
func (s *SkillsClient) GetDrift(ctx context.Context, skillID string, opts ...SkillVersionOption) (SkillsResponse, error) {
	return s.call(ctx, "get_skill_drift", versionParams(skillID, opts))
}

// GetGovernance audits the workspace's skills: ungrounded steps, published
// skills with no validation, skills that share sources (reuseCandidates) or
// nearly all of them (duplicateSkills), and the drifted ones.
func (s *SkillsClient) GetGovernance(ctx context.Context) (SkillsResponse, error) {
	return s.call(ctx, "get_skill_governance", map[string]any{})
}

func (s *SkillsClient) call(ctx context.Context, method string, params map[string]any) (SkillsResponse, error) {
	var result SkillsResponse
	if err := s.transport.Call(ctx, method, params, &result); err != nil {
		return nil, err
	}
	return result, nil
}
