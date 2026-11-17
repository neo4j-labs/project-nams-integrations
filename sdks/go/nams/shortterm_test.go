//go:build bridge

package nams_test

import (
	"context"
	"fmt"
	"os"
	"strings"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

// Short-term memory over the bridge transport, against a TCK bridge server
// at MEMORY_ENDPOINT (default http://localhost:3001).

const (
	sessionA = "tck-session-alpha"
	sessionB = "tck-session-beta"
	sessionC = "tck-session-gamma"
)

// newBridgeClient returns a bridge client whose three test sessions are empty.
func newBridgeClient(t *testing.T) *nams.Client {
	t.Helper()
	endpoint := os.Getenv("MEMORY_ENDPOINT")
	if endpoint == "" {
		endpoint = "http://localhost:3001"
	}
	c, err := nams.New(nams.WithEndpoint(endpoint))
	require.NoError(t, err)
	return c
}

// clean empties the three test sessions.
func clean(t *testing.T, c *nams.Client) {
	t.Helper()
	for _, session := range []string{sessionA, sessionB, sessionC} {
		require.NoError(t, c.ShortTerm.ClearSession(context.Background(), session))
	}
}

// add adds a user message with each content to session, and returns them.
func add(t *testing.T, c *nams.Client, session string, contents ...string) []*nams.Message {
	t.Helper()
	added := make([]*nams.Message, 0, len(contents))
	for _, content := range contents {
		msg, err := c.ShortTerm.AddMessage(context.Background(), session, nams.RoleUser, content)
		require.NoError(t, err)
		added = append(added, msg)
	}
	return added
}

// messages returns the messages of session.
func messages(t *testing.T, c *nams.Client, session string, opts ...func(*nams.GetConversationParams)) []nams.Message {
	t.Helper()
	conv, err := c.ShortTerm.GetConversation(context.Background(), session, opts...)
	require.NoError(t, err)
	return conv.Messages
}

func contentsOf(msgs []nams.Message) []string {
	out := make([]string, 0, len(msgs))
	for _, m := range msgs {
		out = append(out, m.Content)
	}
	return out
}

func deleteMessage(t *testing.T, c *nams.Client, id string) bool {
	t.Helper()
	deleted, err := c.ShortTerm.DeleteMessage(context.Background(), id)
	require.NoError(t, err)
	return deleted
}

func TestAddMessage(t *testing.T) {
	c := newBridgeClient(t)
	ctx := context.Background()

	t.Run("SPEC-2.1.1 returns valid message", func(t *testing.T) {
		clean(t, c)
		msg, err := c.ShortTerm.AddMessage(ctx, sessionA, nams.RoleUser, "Hello, world!")
		require.NoError(t, err)
		assert.NotEmpty(t, msg.ID)
		assert.Equal(t, nams.RoleUser, msg.Role)
		assert.Equal(t, "Hello, world!", msg.Content)
	})

	roles := map[string]nams.MessageRole{
		"SPEC-2.1.2 user role":      nams.RoleUser,
		"SPEC-2.1.3 assistant role": nams.RoleAssistant,
		"SPEC-2.1.4 system role":    nams.RoleSystem,
	}
	for name, role := range roles {
		t.Run(name, func(t *testing.T) {
			clean(t, c)
			msg, err := c.ShortTerm.AddMessage(ctx, sessionA, role, string(role)+" message")
			require.NoError(t, err)
			assert.Equal(t, role, msg.Role)
		})
	}

	t.Run("SPEC-2.1.5 preserves metadata", func(t *testing.T) {
		clean(t, c)
		meta := map[string]any{"source": "test", "priority": "high"}
		msg, err := c.ShortTerm.AddMessage(ctx, sessionA, nams.RoleUser, "With meta", nams.WithMetadata(meta))
		require.NoError(t, err)
		assert.Equal(t, "test", msg.Metadata["source"])
		assert.Equal(t, "high", msg.Metadata["priority"])
	})

	t.Run("SPEC-2.1.6 creates conversation on first call", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "First message")
		conv, err := c.ShortTerm.GetConversation(ctx, sessionA)
		require.NoError(t, err)
		assert.Equal(t, sessionA, conv.SessionID)
		assert.Len(t, conv.Messages, 1)
	})

	contents := map[string]string{
		"SPEC-2.1.7 empty content":          "",
		"SPEC-2.1.8 long content 10K chars": strings.Repeat("x", 10000),
		"SPEC-2.1.9 unicode content":        "Hello 世界 🌍 éèê üöä ☃️ ❤️‍🔥",
		"SPEC-2.1.10 special characters":    "Line1\nLine2\tTabbed \"quoted\" 'single' back\\slash",
	}
	for name, content := range contents {
		t.Run(name, func(t *testing.T) {
			clean(t, c)
			assert.Equal(t, content, add(t, c, sessionA, content)[0].Content)
		})
	}

	t.Run("SPEC-2.1.16 50 rapid messages ordered", func(t *testing.T) {
		clean(t, c)
		want := make([]string, 0, 50)
		for i := range 50 {
			want = append(want, fmt.Sprintf("Rapid message %d", i))
		}
		add(t, c, sessionA, want...)
		assert.Equal(t, want, contentsOf(messages(t, c, sessionA)))
	})
}

func TestGetConversation(t *testing.T) {
	c := newBridgeClient(t)
	ctx := context.Background()

	t.Run("SPEC-2.2.1 insertion order", func(t *testing.T) {
		clean(t, c)
		contents := []string{"Hello", "How are you?", "Fine thanks", "Goodbye", "See you"}
		roles := []nams.MessageRole{nams.RoleUser, nams.RoleAssistant}
		for i, content := range contents {
			_, err := c.ShortTerm.AddMessage(ctx, sessionA, roles[i%2], content)
			require.NoError(t, err)
		}
		assert.Equal(t, contents, contentsOf(messages(t, c, sessionA)))
	})

	limits := map[string]struct {
		added, limit, want int
	}{
		"SPEC-2.2.2 respects limit":      {added: 5, limit: 2, want: 2},
		"SPEC-2.2.5 limit exceeds count": {added: 1, limit: 100, want: 1},
	}
	for name, tc := range limits {
		t.Run(name, func(t *testing.T) {
			clean(t, c)
			for i := range tc.added {
				add(t, c, sessionA, fmt.Sprintf("Msg %d", i))
			}
			assert.Len(t, messages(t, c, sessionA, nams.WithLimit(tc.limit)), tc.want)
		})
	}

	t.Run("SPEC-2.2.3 empty session", func(t *testing.T) {
		clean(t, c)
		assert.Empty(t, messages(t, c, "tck-nonexistent-session"))
	})

	isolation := map[string]map[string]int{
		"SPEC-2.2.4 session isolation":        {sessionA: 2, sessionB: 1},
		"SPEC-2.2.12 three sessions isolated": {sessionA: 1, sessionB: 2, sessionC: 3},
	}
	for name, counts := range isolation {
		t.Run(name, func(t *testing.T) {
			clean(t, c)
			for session, n := range counts {
				for i := range n {
					add(t, c, session, fmt.Sprintf("%s %d", session, i))
				}
			}
			for session, n := range counts {
				assert.Len(t, messages(t, c, session), n, session)
			}
		})
	}

	t.Run("SPEC-2.2.9 preserves roles", func(t *testing.T) {
		clean(t, c)
		roles := []nams.MessageRole{nams.RoleSystem, nams.RoleUser, nams.RoleAssistant}
		for _, role := range roles {
			_, err := c.ShortTerm.AddMessage(ctx, sessionA, role, string(role))
			require.NoError(t, err)
		}
		got := messages(t, c, sessionA)
		require.Len(t, got, len(roles))
		for i, role := range roles {
			assert.Equal(t, role, got[i].Role)
		}
	})
}

func TestSearchMessages(t *testing.T) {
	c := newBridgeClient(t)
	ctx := context.Background()

	t.Run("SPEC-2.3.1 finds relevant", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "I love programming in Python", "The weather is sunny today")
		results, err := c.ShortTerm.SearchMessages(ctx, "Python programming", nams.WithSearchLimit(10), nams.WithThreshold(0.0))
		require.NoError(t, err)
		assert.NotEmpty(t, results)
	})

	t.Run("SPEC-2.3.3 respects limit", func(t *testing.T) {
		clean(t, c)
		for i := range 5 {
			add(t, c, sessionA, fmt.Sprintf("Test message %d", i))
		}
		results, err := c.ShortTerm.SearchMessages(ctx, "Test message", nams.WithSearchLimit(2), nams.WithThreshold(0.0))
		require.NoError(t, err)
		assert.LessOrEqual(t, len(results), 2)
	})

	t.Run("SPEC-2.3.6 empty database", func(t *testing.T) {
		clean(t, c)
		results, err := c.ShortTerm.SearchMessages(ctx, "anything", nams.WithSearchLimit(10), nams.WithThreshold(0.0))
		require.NoError(t, err)
		assert.Empty(t, results)
	})
}

func TestListSessions(t *testing.T) {
	c := newBridgeClient(t)
	ctx := context.Background()

	sessionIDs := func(t *testing.T, opts ...func(*nams.ListSessionsParams)) map[string]int {
		t.Helper()
		sessions, err := c.ShortTerm.ListSessions(ctx, opts...)
		require.NoError(t, err)
		counts := make(map[string]int, len(sessions))
		for _, s := range sessions {
			counts[s.SessionID] = s.MessageCount
		}
		return counts
	}

	t.Run("SPEC-2.4.1 returns all sessions", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "Alpha")
		add(t, c, sessionB, "Beta")
		listed := sessionIDs(t)
		assert.Contains(t, listed, sessionA)
		assert.Contains(t, listed, sessionB)
	})

	t.Run("SPEC-2.4.2 message counts", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "One", "Two", "Three")
		listed := sessionIDs(t)
		require.Contains(t, listed, sessionA)
		assert.Equal(t, 3, listed[sessionA])
	})

	t.Run("SPEC-2.4.3 empty", func(t *testing.T) {
		clean(t, c)
		assert.Empty(t, sessionIDs(t))
	})

	t.Run("SPEC-2.4.5 respects limit", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "Alpha")
		add(t, c, sessionB, "Beta")
		add(t, c, sessionC, "Gamma")
		assert.LessOrEqual(t, len(sessionIDs(t, nams.WithListLimit(2))), 2)
	})
}

func TestDeleteMessage(t *testing.T) {
	c := newBridgeClient(t)

	t.Run("SPEC-2.5.1 returns true", func(t *testing.T) {
		clean(t, c)
		assert.True(t, deleteMessage(t, c, add(t, c, sessionA, "Delete me")[0].ID))
	})

	t.Run("SPEC-2.5.2 removes from conversation", func(t *testing.T) {
		clean(t, c)
		added := add(t, c, sessionA, "Keep", "Delete")
		deleteMessage(t, c, added[1].ID)
		left := messages(t, c, sessionA)
		require.Len(t, left, 1)
		assert.Equal(t, added[0].ID, left[0].ID)
	})

	positions := map[string]struct {
		contents []string
		deleted  int
		want     []string
	}{
		"SPEC-2.5.4 preserves order":                     {[]string{"First", "Second", "Third", "Fourth"}, 1, []string{"First", "Third", "Fourth"}},
		"SPEC-2.5.5 delete first":                        {[]string{"First", "Second", "Third"}, 0, []string{"Second", "Third"}},
		"SPEC-2.5.6 delete last":                         {[]string{"First", "Second", "Third"}, 2, []string{"First", "Second"}},
		"SPEC-2.7.5 chain integrity after middle delete": {[]string{"A", "B", "C", "D", "E"}, 2, []string{"A", "B", "D", "E"}},
	}
	for name, tc := range positions {
		t.Run(name, func(t *testing.T) {
			clean(t, c)
			added := add(t, c, sessionA, tc.contents...)
			deleteMessage(t, c, added[tc.deleted].ID)
			assert.Equal(t, tc.want, contentsOf(messages(t, c, sessionA)))
		})
	}

	t.Run("SPEC-2.5.8 delete all one by one", func(t *testing.T) {
		clean(t, c)
		for _, msg := range add(t, c, sessionA, "One", "Two", "Three") {
			assert.Truef(t, deleteMessage(t, c, msg.ID), "delete %s", msg.ID)
		}
		assert.Empty(t, messages(t, c, sessionA))
	})

	t.Run("SPEC-2.5.9 second delete returns false", func(t *testing.T) {
		clean(t, c)
		id := add(t, c, sessionA, "Once")[0].ID
		require.True(t, deleteMessage(t, c, id), "first delete")
		assert.False(t, deleteMessage(t, c, id), "second delete")
	})
}

func TestClearSession(t *testing.T) {
	c := newBridgeClient(t)
	ctx := context.Background()

	t.Run("SPEC-2.6.1 removes all messages", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "One", "Two")
		require.NoError(t, c.ShortTerm.ClearSession(ctx, sessionA))
		assert.Empty(t, messages(t, c, sessionA))
	})

	t.Run("SPEC-2.6.2 preserves other sessions", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "Alpha")
		add(t, c, sessionB, "Beta")
		require.NoError(t, c.ShortTerm.ClearSession(ctx, sessionA))
		assert.Equal(t, []string{"Beta"}, contentsOf(messages(t, c, sessionB)))
	})

	idempotent := map[string][]string{
		"SPEC-2.6.3 idempotent on empty":      nil,
		"SPEC-2.8.3 clear_session idempotent": {"Data"},
	}
	for name, contents := range idempotent {
		t.Run(name, func(t *testing.T) {
			clean(t, c)
			add(t, c, sessionA, contents...)
			require.NoError(t, c.ShortTerm.ClearSession(ctx, sessionA))
			require.NoError(t, c.ShortTerm.ClearSession(ctx, sessionA))
			assert.Empty(t, messages(t, c, sessionA))
		})
	}

	t.Run("SPEC-2.6.4 accepts messages after clear", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "Before")
		require.NoError(t, c.ShortTerm.ClearSession(ctx, sessionA))
		add(t, c, sessionA, "After")
		assert.Equal(t, []string{"After"}, contentsOf(messages(t, c, sessionA)))
	})

	t.Run("SPEC-2.6.5 selective clear of three sessions", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "Alpha")
		add(t, c, sessionB, "Beta")
		add(t, c, sessionC, "Gamma")
		require.NoError(t, c.ShortTerm.ClearSession(ctx, sessionB))
		assert.Len(t, messages(t, c, sessionA), 1)
		assert.Empty(t, messages(t, c, sessionB))
		assert.Len(t, messages(t, c, sessionC), 1)
	})
}

func TestMessageChainStructure(t *testing.T) {
	c := newBridgeClient(t)
	ctx := context.Background()

	t.Run("SPEC-2.7.1 insertion order", func(t *testing.T) {
		clean(t, c)
		contents := []string{"First", "Second", "Third", "Fourth", "Fifth"}
		add(t, c, sessionA, contents...)
		assert.Equal(t, contents, contentsOf(messages(t, c, sessionA)))
	})

	t.Run("SPEC-2.7.7 mixed roles maintain order", func(t *testing.T) {
		clean(t, c)
		sequence := []struct {
			role    nams.MessageRole
			content string
		}{
			{nams.RoleSystem, "You are helpful"},
			{nams.RoleUser, "Hello"},
			{nams.RoleAssistant, "Hi there"},
			{nams.RoleUser, "How are you?"},
			{nams.RoleAssistant, "I'm doing well"},
		}
		for _, s := range sequence {
			_, err := c.ShortTerm.AddMessage(ctx, sessionA, s.role, s.content)
			require.NoError(t, err)
		}
		got := messages(t, c, sessionA)
		require.Len(t, got, len(sequence))
		for i, s := range sequence {
			assert.Equal(t, s.role, got[i].Role)
			assert.Equal(t, s.content, got[i].Content)
		}
	})
}

func TestIdempotency(t *testing.T) {
	c := newBridgeClient(t)

	t.Run("SPEC-2.8.1 unique IDs", func(t *testing.T) {
		clean(t, c)
		added := add(t, c, sessionA, "Same", "Same")
		assert.NotEqual(t, added[0].ID, added[1].ID)
	})

	t.Run("SPEC-2.8.2 duplicate content stored separately", func(t *testing.T) {
		clean(t, c)
		add(t, c, sessionA, "Dup", "Dup", "Dup")
		assert.Len(t, messages(t, c, sessionA), 3)
	})
}
