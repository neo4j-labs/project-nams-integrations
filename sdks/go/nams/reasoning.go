package nams

import (
	"context"
	"encoding/json"
	"fmt"
	"math"
)

// ReasoningMemory provides trace, step, and tool call operations.
type ReasoningMemory struct {
	transport Transport
}

// StartTrace begins a new reasoning trace for a task.
func (r *ReasoningMemory) StartTrace(ctx context.Context, sessionID, task string, opts ...StartTraceOption) (*ReasoningTrace, error) {
	p := startTraceParams{}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"session_id": sessionID,
		"task":       task,
	}
	if p.metadata != nil {
		params["metadata"] = p.metadata
	}
	if p.triggeredByMessageID != "" {
		params["triggered_by_message_id"] = p.triggeredByMessageID
	}
	var result ReasoningTrace
	if err := r.transport.Call(ctx, "start_trace", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// StartTraceOption sets an optional field of StartTrace.
type StartTraceOption func(*startTraceParams)

type startTraceParams struct {
	metadata             Metadata
	triggeredByMessageID string
}

// WithTraceMetadata sets the trace's metadata. REST only: the bridge
// transport fails with a *NotSupportedError before any request.
func WithTraceMetadata(m Metadata) StartTraceOption {
	return func(p *startTraceParams) { p.metadata = m }
}

// WithTriggeredByMessageID links the trace to the message that started it.
// REST only: the bridge transport fails with a *NotSupportedError before any
// request.
func WithTriggeredByMessageID(id string) StartTraceOption {
	return func(p *startTraceParams) { p.triggeredByMessageID = id }
}

// AddStep adds the next reasoning step to a trace. On REST, NAMS requires a
// thought and an action: a step without WithThought or WithAction, or with
// either empty, fails with a *ValidationError before any request.
func (r *ReasoningMemory) AddStep(ctx context.Context, traceID string, opts ...AddStepOption) (*ReasoningStep, error) {
	p := addStepParams{}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"trace_id": traceID,
	}
	if p.thought != "" {
		params["thought"] = p.thought
	}
	if p.action != "" {
		params["action"] = p.action
	}
	if p.observation != "" {
		params["observation"] = p.observation
	}
	var result ReasoningStep
	if err := r.transport.Call(ctx, "add_step", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// AddStepOption sets an optional field of AddStep.
type AddStepOption func(*addStepParams)

type addStepParams struct {
	thought     string
	action      string
	observation string
}

// WithThought sets the reasoning step thought.
func WithThought(t string) AddStepOption {
	return func(p *addStepParams) { p.thought = t }
}

// WithAction sets the reasoning step action.
func WithAction(a string) AddStepOption {
	return func(p *addStepParams) { p.action = a }
}

// WithObservation sets the reasoning step observation.
func WithObservation(o string) AddStepOption {
	return func(p *addStepParams) { p.observation = o }
}

// RecordToolCall records a tool call within a reasoning step. The REST
// transport sends arguments as their JSON text, in input.
func (r *ReasoningMemory) RecordToolCall(ctx context.Context, stepID, toolName string, arguments map[string]any, opts ...RecordToolCallOption) (*ToolCall, error) {
	p := recordToolCallParams{status: StatusSuccess}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"step_id":   stepID,
		"tool_name": toolName,
		"arguments": arguments,
		"status":    string(p.status),
	}
	if p.result != nil {
		params["result"] = p.result
	}
	if p.durationMs != nil {
		params["duration_ms"] = *p.durationMs
	}
	if p.errMsg != "" {
		params["error"] = p.errMsg
	}
	if p.messageID != "" {
		params["message_id"] = p.messageID
	}
	if p.touchedEntityIDs != nil {
		params["touched_entity_ids"] = p.touchedEntityIDs
	}
	var result ToolCall
	if err := r.transport.Call(ctx, "record_tool_call", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// RecordToolCallOption sets an optional field of RecordToolCall.
type RecordToolCallOption func(*recordToolCallParams)

type recordToolCallParams struct {
	result           any
	status           ToolCallStatus
	durationMs       *int
	errMsg           string
	messageID        string
	touchedEntityIDs []string
}

// WithResult sets the tool call result. The REST transport sends it in output:
// a string as it is, and any other value as its JSON text.
func WithResult(r any) RecordToolCallOption {
	return func(p *recordToolCallParams) { p.result = r }
}

// WithStatus sets the tool call status.
func WithStatus(s ToolCallStatus) RecordToolCallOption {
	return func(p *recordToolCallParams) { p.status = s }
}

// WithDurationMs sets the tool call duration.
func WithDurationMs(ms int) RecordToolCallOption {
	return func(p *recordToolCallParams) { p.durationMs = &ms }
}

// WithError sets the tool call error message.
func WithError(e string) RecordToolCallOption {
	return func(p *recordToolCallParams) { p.errMsg = e }
}

// WithMessageID links the tool call to the message that triggered it. REST
// only: the bridge transport fails with a *NotSupportedError before any
// request.
func WithMessageID(id string) RecordToolCallOption {
	return func(p *recordToolCallParams) { p.messageID = id }
}

// WithTouchedEntityIDs records the entities the tool call touched, from its
// step; NAMS skips an id that names no entity. REST only: the bridge
// transport fails with a *NotSupportedError before any request.
func WithTouchedEntityIDs(ids ...string) RecordToolCallOption {
	return func(p *recordToolCallParams) { p.touchedEntityIDs = ids }
}

// CompleteTrace completes a reasoning trace with outcome.
func (r *ReasoningMemory) CompleteTrace(ctx context.Context, traceID string, opts ...CompleteTraceOption) (*ReasoningTrace, error) {
	p := completeTraceParams{}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"trace_id": traceID,
	}
	if p.outcome != "" {
		params["outcome"] = p.outcome
	}
	if p.success != nil {
		params["success"] = *p.success
	}
	if p.errorKind != "" {
		params["error_kind"] = p.errorKind
	}
	if p.metrics != nil {
		if err := requireFiniteMetrics("CompleteTrace", p.metrics); err != nil {
			return nil, err
		}
		params["metrics"] = p.metrics
	}
	if p.relatedEntityIDs != nil {
		params["related_entity_ids"] = p.relatedEntityIDs
	}
	var result ReasoningTrace
	if err := r.transport.Call(ctx, "complete_trace", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// CompleteTraceOption sets an optional field of CompleteTrace.
type CompleteTraceOption func(*completeTraceParams)

type completeTraceParams struct {
	outcome          string
	success          *bool
	errorKind        string
	metrics          map[string]float64
	relatedEntityIDs []string
}

// WithOutcome sets the trace outcome.
func WithOutcome(o string) CompleteTraceOption {
	return func(p *completeTraceParams) { p.outcome = o }
}

// WithSuccess sets whether the trace succeeded.
func WithSuccess(s bool) CompleteTraceOption {
	return func(p *completeTraceParams) { p.success = &s }
}

// WithErrorKind sets the trace's error category, such as timeout or
// no_results. REST only: the bridge transport fails with a *NotSupportedError
// before any request.
func WithErrorKind(kind string) CompleteTraceOption {
	return func(p *completeTraceParams) { p.errorKind = kind }
}

// WithMetrics sets the trace's metrics, by the caller's names. A NaN or an
// infinity fails with a *ValidationError before any request. REST only: the
// bridge transport fails with a *NotSupportedError before any request.
func WithMetrics(m map[string]float64) CompleteTraceOption {
	return func(p *completeTraceParams) { p.metrics = m }
}

// WithRelatedEntityIDs records the entities the run touched, from the trace's
// last step. REST only: the bridge transport fails with a *NotSupportedError
// before any request.
func WithRelatedEntityIDs(ids ...string) CompleteTraceOption {
	return func(p *completeTraceParams) { p.relatedEntityIDs = ids }
}

// requireFiniteMetrics refuses a metric that JSON cannot carry.
func requireFiniteMetrics(method string, metrics map[string]float64) error {
	for key, value := range metrics {
		if math.IsNaN(value) || math.IsInf(value, 0) {
			return &ValidationError{MemoryError{Message: fmt.Sprintf("%s: metric %q must be a finite number", method, key)}}
		}
	}
	return nil
}

// GetTraceWithSteps retrieves a full trace including steps and tool calls.
func (r *ReasoningMemory) GetTraceWithSteps(ctx context.Context, traceID string) (*ReasoningTrace, error) {
	var result *ReasoningTrace
	if err := r.transport.Call(ctx, "get_trace_with_steps", map[string]any{
		"trace_id": traceID,
	}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// ListTraces returns one page of traces, newest first, each with its steps
// and their tool calls. On REST, NAMS sends no tool output, which
// GetTraceWithSteps reads; it returns 20 traces unless WithTracesLimit asks
// for 1 to 100, and has no cursor: read the next page with WithTracesOffset,
// from the offset plus the traces read, while HasMore is true. WithUserID
// keeps the traces of that user's conversations.
func (r *ReasoningMemory) ListTraces(ctx context.Context, opts ...ListTracesOption) (*TracePage, error) {
	p := listTracesParams{}
	for _, o := range opts {
		o.applyListTraces(&p)
	}
	params := map[string]any{}
	if err := p.user.addTo("list_traces", params); err != nil {
		return nil, err
	}
	if p.sessionID != "" {
		params["session_id"] = p.sessionID
	}
	if p.limit != nil {
		params["limit"] = *p.limit
	}
	if p.offset != nil {
		params["offset"] = *p.offset
	}
	var raw json.RawMessage
	if err := r.transport.Call(ctx, "list_traces", params, &raw); err != nil {
		return nil, err
	}
	page := TracePage{}
	if err := decodePage(raw, &page.Traces, &page); err != nil {
		return nil, fmt.Errorf("decoding list_traces: %w", err)
	}
	if page.Traces == nil {
		page.Traces = []ReasoningTrace{}
	}
	return &page, nil
}

// ListTracesOption sets an optional field of ListTraces: WithTraceSessionID,
// WithTracesLimit, WithTracesOffset, or WithUserID for only the traces of
// that user's conversations.
type ListTracesOption interface{ applyListTraces(*listTracesParams) }

type listTracesParams struct {
	sessionID string
	limit     *int
	offset    *int
	user      userScope
}

type listTracesFunc func(*listTracesParams)

func (f listTracesFunc) applyListTraces(p *listTracesParams) { f(p) }

// WithTraceSessionID filters traces by session.
func WithTraceSessionID(id string) ListTracesOption {
	return listTracesFunc(func(p *listTracesParams) { p.sessionID = id })
}

// WithTracesLimit sets the page size; NAMS takes 1 to 100.
func WithTracesLimit(n int) ListTracesOption {
	return listTracesFunc(func(p *listTracesParams) { p.limit = &n })
}

// WithTracesOffset skips the first n traces. REST only: the bridge transport
// fails with a *NotSupportedError before any request.
func WithTracesOffset(n int) ListTracesOption {
	return listTracesFunc(func(p *listTracesParams) { p.offset = &n })
}

// GetToolStats returns aggregated tool usage statistics.
func (r *ReasoningMemory) GetToolStats(ctx context.Context, toolName string) ([]ToolStats, error) {
	params := map[string]any{}
	if toolName != "" {
		params["tool_name"] = toolName
	}
	var result []ToolStats
	if err := r.transport.Call(ctx, "get_tool_stats", params, &result); err != nil {
		return nil, err
	}
	if result == nil {
		return []ToolStats{}, nil
	}
	return result, nil
}

// SimilarTracesInput is the input to GetSimilarTraces.
type SimilarTracesInput struct {
	Task string
	// Limit is the maximum number of traces; 0 or less asks for 5. On REST,
	// NAMS takes 1 to 20 and refuses another with ErrInvalidLimit.
	Limit int
	// SuccessOnly keeps only the traces completed with success.
	SuccessOnly bool
	// MinScore drops vector hits whose similarity is below it, 0 to 1; 0 keeps
	// every hit. REST only: the bridge transport fails with a
	// *NotSupportedError before any request.
	MinScore float64
	// SessionID keeps only the traces of this session. REST only, as MinScore.
	SessionID string
}

// GetSimilarTraces returns reasoning traces for tasks like in.Task, each with
// its steps.
func (r *ReasoningMemory) GetSimilarTraces(ctx context.Context, in SimilarTracesInput, opts ...GetSimilarTracesOption) ([]ReasoningTrace, error) {
	p := getSimilarTracesParams{}
	for _, o := range opts {
		o.applyGetSimilarTraces(&p)
	}
	limit := in.Limit
	if limit <= 0 {
		limit = 5
	}
	params := map[string]any{
		"task":         in.Task,
		"limit":        limit,
		"success_only": in.SuccessOnly,
	}
	if in.MinScore != 0 {
		params["min_score"] = in.MinScore
	}
	if in.SessionID != "" {
		params["session_id"] = in.SessionID
	}
	if err := p.user.addTo("get_similar_traces", params); err != nil {
		return nil, err
	}
	var result []ReasoningTrace
	if err := r.transport.Call(ctx, "get_similar_traces", params, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// GetSimilarTracesOption sets an optional field of GetSimilarTraces:
// WithUserID, for only the traces of that user's conversations.
type GetSimilarTracesOption interface{ applyGetSimilarTraces(*getSimilarTracesParams) }

type getSimilarTracesParams struct{ user userScope }

// SearchStepsInput is the input to SearchSteps.
type SearchStepsInput struct {
	Query string
	// Limit is the maximum number of steps, 1 to 50; 0 leaves NAMS's default
	// of 10.
	Limit int
	// SuccessOnly keeps only the steps of traces completed with success,
	// which leaves out a step recorded without a trace.
	SuccessOnly bool
	// MinScore drops vector hits whose similarity is below it, 0 to 1; 0 keeps
	// every hit.
	MinScore float64
}

// SearchSteps returns the steps like in.Query, each with its score and its
// trace's task, outcome and success. NAMS ranks the steps by similarity when
// its embedding service answers, and otherwise matches the text of their
// thought, action and observation. REST only: the bridge transport fails with
// a *NotSupportedError before any request.
func (r *ReasoningMemory) SearchSteps(ctx context.Context, in SearchStepsInput, opts ...SearchStepsOption) ([]StepMatch, error) {
	p := searchStepsParams{}
	for _, o := range opts {
		o.applySearchSteps(&p)
	}
	params := map[string]any{"query": in.Query}
	if in.Limit != 0 {
		params["limit"] = in.Limit
	}
	if in.SuccessOnly {
		params["success_only"] = true
	}
	if in.MinScore != 0 {
		params["min_score"] = in.MinScore
	}
	if err := p.user.addTo("search_steps", params); err != nil {
		return nil, err
	}
	var result []StepMatch
	if err := r.transport.Call(ctx, "search_steps", params, &result); err != nil {
		return nil, err
	}
	if result == nil {
		return []StepMatch{}, nil
	}
	return result, nil
}

// SearchStepsOption sets an optional field of SearchSteps: WithUserID, for
// only the steps of that user's conversations.
type SearchStepsOption interface{ applySearchSteps(*searchStepsParams) }

type searchStepsParams struct{ user userScope }

// LinkTraceToMessage records the message that started a trace, for a trace
// started before the message was known. REST only: the bridge transport fails
// with a *NotSupportedError before any request.
func (r *ReasoningMemory) LinkTraceToMessage(ctx context.Context, traceID, messageID string) error {
	return r.transport.Call(ctx, "link_trace_to_message", map[string]any{
		"trace_id":   traceID,
		"message_id": messageID,
	}, nil)
}

// ============================================================================
// Volume 5 / hosted-native methods
// ============================================================================

// RecordStepInput is the input to RecordStep.
type RecordStepInput struct {
	ConversationID string `json:"conversation_id"`
	// TraceID records the step as the next step of this trace of the
	// conversation. REST only: the bridge transport fails with a
	// *NotSupportedError before any request.
	TraceID     string `json:"trace_id,omitempty"`
	Reasoning   string `json:"reasoning"`
	ActionTaken string `json:"action_taken"`
	Result      string `json:"result,omitempty"`
	// Metadata is REST only, as TraceID.
	Metadata Metadata `json:"metadata,omitempty"`
}

// RecordStep records one reasoning step under a conversation (hosted REACT model).
func (r *ReasoningMemory) RecordStep(ctx context.Context, in RecordStepInput) (*AgentStep, error) {
	params := map[string]any{
		"conversation_id": in.ConversationID,
		"reasoning":       in.Reasoning,
		"action_taken":    in.ActionTaken,
	}
	if in.TraceID != "" {
		params["trace_id"] = in.TraceID
	}
	if in.Result != "" {
		params["result"] = in.Result
	}
	if in.Metadata != nil {
		params["metadata"] = in.Metadata
	}
	var result AgentStep
	if err := r.transport.Call(ctx, "record_step", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// ListSteps lists all reasoning steps for one conversation.
func (r *ReasoningMemory) ListSteps(ctx context.Context, conversationID string) ([]AgentStep, error) {
	var result []AgentStep
	if err := r.transport.Call(ctx, "list_steps", map[string]any{
		"conversation_id": conversationID,
	}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// ExplainStep returns a detailed explanation of one reasoning step.
func (r *ReasoningMemory) ExplainStep(ctx context.Context, stepID string) (*AgentStepExplanation, error) {
	var result AgentStepExplanation
	if err := r.transport.Call(ctx, "explain_step", map[string]any{
		"step_id": stepID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetTraceByConversation returns the full reasoning trace for a conversation.
func (r *ReasoningMemory) GetTraceByConversation(ctx context.Context, conversationID string) (*ConversationTrace, error) {
	var result ConversationTrace
	if err := r.transport.Call(ctx, "get_trace_by_conversation", map[string]any{
		"conversation_id": conversationID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetEntityProvenance returns the reasoning chain that influenced an entity.
// It reads the chain from steps, or from provenance when steps is empty.
func (r *ReasoningMemory) GetEntityProvenance(ctx context.Context, entityID string) (*EntityProvenance, error) {
	var raw struct {
		EntityID   string      `json:"entity_id"`
		Steps      []AgentStep `json:"steps"`
		Provenance []AgentStep `json:"provenance"`
	}
	if err := r.transport.Call(ctx, "get_entity_provenance", map[string]any{
		"entity_id": entityID,
	}, &raw); err != nil {
		return nil, err
	}
	steps := raw.Steps
	if len(steps) == 0 && len(raw.Provenance) > 0 {
		steps = raw.Provenance
	}
	return &EntityProvenance{EntityID: raw.EntityID, Steps: steps}, nil
}
