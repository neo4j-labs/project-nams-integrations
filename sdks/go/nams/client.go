package nams

import (
	"context"
	"fmt"
)

// Client is the root entry point for all memory operations. It is goroutine-safe.
type Client struct {
	// ShortTerm provides conversational memory operations.
	ShortTerm *ShortTermMemory

	// LongTerm provides entity / preference / fact / graph operations.
	LongTerm *LongTermMemory

	// Reasoning provides trace / step / tool call / provenance operations.
	Reasoning *ReasoningMemory

	// Query is the read-only Cypher console (hosted service only).
	Query *QueryConsole

	// Auth manages API keys and OAuth refresh (hosted service only).
	Auth *AuthClient

	// Ontology manages the ontologies that extraction validates against
	// (hosted service only).
	Ontology *OntologyClient
	// Reviews works the entity-resolution review queue (hosted service only).
	Reviews *ReviewsClient
	// Skills reads and manages the skills distilled from the workspace's
	// memory (hosted service only).
	Skills *SkillsClient

	// Workspace administers workspaces: their members, database and
	// settings (hosted service only).
	Workspace *WorkspaceClient

	transport Transport
}

// New creates a new memory Client with the given options.
func New(opts ...Option) (*Client, error) {
	cfg := config{maxRetries: defaultMaxRetries, maxRetryWait: defaultMaxRetryWait}
	for _, o := range opts {
		o(&cfg)
	}

	if cfg.endpoint == "" && cfg.customTransport == nil {
		return nil, &MemoryError{Message: "endpoint is required"}
	}

	var t Transport
	if cfg.customTransport != nil {
		t = cfg.customTransport
	} else {
		t = newTransport(cfg)
	}

	return &Client{
		ShortTerm: &ShortTermMemory{transport: t},
		LongTerm:  &LongTermMemory{transport: t},
		Reasoning: &ReasoningMemory{transport: t},
		Query:     &QueryConsole{transport: t},
		Auth:      &AuthClient{transport: t},
		Ontology:  &OntologyClient{transport: t},
		Reviews:   &ReviewsClient{transport: t},
		Skills:    &SkillsClient{transport: t},
		Workspace: &WorkspaceClient{transport: t},
		transport: t,
	}, nil
}

// Connect validates the connection to the backend.
func (c *Client) Connect(ctx context.Context) error {
	if err := c.transport.Connect(ctx); err != nil {
		return fmt.Errorf("connect: %w", err)
	}
	return nil
}

// Close releases any resources held by the client.
func (c *Client) Close(ctx context.Context) error {
	return c.transport.Close(ctx)
}

// ClearAllData deletes all memory of the whole workspace, for every user:
// conversations and their messages, reasoning traces, steps and tool calls,
// entities with their aliases, relationships and feedback, and skills. The
// ontology, settings, members and API keys stay. NAMS requires the
// memory:write and entities:write scopes.
//
// NAMS deletes in batches and answers incomplete when it runs out of time, so
// ClearAllData sends the call again until NAMS answers deleted. Each round
// can take up to about a minute, so on REST its request times out after a
// minute, or after the WithTimeout timeout when that is longer.
func (c *Client) ClearAllData(ctx context.Context) error {
	for {
		var reply struct {
			Status string `json:"status"`
		}
		if err := c.transport.Call(ctx, "clear_all_data", nil, &reply); err != nil {
			return err
		}
		if reply.Status != "incomplete" {
			return nil
		}
	}
}

// DeleteUserMemory deletes everything stored for one user: the conversations
// created with userID, with everything they own, and the entities in that
// user's memory, with their aliases and relationships. Shared entities and
// other users' memory stay. NAMS requires the memory:write and entities:write
// scopes. REST only: on the bridge transport it fails with
// *NotSupportedError, and a blank userID fails with *ValidationError, both
// before any request.
//
// NAMS deletes in batches and answers incomplete when it runs out of time, so
// DeleteUserMemory sends the call again until NAMS answers deleted, and the
// result counts what every call deleted. Each round can take up to about a
// minute, so its request times out after a minute, or after the WithTimeout
// timeout when that is longer.
func (c *Client) DeleteUserMemory(ctx context.Context, userID string) (*UserMemoryDeletion, error) {
	params := map[string]any{}
	if err := WithUserID(userID).scope().addTo("delete_user_memory", params); err != nil {
		return nil, err
	}
	total := UserMemoryDeletion{UserID: userID}
	for {
		var reply struct {
			UserID  string           `json:"user_id"`
			Status  string           `json:"status"`
			Deleted UserMemoryCounts `json:"deleted"`
		}
		if err := c.transport.Call(ctx, "delete_user_memory", params, &reply); err != nil {
			return nil, err
		}
		if reply.UserID != "" {
			total.UserID = reply.UserID
		}
		total.Deleted = total.Deleted.plus(reply.Deleted)
		if reply.Status != "incomplete" {
			return &total, nil
		}
	}
}

func (c UserMemoryCounts) plus(d UserMemoryCounts) UserMemoryCounts {
	return UserMemoryCounts{
		Conversations:   c.Conversations + d.Conversations,
		Messages:        c.Messages + d.Messages,
		Entities:        c.Entities + d.Entities,
		Relationships:   c.Relationships + d.Relationships,
		Aliases:         c.Aliases + d.Aliases,
		Observations:    c.Observations + d.Observations,
		Reflections:     c.Reflections + d.Reflections,
		ReasoningTraces: c.ReasoningTraces + d.ReasoningTraces,
		AgentSteps:      c.AgentSteps + d.AgentSteps,
		ToolCalls:       c.ToolCalls + d.ToolCalls,
	}
}
