// Package nams is the Go client for the Neo4j Agent Memory Service (NAMS).
//
// Two transports ship in-box:
//
//   - Bridge — the TCK bridge protocol used by conformance servers
//     (POST {endpoint}/{snake_case_method}).
//   - REST — the hosted service at https://memory.neo4jlabs.com/v1.
//
// All types use the bridge's snake_case JSON tags; the REST transport maps
// each NAMS field to them by name (rest_routes.go).
package nams

import (
	"bytes"
	"encoding/json"
	"fmt"
	"strings"
	"time"
)

// Metadata is the metadata of a conversation, a message, a trace or a step.
// NAMS stores string values only.
type Metadata map[string]string

// UnmarshalJSON reads a value that is not a string as its JSON text: NAMS
// sends strings only, but the TCK reference bridge adds a search's similarity
// as a number.
func (m *Metadata) UnmarshalJSON(data []byte) error {
	var raw map[string]json.RawMessage
	if err := json.Unmarshal(data, &raw); err != nil {
		return fmt.Errorf("decoding metadata: %w", err)
	}
	if raw == nil {
		*m = nil
		return nil
	}
	out := make(Metadata, len(raw))
	for key, value := range raw {
		if value[0] == '"' {
			var s string
			if err := json.Unmarshal(value, &s); err != nil {
				return fmt.Errorf("decoding metadata %q: %w", key, err)
			}
			out[key] = s
			continue
		}
		var text bytes.Buffer
		if err := json.Compact(&text, value); err != nil {
			return fmt.Errorf("decoding metadata %q: %w", key, err)
		}
		out[key] = text.String()
	}
	*m = out
	return nil
}

// FlexTime is a time.Time that parses ISO 8601 timestamps with or without
// timezone, and tolerates JSON null.
type FlexTime struct {
	time.Time
}

// UnmarshalJSON reads RFC 3339, or an ISO 8601 time without a zone, as UTC.
// null and "" leave ft unchanged.
func (ft *FlexTime) UnmarshalJSON(data []byte) error {
	s := strings.Trim(string(data), `"`)
	if s == "null" || s == "" {
		return nil
	}
	t, err := time.Parse(time.RFC3339, s)
	if err == nil {
		ft.Time = t
		return nil
	}
	t, err = time.Parse("2006-01-02T15:04:05.999999", s)
	if err == nil {
		ft.Time = t
		return nil
	}
	t, err = time.Parse("2006-01-02T15:04:05", s)
	if err == nil {
		ft.Time = t
		return nil
	}
	return err
}

// MessageRole represents the role of a message sender.
type MessageRole string

// The roles of a message sender.
const (
	RoleUser      MessageRole = "user"
	RoleAssistant MessageRole = "assistant"
	RoleSystem    MessageRole = "system"
)

// ToolCallStatus represents the status of a tool invocation.
type ToolCallStatus string

// The statuses of a tool call.
const (
	StatusPending   ToolCallStatus = "pending"
	StatusSuccess   ToolCallStatus = "success"
	StatusFailure   ToolCallStatus = "failure"
	StatusError     ToolCallStatus = "error"
	StatusTimeout   ToolCallStatus = "timeout"
	StatusCancelled ToolCallStatus = "cancelled"
)

// Message represents a single message in a conversation.
type Message struct {
	ID             string      `json:"id"`
	Role           MessageRole `json:"role"`
	Content        string      `json:"content"`
	Timestamp      FlexTime    `json:"timestamp"`
	Embedding      []float64   `json:"embedding,omitempty"`
	Metadata       Metadata    `json:"metadata,omitempty"`
	ConversationID string      `json:"conversation_id,omitempty"`
}

// Conversation represents a conversation session containing messages.
type Conversation struct {
	ID          string    `json:"id"`
	SessionID   string    `json:"session_id"`
	Messages    []Message `json:"messages"`
	Title       string    `json:"title,omitempty"`
	CreatedAt   FlexTime  `json:"created_at"`
	UpdatedAt   *FlexTime `json:"updated_at,omitempty"`
	WorkspaceID string    `json:"workspace_id,omitempty"`
	UserID      string    `json:"user_id,omitempty"`
	Metadata    Metadata  `json:"metadata,omitempty"`
	// Truncated is set by GetConversation over REST when NAMS returned as
	// many messages as the limit (50 when none is given), so older messages
	// may exist. NAMS returns only the newest 200 messages of a conversation.
	Truncated bool `json:"truncated,omitempty"`
}

// ConversationPage is one page of ListConversations.
type ConversationPage struct {
	Conversations []Conversation `json:"conversations"`
	// NextCursor reads the next page through WithCursor; it is empty when
	// there are no more.
	NextCursor string `json:"next_cursor,omitempty"`
}

// ExtractionState is where entity extraction stands for a message.
type ExtractionState string

// The extraction states. ExtractionDone and ExtractionSkipped are final; a
// message in ExtractionError may be retried.
const (
	ExtractionPending    ExtractionState = "pending"
	ExtractionProcessing ExtractionState = "processing"
	ExtractionDone       ExtractionState = "done"
	ExtractionError      ExtractionState = "error"
	ExtractionSkipped    ExtractionState = "skipped"
)

// ExtractionStatus is entity extraction for a conversation's messages.
type ExtractionStatus struct {
	// Messages are the conversation's messages, oldest first.
	Messages []MessageExtractionStatus `json:"messages"`
	// Summary is the number of messages in each state that at least one
	// message has.
	Summary map[ExtractionState]int `json:"summary"`
}

// MessageExtractionStatus is entity extraction for one message.
type MessageExtractionStatus struct {
	ID     string          `json:"id"`
	Role   MessageRole     `json:"role"`
	Status ExtractionState `json:"status"`
	// LastRunAt is when extraction last ran on the message; nil before the
	// first run.
	LastRunAt *string `json:"last_run_at,omitempty"`
	Attempts  int     `json:"attempts"`
	// Error is why the last run failed; nil unless Status is ExtractionError.
	Error *string `json:"error,omitempty"`
}

// ConversationPurge names what DeleteConversation also removes.
type ConversationPurge string

// PurgeExtracted removes what was extracted only from the conversation: its
// entities and their aliases, and the relationships between them.
const PurgeExtracted ConversationPurge = "extracted"

// DeleteConversationResult is the result of DeleteConversation.
type DeleteConversationResult struct {
	// Purged is set when the delete asked for a purge.
	Purged *PurgeCounts `json:"purged,omitempty"`
}

// PurgeCounts is what a purge removed beyond the conversation's own content.
type PurgeCounts struct {
	Entities      int `json:"entities"`
	Relationships int `json:"relationships"`
	Aliases       int `json:"aliases"`
}

// SessionInfo provides summary information about a session.
type SessionInfo struct {
	SessionID    string    `json:"session_id"`
	MessageCount int       `json:"message_count"`
	CreatedAt    FlexTime  `json:"created_at"`
	UpdatedAt    *FlexTime `json:"updated_at,omitempty"`
}

// Observation is an auto-generated message-window summary. The hosted
// service sends no window: WindowStart and WindowEnd come only from the
// bridge, and SourceMsgIDs only from the hosted service.
type Observation struct {
	ID             string    `json:"id"`
	ConversationID string    `json:"conversation_id"`
	Content        string    `json:"content"`
	WindowStart    *FlexTime `json:"window_start,omitempty"`
	WindowEnd      *FlexTime `json:"window_end,omitempty"`
	SourceMsgIDs   []string  `json:"source_msg_ids,omitempty"`
	CreatedAt      FlexTime  `json:"created_at"`
}

// Reflection is a higher-level insight derived from observations.
// SourceObsIDs and SupersededByID come only from the hosted service;
// SupersededByID is empty until another reflection replaces this one.
type Reflection struct {
	ID             string   `json:"id"`
	ConversationID string   `json:"conversation_id"`
	Content        string   `json:"content"`
	SourceObsIDs   []string `json:"source_obs_ids,omitempty"`
	SupersededByID string   `json:"superseded_by_id,omitempty"`
	CreatedAt      FlexTime `json:"created_at"`
}

// ConversationContext is the three-tier context window the hosted service
// returns from GET /v1/conversations/{id}/context.
type ConversationContext struct {
	Reflections    []Reflection  `json:"reflections"`
	Observations   []Observation `json:"observations"`
	RecentMessages []Message     `json:"recent_messages"`
}

// EntityRelationshipRef is a relationship returned alongside an entity.
type EntityRelationshipRef struct {
	ID   string `json:"id"`
	Type string `json:"type"`
	// Direction is "out" for (entity)-[Type]->(target) and "in" for
	// (target)-[Type]->(entity); Target* always name the other entity.
	Direction  string         `json:"direction,omitempty"`
	TargetID   string         `json:"target_id"`
	TargetName string         `json:"target_name,omitempty"`
	Properties map[string]any `json:"properties,omitempty"`
}

// Entity represents a named entity in the knowledge graph.
type Entity[T any] struct {
	ID            string                  `json:"id"`
	Name          string                  `json:"name"`
	Type          string                  `json:"type"`
	Subtype       string                  `json:"subtype,omitempty"`
	Description   string                  `json:"description,omitempty"`
	Embedding     []float64               `json:"embedding,omitempty"`
	CanonicalName string                  `json:"canonical_name,omitempty"`
	CreatedAt     FlexTime                `json:"created_at"`
	UpdatedAt     *FlexTime               `json:"updated_at,omitempty"`
	Confidence    *float64                `json:"confidence,omitempty"`
	SourceStage   string                  `json:"source_stage,omitempty"`
	Relationships []EntityRelationshipRef `json:"relationships,omitempty"`
	// Resolution is set by AddEntity when NAMS merged the entity it sent onto
	// an existing one.
	Resolution *EntityResolution `json:"resolution,omitempty"`
	// UserID is the user whose memory holds the entity; empty for a shared
	// entity.
	UserID string `json:"user_id,omitempty"`
	Extra  T      `json:"extra,omitempty"`
}

// EntityResolution is how NAMS resolved the name that AddEntity sent.
type EntityResolution struct {
	// Outcome is NAMS's resolution, "merged".
	Outcome string `json:"outcome"`
	// MergedInto is the id of the existing entity.
	MergedInto string `json:"merged_into"`
	// Confidence is the confidence of the match, when NAMS sends one.
	Confidence *float64 `json:"confidence,omitempty"`
}

// BaseEntity is the common entity type without extra metadata.
type BaseEntity = Entity[struct{}]

// UserMemoryDeletion is what DeleteUserMemory deleted, over every call it
// sent.
type UserMemoryDeletion struct {
	UserID  string           `json:"user_id"`
	Deleted UserMemoryCounts `json:"deleted"`
}

// UserMemoryCounts counts the memory that DeleteUserMemory deleted, by kind.
type UserMemoryCounts struct {
	Conversations int `json:"conversations"`
	Messages      int `json:"messages"`
	Entities      int `json:"entities"`
	// Relationships counts the relationships between entities, not the links
	// from an entity to the messages it was extracted from.
	Relationships   int `json:"relationships"`
	Aliases         int `json:"aliases"`
	Observations    int `json:"observations"`
	Reflections     int `json:"reflections"`
	ReasoningTraces int `json:"reasoning_traces"`
	AgentSteps      int `json:"agent_steps"`
	ToolCalls       int `json:"tool_calls"`
}

// EntityHistory groups all conversation mentions of one entity.
type EntityHistory struct {
	EntityID string          `json:"entity_id"`
	Mentions []EntityMention `json:"mentions"`
}

// EntityMention links a conversation/message to an entity.
type EntityMention struct {
	ConversationID string   `json:"conversation_id"`
	MessageID      string   `json:"message_id,omitempty"`
	Content        string   `json:"content"`
	Timestamp      FlexTime `json:"timestamp"`
}

// EntityGraphNode is an entity in an EntityGraph.
type EntityGraphNode struct {
	ID   string `json:"id"`
	Name string `json:"name"`
	Type string `json:"type"`
}

// EntityGraphEdge is a relationship between two nodes of an EntityGraph.
type EntityGraphEdge struct {
	ID     string `json:"id"`
	Source string `json:"source"`
	Target string `json:"target"`
	Type   string `json:"type"`
}

// EntityGraph is the full graph view: its entities and their relationships.
type EntityGraph struct {
	Nodes []EntityGraphNode `json:"nodes"`
	Edges []EntityGraphEdge `json:"edges"`
	// Truncated is set over REST when NAMS returned as many nodes as the
	// limit (250 when none is given), so the graph may have more: narrow it
	// by type or time to see the rest.
	Truncated bool `json:"truncated,omitempty"`
}

// EntityPage is one page of ListEntities.
type EntityPage struct {
	Entities []BaseEntity `json:"entities"`
	// NextCursor reads the next page through WithCursor; it is empty when
	// there are no more, and on the bridge transport. NAMS sets it whenever
	// the page is full, so the page after a full last one is empty.
	NextCursor string `json:"next_cursor,omitempty"`
}

// EntitySort is the field that ListEntities orders by.
type EntitySort string

// The fields that ListEntities orders by.
const (
	EntitySortName       EntitySort = "name"
	EntitySortType       EntitySort = "type"
	EntitySortConfidence EntitySort = "confidence"
	EntitySortUpdatedAt  EntitySort = "updatedAt"
)

// SortOrder is the direction of the sort of ListEntities.
type SortOrder string

// The directions of a sort.
const (
	SortAsc  SortOrder = "asc"
	SortDesc SortOrder = "desc"
)

// RelatedEntity is an entity that GetRelatedEntities reached.
type RelatedEntity struct {
	BaseEntity
	// Hops is the length of its shortest path from the start entity, from 1;
	// 0 on the bridge transport, which does not send it.
	Hops int `json:"hops,omitempty"`
}

// RelatedEntityList is the result of GetRelatedEntities, nearest first over
// REST.
type RelatedEntityList struct {
	Entities []RelatedEntity `json:"entities"`
	// Truncated is set over REST when NAMS reached more entities than the
	// limit.
	Truncated bool `json:"truncated,omitempty"`
}

// NewEntity is one entity of BulkAddEntities.
type NewEntity struct {
	Name        string
	Type        string
	Description string
	// Properties are the entity's typed property values, with their keys as
	// written.
	Properties map[string]string
	// UserID is the user whose memory the entity belongs to; empty for a
	// shared entity. One of whitespace only fails with *ValidationError.
	UserID string
}

// BulkEntitiesResult is what NAMS did with the entities of one
// BulkAddEntities call, with one outcome per entity sent, in the order sent.
type BulkEntitiesResult struct {
	Created       int                 `json:"created"`
	Merged        int                 `json:"merged"`
	ReviewPending int                 `json:"review_pending"`
	Failed        int                 `json:"failed"`
	Results       []BulkEntityOutcome `json:"results"`
}

// BulkEntityOutcome is what NAMS did with the entity at Index of the list
// sent. Error is set, and ID and Resolution are empty, when NAMS did not
// write it.
type BulkEntityOutcome struct {
	Index int    `json:"index"`
	Name  string `json:"name"`
	Type  string `json:"type"`
	// ID is, for a merged entity, the id of the entity it was merged into.
	ID string `json:"id,omitempty"`
	// Resolution is created, merged or review_pending.
	Resolution string `json:"resolution,omitempty"`
	MergedInto string `json:"merged_into,omitempty"`
	// DuplicateOf is, for review_pending, the entity that NAMS queued it for
	// review against.
	DuplicateOf string `json:"duplicate_of,omitempty"`
	UserID      string `json:"user_id,omitempty"`
	Error       string `json:"error,omitempty"`
}

// NewRelationship is one relationship of BulkAddRelationships.
type NewRelationship struct {
	SourceID         string
	TargetID         string
	RelationshipType string
	// Confidence is above 0 up to 1; nil leaves NAMS's 1. One of 0 or below
	// or above 1, NaN or an infinity fails the whole call with
	// *ValidationError, before any request.
	Confidence *float64
	Properties map[string]any
	// UserID is the user whose memory both entities must belong to. One of
	// whitespace only fails with *ValidationError.
	UserID string
}

// BulkRelationshipsResult is what NAMS did with the relationships of one
// BulkAddRelationships call, with one outcome per relationship sent, in the
// order sent.
type BulkRelationshipsResult struct {
	Created int `json:"created"`
	// Reasserted counts the relationships that already existed, and that NAMS
	// asserted again.
	Reasserted int                       `json:"reasserted"`
	Failed     int                       `json:"failed"`
	Results    []BulkRelationshipOutcome `json:"results"`
}

// BulkRelationshipOutcome is what NAMS did with the relationship at Index of
// the list sent. Error is set, and ID is empty, when NAMS did not write it.
type BulkRelationshipOutcome struct {
	Index            int    `json:"index"`
	ID               string `json:"id,omitempty"`
	SourceID         string `json:"source_id"`
	TargetID         string `json:"target_id"`
	RelationshipType string `json:"relationship_type,omitempty"`
	// Predicate is the type as the caller wrote it, when NAMS stored the
	// relationship under its fallback type.
	Predicate  string   `json:"predicate,omitempty"`
	Confidence *float64 `json:"confidence,omitempty"`
	// Created is false when NAMS asserted a relationship that already existed,
	// or did not write it.
	Created bool   `json:"created,omitempty"`
	Error   string `json:"error,omitempty"`
}

// ExpandedGraph is the neighbourhood of a node, from ExpandGraph.
type ExpandedGraph struct {
	// Nodes are the new neighbours, nearest first and then most recently
	// updated: neither the node nor the loaded ids.
	Nodes []ExpandedNode `json:"nodes"`
	// Edges are the relationships among the node, the loaded ids and the new
	// neighbours.
	Edges []ExpandedEdge `json:"edges"`
	// Truncated is set when NAMS found more new neighbours than it returned:
	// Total is above Shown.
	Truncated bool `json:"truncated"`
	Total     int  `json:"total"`
	// Shown is the number of new neighbours that NAMS returned, 200 at most.
	Shown int `json:"shown"`
}

// ExpandedNode is a node of any memory label: an Entity, a Message, a
// ReasoningTrace and so on.
type ExpandedNode struct {
	ID     string   `json:"id"`
	Labels []string `json:"labels"`
	// Properties are the node's properties as NAMS stores them, with their
	// keys as written.
	Properties map[string]any `json:"properties"`
}

// ExpandedEdge is a relationship of an ExpandedGraph. Its ID is the same in
// every expansion.
type ExpandedEdge struct {
	ID         string  `json:"id"`
	SourceID   string  `json:"source_id"`
	TargetID   string  `json:"target_id"`
	Type       string  `json:"type"`
	LegacyType string  `json:"legacy_type,omitempty"`
	Confidence float64 `json:"confidence"`
	Method     string  `json:"method,omitempty"`
	// Predicate is the type as the caller wrote it, when NAMS stored the
	// relationship under its fallback type.
	Predicate string `json:"predicate,omitempty"`
	// SourceMessageCount is the number of messages that the relationship was
	// extracted from.
	SourceMessageCount int `json:"source_message_count"`
}

// EntityFeedbackResult is returned by SetEntityFeedback.
type EntityFeedbackResult struct {
	ID      string `json:"id"`
	Updated bool   `json:"updated"`
}

// EntityMergeResult is returned by MergeEntities.
type EntityMergeResult struct {
	SourceID string `json:"source_id"`
	TargetID string `json:"target_id"`
	Status   string `json:"status"`
}

// Preference represents a user preference.
type Preference struct {
	ID         string    `json:"id"`
	Category   string    `json:"category"`
	Preference string    `json:"preference"`
	Context    string    `json:"context,omitempty"`
	Embedding  []float64 `json:"embedding,omitempty"`
}

// Fact represents a subject-predicate-object fact triple.
type Fact struct {
	ID        string    `json:"id"`
	Subject   string    `json:"subject"`
	Predicate string    `json:"predicate"`
	Object    string    `json:"object"`
	Embedding []float64 `json:"embedding,omitempty"`
}

// Relationship represents a typed relationship between entities.
type Relationship struct {
	ID               string         `json:"id"`
	SourceID         string         `json:"source_id"`
	TargetID         string         `json:"target_id"`
	RelationshipType string         `json:"relationship_type"`
	Properties       map[string]any `json:"properties,omitempty"`
	// Predicate is the type as the caller wrote it, when NAMS stored the
	// relationship under its fallback type.
	Predicate  string   `json:"predicate,omitempty"`
	Confidence *float64 `json:"confidence,omitempty"`
	// Created is false when NAMS re-asserted a relationship that already
	// existed, and nil on the bridge transport.
	Created *bool `json:"created,omitempty"`
}

// ReasoningTrace represents a complete reasoning trace for a task.
type ReasoningTrace struct {
	ID        string `json:"id"`
	SessionID string `json:"session_id"`
	// UserID is the conversation's user; empty for a shared conversation and
	// on the bridge transport.
	UserID  string          `json:"user_id,omitempty"`
	Task    string          `json:"task"`
	Steps   []ReasoningStep `json:"steps,omitempty"`
	Outcome string          `json:"outcome,omitempty"`
	Success *bool           `json:"success,omitempty"`
	// ErrorKind, Metrics, Metadata, Score and UpdatedAt are empty on the
	// bridge transport, whose protocol has no such fields.
	ErrorKind string `json:"error_kind,omitempty"`
	// Metrics keeps the keys the trace was completed with.
	Metrics  map[string]float64 `json:"metrics,omitempty"`
	Metadata Metadata           `json:"metadata,omitempty"`
	// Score is the similarity a search ranked the trace by; nil elsewhere.
	Score       *float64  `json:"score,omitempty"`
	StartedAt   FlexTime  `json:"started_at"`
	CompletedAt *FlexTime `json:"completed_at,omitempty"`
	UpdatedAt   *FlexTime `json:"updated_at,omitempty"`
}

// TracePage is one page of ListTraces.
type TracePage struct {
	Traces []ReasoningTrace `json:"traces"`
	// HasMore reports traces past this page. The bridge transport does not
	// report it, and leaves it false.
	HasMore bool `json:"has_more,omitempty"`
}

// ReasoningStep represents a step in the agent's reasoning process.
type ReasoningStep struct {
	ID      string `json:"id"`
	TraceID string `json:"trace_id"`
	// SessionID, Metadata and CreatedAt are empty on the bridge transport,
	// whose protocol has no such fields.
	SessionID   string     `json:"session_id,omitempty"`
	StepNumber  int        `json:"step_number"`
	Thought     string     `json:"thought,omitempty"`
	Action      string     `json:"action,omitempty"`
	Observation string     `json:"observation,omitempty"`
	Metadata    Metadata   `json:"metadata,omitempty"`
	CreatedAt   *FlexTime  `json:"created_at,omitempty"`
	ToolCalls   []ToolCall `json:"tool_calls,omitempty"`
}

// StepMatch is a step that SearchSteps found, with what the search adds
// beside it.
type StepMatch struct {
	Step ReasoningStep `json:"step"`
	// Score is the similarity the search ranked the step by; nil for a text
	// match.
	Score *float64 `json:"score,omitempty"`
	// Task, Outcome and Success are the step's trace's: empty and nil for a
	// step recorded without a trace, and Outcome and Success until the trace
	// is completed.
	Task    string `json:"task,omitempty"`
	Outcome string `json:"outcome,omitempty"`
	Success *bool  `json:"success,omitempty"`
}

// ToolCall represents a single tool invocation within a reasoning step.
type ToolCall struct {
	ID       string `json:"id"`
	ToolName string `json:"tool_name"`
	// Arguments and Result are the bridge's; on REST they are empty, and
	// Input and Output hold the text NAMS stores, as it is.
	Arguments  map[string]any `json:"arguments,omitempty"`
	Result     any            `json:"result,omitempty"`
	Input      string         `json:"input,omitempty"`
	Output     string         `json:"output,omitempty"`
	Status     ToolCallStatus `json:"status"`
	DurationMs *int           `json:"duration_ms,omitempty"`
	Error      string         `json:"error,omitempty"`
	CreatedAt  *FlexTime      `json:"created_at,omitempty"`
}

// ToolStats provides aggregated statistics for a tool.
type ToolStats struct {
	Name            string   `json:"name"`
	TotalCalls      int      `json:"total_calls"`
	SuccessfulCalls int      `json:"successful_calls"`
	FailedCalls     int      `json:"failed_calls"`
	SuccessRate     float64  `json:"success_rate"`
	AvgDurationMs   *float64 `json:"avg_duration_ms,omitempty"`
	// LastUsedAt is nil on the bridge transport, whose protocol has no such field.
	LastUsedAt *FlexTime `json:"last_used_at,omitempty"`
}

// AgentStep is the hosted-service reasoning step of a conversation, recorded
// under a trace or not.
type AgentStep struct {
	ID             string `json:"id"`
	ConversationID string `json:"conversation_id"`
	// TraceID and StepNumber place a step recorded under a trace; they are
	// empty without one and on the bridge transport.
	TraceID     string   `json:"trace_id,omitempty"`
	StepNumber  int      `json:"step_number,omitempty"`
	Reasoning   string   `json:"reasoning"`
	ActionTaken string   `json:"action_taken"`
	Result      string   `json:"result,omitempty"`
	CreatedAt   FlexTime `json:"created_at"`
}

// AgentStepExplanation is a detailed step view: tool calls + influenced entities.
type AgentStepExplanation struct {
	AgentStep
	ToolCalls          []ToolCall   `json:"tool_calls"`
	InfluencedEntities []BaseEntity `json:"influenced_entities"`
}

// ConversationTrace is the hosted flat trace for one conversation.
type ConversationTrace struct {
	ConversationID string      `json:"conversation_id"`
	Steps          []AgentStep `json:"steps"`
	ToolCalls      []ToolCall  `json:"tool_calls"`
}

// EntityProvenance is the reasoning chain that influenced an entity.
type EntityProvenance struct {
	EntityID string      `json:"entity_id"`
	Steps    []AgentStep `json:"steps"`
}

// CypherResult is the response from POST /v1/query.
type CypherResult struct {
	Columns []string         `json:"columns"`
	Rows    []map[string]any `json:"rows"`
	Stats   map[string]any   `json:"stats,omitempty"`
	// Offset is the offset of this page's first row.
	Offset int `json:"offset,omitempty"`
	// HasMore reports rows past this page.
	HasMore bool `json:"has_more,omitempty"`
	// NextOffset is where the next page starts; 0 when there is none, or when
	// it is past the deepest row that NAMS serves (10,000).
	NextOffset int `json:"next_offset,omitempty"`
}

// APIKeyCategory is the kind of an API key. A workspace key is bound to one
// workspace; an admin key acts on the whole account; a lifecycle key creates,
// provisions and deletes workspaces, and creates workspace keys for them, but
// reads and writes no memory.
type APIKeyCategory string

// The API key categories.
const (
	APIKeyCategoryWorkspace APIKeyCategory = "workspace"
	APIKeyCategoryAdmin     APIKeyCategory = "admin"
	APIKeyCategoryLifecycle APIKeyCategory = "lifecycle"
)

// APIKey represents an API key. Key holds its plaintext only when the key is
// created, rotated or revealed.
type APIKey struct {
	ID    string `json:"id"`
	Label string `json:"label"`
	// Category is set on a key that CreateAPIKey returns.
	Category APIKeyCategory `json:"category,omitempty"`
	// Scopes is empty for a legacy key, which NAMS treats as holding every
	// scope.
	Scopes []string `json:"scopes,omitempty"`
	// WorkspaceID is empty for a key that is not a workspace key.
	WorkspaceID string    `json:"workspace_id"`
	CreatedAt   FlexTime  `json:"created_at"`
	ExpiresAt   *FlexTime `json:"expires_at,omitempty"`
	RevokedAt   *FlexTime `json:"revoked_at,omitempty"`
	Key         string    `json:"key,omitempty"`
}

// AccessTokenPair is returned by RefreshAccessToken.
type AccessTokenPair struct {
	AccessToken  string `json:"access_token"`
	RefreshToken string `json:"refresh_token"`
	// ExpiresIn is the access token's lifetime in seconds, or nil when the
	// service does not send it, as NAMS does not.
	ExpiresIn *int `json:"expires_in,omitempty"`
}
