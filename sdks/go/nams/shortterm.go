package nams

import (
	"context"
	"encoding/json"
	"fmt"
)

// ShortTermMemory provides conversational memory operations.
type ShortTermMemory struct {
	transport Transport
}

// AddMessage adds a message to a conversation session.
func (s *ShortTermMemory) AddMessage(ctx context.Context, sessionID string, role MessageRole, content string, opts ...AddMessageOption) (*Message, error) {
	p := addMessageParams{}
	for _, o := range opts {
		o(&p)
	}

	params := map[string]any{
		"session_id": sessionID,
		"role":       string(role),
		"content":    content,
	}
	if p.metadata != nil {
		params["metadata"] = p.metadata
	}

	var result Message
	if err := s.transport.Call(ctx, "add_message", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// AddMessageOption sets an optional field of AddMessage.
type AddMessageOption func(*addMessageParams)

type addMessageParams struct {
	metadata Metadata
}

// WithMetadata attaches metadata to a message.
func WithMetadata(m Metadata) AddMessageOption {
	return func(p *addMessageParams) { p.metadata = m }
}

// GetConversation retrieves a conversation by session ID.
func (s *ShortTermMemory) GetConversation(ctx context.Context, sessionID string, opts ...GetConversationOption) (*Conversation, error) {
	p := getConversationParams{}
	for _, o := range opts {
		o(&p)
	}

	params := map[string]any{
		"session_id": sessionID,
	}
	if p.limit != nil {
		params["limit"] = *p.limit
	}

	var result Conversation
	if err := s.transport.Call(ctx, "get_conversation", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetConversationOption sets an optional field of GetConversation.
type GetConversationOption func(*getConversationParams)

type getConversationParams struct {
	limit *int
}

// WithLimit sets the maximum number of messages to return.
func WithLimit(n int) GetConversationOption {
	return func(p *getConversationParams) { p.limit = &n }
}

// SearchMessages searches messages by semantic similarity: those of one
// session with WithSessionID, and those of every conversation without it.
func (s *ShortTermMemory) SearchMessages(ctx context.Context, query string, opts ...SearchMessagesOption) ([]Message, error) {
	p := searchMessagesParams{limit: 10}
	for _, o := range opts {
		o.applySearchMessages(&p)
	}

	params := map[string]any{
		"query": query,
		"limit": p.limit,
	}
	if p.sessionID != "" {
		params["session_id"] = p.sessionID
	}
	if p.threshold != nil {
		params["threshold"] = *p.threshold
	}
	if err := p.user.addTo("search_messages", params); err != nil {
		return nil, err
	}

	var result []Message
	if err := s.transport.Call(ctx, "search_messages", params, &result); err != nil {
		return nil, err
	}
	if result == nil {
		return []Message{}, nil
	}
	return result, nil
}

// SearchMessagesOption sets an optional field of SearchMessages:
// WithSessionID, WithSearchLimit, WithThreshold, or WithUserID for only the
// conversations created with that user.
type SearchMessagesOption interface{ applySearchMessages(*searchMessagesParams) }

type searchMessagesParams struct {
	sessionID string
	limit     int
	threshold *float64
	user      userScope
}

type searchMessagesFunc func(*searchMessagesParams)

func (f searchMessagesFunc) applySearchMessages(p *searchMessagesParams) { f(p) }

// WithSessionID filters search results by session.
func WithSessionID(id string) SearchMessagesOption {
	return searchMessagesFunc(func(p *searchMessagesParams) { p.sessionID = id })
}

// WithSearchLimit sets the maximum number of search results.
func WithSearchLimit(n int) SearchMessagesOption {
	return searchMessagesFunc(func(p *searchMessagesParams) { p.limit = n })
}

// WithThreshold keeps only the results scored at or above t. NAMS takes no
// threshold, so the REST transport drops each result scored below it and
// keeps a result without a score; the bridge transport sends it.
func WithThreshold(t float64) SearchMessagesOption {
	return searchMessagesFunc(func(p *searchMessagesParams) { p.threshold = &t })
}

// ListSessions lists all active sessions.
func (s *ShortTermMemory) ListSessions(ctx context.Context, opts ...ListSessionsOption) ([]SessionInfo, error) {
	p := listSessionsParams{limit: 100}
	for _, o := range opts {
		o(&p)
	}

	params := map[string]any{
		"limit": p.limit,
	}

	var result []SessionInfo
	if err := s.transport.Call(ctx, "list_sessions", params, &result); err != nil {
		return nil, err
	}
	if result == nil {
		return []SessionInfo{}, nil
	}
	return result, nil
}

// ListSessionsOption sets an optional field of ListSessions.
type ListSessionsOption func(*listSessionsParams)

type listSessionsParams struct {
	limit int
}

// WithListLimit sets the maximum number of sessions to return.
func WithListLimit(n int) ListSessionsOption {
	return func(p *listSessionsParams) { p.limit = n }
}

// DeleteMessage deletes a message by ID. Returns true if deleted.
func (s *ShortTermMemory) DeleteMessage(ctx context.Context, messageID string) (bool, error) {
	var result struct {
		Deleted bool `json:"deleted"`
	}
	if err := s.transport.Call(ctx, "delete_message", map[string]any{
		"message_id": messageID,
	}, &result); err != nil {
		return false, err
	}
	return result.Deleted, nil
}

// ClearSession removes all messages for a session.
func (s *ShortTermMemory) ClearSession(ctx context.Context, sessionID string) error {
	return s.transport.Call(ctx, "clear_session", map[string]any{
		"session_id": sessionID,
	}, nil)
}

// ============================================================================
// Volume 5 / hosted-native methods
// ============================================================================

// CreateConversationParams configures CreateConversation.
type CreateConversationParams struct {
	UserID   string
	Metadata Metadata
}

// CreateConversation creates a new conversation (hosted service).
func (s *ShortTermMemory) CreateConversation(ctx context.Context, p CreateConversationParams) (*Conversation, error) {
	params := map[string]any{
		"user_id": p.UserID,
	}
	if p.Metadata != nil {
		params["metadata"] = p.Metadata
	}
	var result Conversation
	if err := s.transport.Call(ctx, "create_conversation", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// ListConversations lists one page of the conversations the API key has
// access to, newest first. A limit of 0 leaves NAMS's page size of 50; it
// takes at most 200. Pass the page's NextCursor to WithCursor to read the
// next page.
func (s *ShortTermMemory) ListConversations(ctx context.Context, limit int, opts ...ListConversationsOption) (*ConversationPage, error) {
	p := listConversationsParams{}
	for _, o := range opts {
		o.applyListConversations(&p)
	}
	params := map[string]any{}
	if limit > 0 {
		params["limit"] = limit
	}
	if p.cursor != "" {
		params["cursor"] = p.cursor
	}
	if err := p.user.addTo("list_conversations", params); err != nil {
		return nil, err
	}
	var raw json.RawMessage
	if err := s.transport.Call(ctx, "list_conversations", params, &raw); err != nil {
		return nil, err
	}
	page := ConversationPage{}
	if err := decodePage(raw, &page.Conversations, &page); err != nil {
		return nil, fmt.Errorf("decoding list_conversations: %w", err)
	}
	if page.Conversations == nil {
		page.Conversations = []Conversation{}
	}
	return &page, nil
}

// ListConversationsOption sets an optional field of ListConversations:
// WithCursor, or WithUserID for only the conversations created with that
// user.
type ListConversationsOption interface {
	applyListConversations(*listConversationsParams)
}

type listConversationsParams struct {
	cursor string
	user   userScope
}

// CursorOption reads the page of ListConversations or ListEntities after the
// one whose NextCursor it holds.
type CursorOption struct{ cursor string }

// WithCursor reads the page after the one whose NextCursor is cursor. REST
// only: the bridge transport fails with a *NotSupportedError before any
// request.
func WithCursor(cursor string) CursorOption { return CursorOption{cursor: cursor} }

func (o CursorOption) applyListConversations(p *listConversationsParams) { p.cursor = o.cursor }

func (o CursorOption) applyListEntities(p *listEntitiesParams) { p.cursor = o.cursor }

// GetConversationMetadata fetches conversation metadata (no messages).
func (s *ShortTermMemory) GetConversationMetadata(ctx context.Context, conversationID string) (*Conversation, error) {
	var result Conversation
	if err := s.transport.Call(ctx, "get_conversation_metadata", map[string]any{
		"conversation_id": conversationID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// DeleteConversation deletes a conversation and all its messages. The
// entities extracted from it stay unless WithPurge asks for their removal.
func (s *ShortTermMemory) DeleteConversation(ctx context.Context, conversationID string, opts ...DeleteConversationOption) (*DeleteConversationResult, error) {
	p := deleteConversationParams{}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{"conversation_id": conversationID}
	if p.purge != "" {
		params["purge"] = string(p.purge)
	}
	var result DeleteConversationResult
	if err := s.transport.Call(ctx, "delete_conversation", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// DeleteConversationOption sets an optional field of DeleteConversation.
type DeleteConversationOption func(*deleteConversationParams)

type deleteConversationParams struct {
	purge ConversationPurge
}

// WithPurge also removes what purge names. Only the delete that removes the
// conversation can purge: a later one finds nothing to purge. The bridge
// transport refuses it with a *NotSupportedError.
func WithPurge(purge ConversationPurge) DeleteConversationOption {
	return func(p *deleteConversationParams) { p.purge = purge }
}

// GetExtractionStatus reports where entity extraction stands for each of the
// conversation's messages, oldest first. A conversation that does not exist
// has no messages. The bridge transport refuses it with a *NotSupportedError.
func (s *ShortTermMemory) GetExtractionStatus(ctx context.Context, conversationID string) (*ExtractionStatus, error) {
	var result ExtractionStatus
	if err := s.transport.Call(ctx, "get_extraction_status", map[string]any{
		"conversation_id": conversationID,
	}, &result); err != nil {
		return nil, err
	}
	if result.Messages == nil {
		result.Messages = []MessageExtractionStatus{}
	}
	return &result, nil
}

// GetContext returns the three-tier context (reflections + observations +
// recent messages) for a conversation.
func (s *ShortTermMemory) GetContext(ctx context.Context, conversationID string) (*ConversationContext, error) {
	var result ConversationContext
	if err := s.transport.Call(ctx, "get_context", map[string]any{
		"conversation_id": conversationID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// BulkMessageInput is one message inside a bulk add.
type BulkMessageInput struct {
	Role     MessageRole `json:"role"`
	Content  string      `json:"content"`
	Metadata Metadata    `json:"metadata,omitempty"`
}

// BulkAddMessages bulk-adds up to 100 messages in one request.
func (s *ShortTermMemory) BulkAddMessages(ctx context.Context, conversationID string, messages []BulkMessageInput) ([]Message, error) {
	if len(messages) > 100 {
		return nil, &MemoryError{Message: "BulkAddMessages accepts max 100 messages"}
	}
	var result []Message
	if err := s.transport.Call(ctx, "bulk_add_messages", map[string]any{
		"conversation_id": conversationID,
		"messages":        messages,
	}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// GetObservations returns the auto-generated observation summaries.
func (s *ShortTermMemory) GetObservations(ctx context.Context, conversationID string, limit int) ([]Observation, error) {
	params := map[string]any{
		"conversation_id": conversationID,
	}
	if limit > 0 {
		params["limit"] = limit
	}
	var result []Observation
	if err := s.transport.Call(ctx, "get_observations", params, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// GetReflections returns the higher-level reflections for a conversation.
func (s *ShortTermMemory) GetReflections(ctx context.Context, conversationID string) ([]Reflection, error) {
	var result []Reflection
	if err := s.transport.Call(ctx, "get_reflections", map[string]any{
		"conversation_id": conversationID,
	}, &result); err != nil {
		return nil, err
	}
	return result, nil
}
