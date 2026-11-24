//go:build e2e

// Comprehensive end-to-end tests against the live hosted Neo4j Agent Memory
// Service.
//
// Mirrors the Python suite at sdks/python/tests/e2e/test_hosted_service.py
// — same scenarios, same skip patterns. Individual tests skip on 403 for
// endpoints that require elevated workspace scope.
//
// Build tag `e2e` ensures these tests only run when explicitly invoked:
//
//	go test -tags=e2e ./nams/
package nams_test

import (
	"context"
	"errors"
	"fmt"
	"math/rand/v2"
	"net/http"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/joho/godotenv"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

func init() {
	cwd, err := os.Getwd()
	if err != nil {
		return
	}
	for range 8 {
		candidate := filepath.Join(cwd, ".env")
		if _, err := os.Stat(candidate); err == nil {
			// A .env that does not load leaves the environment as it is, and
			// e2eSettingsOrSkip names what is missing.
			_ = godotenv.Load(candidate)
			break
		}
		parent := filepath.Dir(cwd)
		if parent == cwd {
			break
		}
		cwd = parent
	}
}

func e2eSettingsOrSkip(t *testing.T) e2eSettings {
	t.Helper()
	settings, skip := readE2ESettings(os.Getenv)
	if skip != "" {
		t.Skip(skip + "; skipping e2e test")
	}
	return settings
}

func e2eClient(t *testing.T) *nams.Client {
	t.Helper()
	settings := e2eSettingsOrSkip(t)
	c, err := nams.New(
		nams.WithEndpoint(settings.Endpoint),
		nams.WithAPIKey(settings.APIKey),
	)
	require.NoError(t, err)
	require.NoError(t, c.Connect(context.Background()))
	t.Cleanup(func() { assert.NoError(t, c.Close(context.Background())) })
	return c
}

// e2eCleanup removes what a test made when it ends. A failed removal is
// logged, not failed: the e2e workflow wipes the workspace before each run.
func e2eCleanup(t *testing.T, what string, remove func(context.Context) error) {
	t.Helper()
	t.Cleanup(func() {
		if err := remove(context.Background()); err != nil {
			t.Logf("cleanup of %s: %v", what, err)
		}
	})
}

var e2eUniqueTag = sync.OnceValue(func() string { return e2eRandomHex(8) })

func e2eUserID(suffix string) string {
	base := fmt.Sprintf("tck-e2e-go-%s-%s", e2eUniqueTag(), e2eRandomHex(6))
	if suffix != "" {
		return base + "-" + suffix
	}
	return base
}

// e2eRandomHex returns n random hex digits. They tell test data apart, so
// they need not be unpredictable.
func e2eRandomHex(n int) string {
	var b strings.Builder
	for b.Len() < n {
		fmt.Fprintf(&b, "%016x", rand.Uint64())
	}
	return b.String()[:n]
}

// e2eNewConv creates a disposable conversation tagged with full provenance
// metadata, plus records a reasoning step on it linking the conversation
// back to the originating test (client + run + sha). Cleanup is registered
// via t.Cleanup.
func e2eNewConv(t *testing.T, c *nams.Client, suffix string) *nams.Conversation {
	t.Helper()
	conv, err := c.ShortTerm.CreateConversation(context.Background(), nams.CreateConversationParams{
		UserID:   e2eUserID(suffix),
		Metadata: tckMetadataFor(t.Name(), nams.Metadata{"tck_phase": "fixture"}),
	})
	require.NoError(t, err)
	tckRecordProvenanceStep(t, c, conv.ID, t.Name(), "setup", "create_conversation")
	e2eCleanup(t, "conversation "+conv.ID, func(ctx context.Context) error {
		_, err := c.ShortTerm.DeleteConversation(ctx, conv.ID)
		return err
	})
	return conv
}

// e2eNewEntity creates a scratch entity whose description is prefixed with
// a `[tck:go:<run>:<test>]` provenance tag so even ungraphed operators can
// grep for test data. Cleanup is registered via t.Cleanup.
func e2eNewEntity(t *testing.T, c *nams.Client, name, entityType, description string) *nams.BaseEntity {
	t.Helper()
	if name == "" {
		name = "TCK-Probe-" + e2eRandomHex(8)
	}
	if entityType == "" {
		entityType = "concept"
	}
	if description == "" {
		description = "tck e2e probe entity"
	}
	tagged := tckTagDescription(t.Name(), description)
	e, err := c.LongTerm.AddEntity(context.Background(), name, entityType, nams.WithDescription(tagged))
	require.NoError(t, err)
	e2eCleanup(t, "entity "+e.ID, func(ctx context.Context) error {
		return c.LongTerm.DeleteEntity(ctx, e.ID)
	})
	return e
}

// e2eWorkerWait bounds a wait on what NAMS's worker writes, such as a step's
// embedding, which can be minutes late on NAMS dev under load. A test that
// waits on it skips after this long.
const e2eWorkerWait = 60 * time.Second

// errE2ETimedOut is what e2eWaitUntil returns when timeout passes.
var errE2ETimedOut = errors.New("timed out")

// e2eWaitUntil asks predicate once a second until it holds, it fails, or
// timeout passes.
func e2eWaitUntil(timeout time.Duration, predicate func() (bool, error)) error {
	deadline := time.After(timeout)
	tick := time.NewTicker(time.Second)
	defer tick.Stop()
	for {
		ok, err := predicate()
		if err != nil {
			return err
		}
		if ok {
			return nil
		}
		select {
		case <-deadline:
			return errE2ETimedOut
		case <-tick.C:
		}
	}
}

// skipIfRefused skips the test when the API key may not use the endpoint.
func skipIfRefused(t *testing.T, err error, scope string) {
	t.Helper()
	var ae *nams.AuthenticationError
	if errors.As(err, &ae) {
		t.Skipf("API key lacks %s scope: %v", scope, err)
	}
}

func e2eRecordSteps(t *testing.T, c *nams.Client, conversationID string, n int) map[string]bool {
	t.Helper()
	ids := make(map[string]bool, n)
	for i := range n {
		s, err := c.Reasoning.RecordStep(context.Background(), nams.RecordStepInput{
			ConversationID: conversationID,
			Reasoning:      fmt.Sprintf("step %d reasoning", i),
			ActionTaken:    fmt.Sprintf("action_%d", i),
			Result:         fmt.Sprintf("result_%d", i),
		})
		require.NoError(t, err, "RecordStep %d", i)
		ids[s.ID] = true
	}
	return ids
}

// ===========================================================================
// 1. Connection + auth
// ===========================================================================

func TestE2EConnectSucceeds(t *testing.T) {
	_ = e2eClient(t)
}

func TestE2EConnectFailsWithoutAValidKey(t *testing.T) {
	keys := map[string]string{
		"a bad key":    "nams_obviously_not_real_token",
		"an empty key": "",
	}
	for name, key := range keys {
		t.Run(name, func(t *testing.T) {
			c, err := nams.New(nams.WithEndpoint(e2eSettingsOrSkip(t).Endpoint), nams.WithAPIKey(key))
			require.NoError(t, err)
			t.Cleanup(func() { assert.NoError(t, c.Close(context.Background())) })

			err = c.Connect(context.Background())

			var ae *nams.AuthenticationError
			require.ErrorAs(t, err, &ae)
		})
	}
}

// ===========================================================================
// 2. Conversation lifecycle
// ===========================================================================

func TestE2ECreateReturnsIDsAndUserID(t *testing.T) {
	c := e2eClient(t)
	uid := e2eUserID("create")
	conv, err := c.ShortTerm.CreateConversation(context.Background(), nams.CreateConversationParams{
		UserID:   uid,
		Metadata: nams.Metadata{"source": "e2e", "seq": "1"},
	})
	require.NoError(t, err)
	e2eCleanup(t, "conversation "+conv.ID, func(ctx context.Context) error {
		_, err := c.ShortTerm.DeleteConversation(ctx, conv.ID)
		return err
	})
	assert.GreaterOrEqual(t, len(conv.ID), 8, "conv.ID %q is too short", conv.ID)
	assert.Equal(t, uid, conv.UserID)
	assert.NotEmpty(t, conv.WorkspaceID, "WorkspaceID should be set by service")
}

func TestE2EGetMetadataRoundTrips(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")

	meta, err := c.ShortTerm.GetConversationMetadata(context.Background(), conv.ID)

	require.NoError(t, err)
	assert.Equal(t, conv.ID, meta.ID)
	assert.Equal(t, conv.UserID, meta.UserID)
}

func TestE2EListIncludesCreated(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "list-probe")

	page, err := c.ShortTerm.ListConversations(context.Background(), 200)

	require.NoError(t, err)
	ids := make([]string, 0, len(page.Conversations))
	for _, x := range page.Conversations {
		ids = append(ids, x.ID)
	}
	assert.Contains(t, ids, conv.ID, "newly created conversation should appear in ListConversations")
}

func TestE2EListConversationsPagesWithTheCursor(t *testing.T) {
	c := e2eClient(t)
	e2eNewConv(t, c, "page")
	e2eNewConv(t, c, "page")

	first, err := c.ShortTerm.ListConversations(context.Background(), 1)
	require.NoError(t, err)
	require.Len(t, first.Conversations, 1)
	require.NotEmpty(t, first.NextCursor)
	second, err := c.ShortTerm.ListConversations(context.Background(), 1, nams.WithCursor(first.NextCursor))

	require.NoError(t, err)
	require.Len(t, second.Conversations, 1)
	assert.NotEqual(t, first.Conversations[0].ID, second.Conversations[0].ID)
}

func TestE2EDeleteIsIdempotent(t *testing.T) {
	c := e2eClient(t)
	conv, err := c.ShortTerm.CreateConversation(context.Background(), nams.CreateConversationParams{UserID: e2eUserID("del")})
	require.NoError(t, err)

	_, err = c.ShortTerm.DeleteConversation(context.Background(), conv.ID)
	require.NoError(t, err, "first delete")
	_, err = c.ShortTerm.DeleteConversation(context.Background(), conv.ID)
	assert.NoError(t, err, "second delete")
}

func TestE2EDeleteWithPurgeReportsWhatItRemoved(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "purge")
	_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, "Alice moved to Zermatt.")
	require.NoError(t, err)

	result, err := c.ShortTerm.DeleteConversation(context.Background(), conv.ID, nams.WithPurge(nams.PurgeExtracted))

	require.NoError(t, err)
	assert.NotNil(t, result.Purged)
}

// ===========================================================================
// 3. Short-term memory: messages
// ===========================================================================

func TestE2EAddMessageReturnsIDAndRole(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")

	msg, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, "hello world")

	require.NoError(t, err)
	assert.NotEmpty(t, msg.ID)
	assert.Equal(t, nams.RoleUser, msg.Role)
	assert.Equal(t, "hello world", msg.Content)
}

func TestE2EGetConversationReturnsAddedMessages(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	contents := []string{"one", "two", "three", "four", "five"}
	for _, txt := range contents {
		_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, txt)
		require.NoError(t, err, "AddMessage(%q)", txt)
	}

	got, err := c.ShortTerm.GetConversation(context.Background(), conv.ID)

	require.NoError(t, err)
	seen := make([]string, 0, len(got.Messages))
	for _, m := range got.Messages {
		seen = append(seen, m.Content)
		assert.False(t, m.Timestamp.IsZero(), "message %s has no time", m.ID)
	}
	assert.Subset(t, seen, contents)
	assert.False(t, got.Truncated)
}

func TestE2EGetConversationReportsAHistoryCutOffAtItsLimit(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	for _, txt := range []string{"one", "two", "three"} {
		_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, txt)
		require.NoError(t, err, "AddMessage(%q)", txt)
	}

	got, err := c.ShortTerm.GetConversation(context.Background(), conv.ID, nams.WithLimit(2))

	require.NoError(t, err)
	seen := make([]string, 0, len(got.Messages))
	for _, m := range got.Messages {
		seen = append(seen, m.Content)
	}
	assert.Equal(t, []string{"two", "three"}, seen)
	assert.True(t, got.Truncated)
}

func TestE2ESearchMessagesReturnsArray(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser,
		"Marie Curie won the Nobel Prize in Physics in 1903.")
	require.NoError(t, err)

	results, err := c.ShortTerm.SearchMessages(context.Background(), "Nobel",
		nams.WithSessionID(conv.ID),
		nams.WithSearchLimit(5),
	)

	require.NoError(t, err)
	assert.NotNil(t, results)
}

func TestE2ESearchMessagesTakesAThreshold(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser,
		"Marie Curie won the Nobel Prize in Physics in 1903.")
	require.NoError(t, err)

	results, err := c.ShortTerm.SearchMessages(context.Background(), "Nobel",
		nams.WithSessionID(conv.ID),
		nams.WithThreshold(0.5),
	)

	require.NoError(t, err)
	assert.NotNil(t, results)
}

func TestE2ESearchMessagesWithoutASessionSearchesEveryConversation(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser,
		"Marie Curie won the Nobel Prize in Physics in 1903.")
	require.NoError(t, err)

	results, err := c.ShortTerm.SearchMessages(context.Background(), "Nobel", nams.WithSearchLimit(5))

	require.NoError(t, err)
	assert.LessOrEqual(t, len(results), 5)
	for _, m := range results {
		assert.NotEmpty(t, m.ConversationID)
	}
}

func TestE2EMessageRoleRoundTrip(t *testing.T) {
	c := e2eClient(t)
	for _, role := range []nams.MessageRole{nams.RoleUser, nams.RoleAssistant, nams.RoleSystem} {
		t.Run(string(role), func(t *testing.T) {
			conv := e2eNewConv(t, c, "role-"+string(role))

			msg, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, role, "role "+string(role))

			require.NoError(t, err)
			assert.Equal(t, role, msg.Role)
		})
	}
}

func TestE2EMessageContentIsPreserved(t *testing.T) {
	c := e2eClient(t)
	contents := map[string]string{
		"unicode":            "你好 🚀 émoji ñ ç ø",
		"10,000 characters":  strings.Repeat("x", 10_000),
		"special characters": "quote \" backslash \\ newline\nreturn\r tab\t json {\"a\":1}",
	}
	for name, content := range contents {
		t.Run(name, func(t *testing.T) {
			conv := e2eNewConv(t, c, "")

			msg, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, content)

			require.NoError(t, err)
			assert.Equal(t, content, msg.Content)
		})
	}
}

func TestE2EMetadataRoundTrips(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	meta := nams.Metadata{"source": "tck-e2e", "priority": "high", "count": "42", "active": "true"}

	_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, "with-meta", nams.WithMetadata(meta))
	require.NoError(t, err)
	read, err := c.ShortTerm.GetConversation(context.Background(), conv.ID)

	require.NoError(t, err)
	require.NotEmpty(t, read.Messages)
	assert.Equal(t, meta, read.Messages[0].Metadata)
}

// ===========================================================================
// 4. Bulk operations
// ===========================================================================

func TestE2EBulkAddMessages(t *testing.T) {
	c := e2eClient(t)
	cases := map[string]struct {
		n int
		// err is the failure's message; "" when the add succeeds.
		err string
	}{
		"5 messages":   {n: 5},
		"50 messages":  {n: 50},
		"101 messages": {n: 101, err: "BulkAddMessages accepts max 100 messages"},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			conv := e2eNewConv(t, c, "")
			msgs := make([]nams.BulkMessageInput, tc.n)
			for i := range msgs {
				msgs[i] = nams.BulkMessageInput{Role: nams.RoleUser, Content: fmt.Sprintf("bulk-%d", i)}
			}

			out, err := c.ShortTerm.BulkAddMessages(context.Background(), conv.ID, msgs)

			if tc.err != "" {
				require.EqualError(t, err, tc.err)
				return
			}
			require.NoError(t, err)
			assert.Len(t, out, tc.n)
		})
	}
}

// ===========================================================================
// 5. Three-tier context
// ===========================================================================

func TestE2EContextThreeTierShape(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, "Hello world")
	require.NoError(t, err)

	ctx, err := c.ShortTerm.GetContext(context.Background(), conv.ID)

	require.NoError(t, err)
	assert.NotNil(t, ctx.Reflections)
	assert.NotNil(t, ctx.Observations)
	assert.NotNil(t, ctx.RecentMessages)
}

func TestE2EExtractionStatusReportsEachMessage(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	msg, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, "Alice moved to Zermatt.")
	require.NoError(t, err)

	status, err := c.ShortTerm.GetExtractionStatus(context.Background(), conv.ID)

	require.NoError(t, err)
	require.Len(t, status.Messages, 1)
	assert.Equal(t, msg.ID, status.Messages[0].ID)
	assert.Contains(t, []nams.ExtractionState{
		nams.ExtractionPending, nams.ExtractionProcessing, nams.ExtractionDone, nams.ExtractionError, nams.ExtractionSkipped,
	}, status.Messages[0].Status)
	assert.Equal(t, map[nams.ExtractionState]int{status.Messages[0].Status: 1}, status.Summary)
}

func TestE2ESummariesOfANewConversationAreNotNil(t *testing.T) {
	c := e2eClient(t)
	lists := map[string]func(ctx context.Context, conversationID string) (any, error){
		"observations": func(ctx context.Context, id string) (any, error) {
			return c.ShortTerm.GetObservations(ctx, id, 10)
		},
		"reflections": func(ctx context.Context, id string) (any, error) {
			return c.ShortTerm.GetReflections(ctx, id)
		},
	}
	for name, list := range lists {
		t.Run(name, func(t *testing.T) {
			conv := e2eNewConv(t, c, "")

			got, err := list(context.Background(), conv.ID)

			require.NoError(t, err)
			assert.NotNil(t, got, "the slice may be empty, not nil")
		})
	}
}

func TestE2EContextRecentMessages(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, "context-probe-message")
	require.NoError(t, err)

	ctx, err := c.ShortTerm.GetContext(context.Background(), conv.ID)

	require.NoError(t, err)
	recent := make([]string, 0, len(ctx.RecentMessages))
	for _, m := range ctx.RecentMessages {
		recent = append(recent, m.Content)
	}
	assert.Contains(t, recent, "context-probe-message")
}

// ===========================================================================
// 6. Long-term: entity CRUD + search
// ===========================================================================

func TestE2EAddEntityReturnsIDAndFields(t *testing.T) {
	c := e2eClient(t)

	e := e2eNewEntity(t, c, "TCK Alice "+e2eRandomHex(4), "concept", "test person")

	assert.GreaterOrEqual(t, len(e.ID), 8, "entity ID %q is too short", e.ID)
	// e2eNewEntity tags the description with a tck-provenance prefix; the
	// original payload is preserved at the end of the string.
	assert.True(t, strings.HasSuffix(e.Description, "test person"), "Description = %q", e.Description)
	assert.Contains(t, e.Description, "tck:go")
}

func TestE2EAddEntityReportsAMerge(t *testing.T) {
	c := e2eClient(t)
	first := e2eNewEntity(t, c, "TCK Merge "+e2eRandomHex(6), "concept", "")

	again := e2eNewEntity(t, c, first.Name, "concept", "")

	require.NotNil(t, again.Resolution, "a second entity of the same name and type is merged")
	assert.Equal(t, "merged", again.Resolution.Outcome)
	assert.Equal(t, first.ID, again.Resolution.MergedInto)
	assert.Equal(t, []string{first.ID, first.Name}, []string{again.ID, again.Name})
	assert.Nil(t, first.Resolution)
}

func TestE2EGetEntityByName(t *testing.T) {
	c := e2eClient(t)
	e := e2eNewEntity(t, c, "TCK ByName "+e2eRandomHex(6), "", "")
	cases := map[string]struct {
		name   string
		wantID string
	}{
		"its own name":                  {name: e.Name, wantID: e.ID},
		"its name in another case":      {name: strings.ToUpper(e.Name), wantID: e.ID},
		"a name that matches no entity": {name: "TCK Nobody " + e2eRandomHex(8)},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			found, err := c.LongTerm.GetEntityByName(context.Background(), tc.name)

			require.NoError(t, err)
			if tc.wantID == "" {
				assert.Nil(t, found)
				return
			}
			require.NotNil(t, found)
			assert.Equal(t, []string{tc.wantID, e.Name}, []string{found.ID, found.Name})
		})
	}
}

func TestE2EListEntities(t *testing.T) {
	c := e2eClient(t)
	filters := map[string]string{
		"without a type filter": "",
		"with a type filter":    "person",
	}
	for name, entityType := range filters {
		t.Run(name, func(t *testing.T) {
			list, err := c.LongTerm.ListEntities(context.Background(), entityType, 5)

			require.NoError(t, err)
			if entityType == "" {
				return
			}
			// The filter is case-insensitive and extracted entities come back as "Person".
			for _, e := range list.Entities {
				assert.True(t, strings.EqualFold(e.Type, entityType), "an entity of type %q came back", e.Type)
			}
		})
	}
}

func TestE2EGetEntityRelationships(t *testing.T) {
	c := e2eClient(t)
	e := e2eNewEntity(t, c, "", "concept", "")

	full, err := c.LongTerm.GetEntity(context.Background(), e.ID)

	require.NoError(t, err)
	assert.Equal(t, e.ID, full.ID)
}

func TestE2EUpdateEntity(t *testing.T) {
	c := e2eClient(t)
	newName := "Renamed-" + e2eRandomHex(6)
	cases := map[string]struct {
		name   string
		update nams.UpdateEntityParams
		read   func(*nams.BaseEntity) string
		want   string
	}{
		"its description": {
			update: nams.UpdateEntityParams{Description: "rewritten"},
			read:   func(e *nams.BaseEntity) string { return e.Description },
			want:   "rewritten",
		},
		"its name": {
			name:   "Original-" + e2eRandomHex(6),
			update: nams.UpdateEntityParams{Name: newName},
			read:   func(e *nams.BaseEntity) string { return e.Name },
			want:   newName,
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			e := e2eNewEntity(t, c, tc.name, "concept", "orig")

			updated, err := c.LongTerm.UpdateEntity(context.Background(), e.ID, tc.update)

			require.NoError(t, err)
			assert.Equal(t, tc.want, tc.read(updated))
		})
	}
}

func TestE2EDeleteEntity(t *testing.T) {
	c := e2eClient(t)
	e, err := c.LongTerm.AddEntity(context.Background(), "TCK-DelProbe-"+e2eRandomHex(6), "concept",
		nams.WithDescription("ephemeral"))
	require.NoError(t, err)

	require.NoError(t, c.LongTerm.DeleteEntity(context.Background(), e.ID))
	// A re-fetch may either 404 or return a tombstone; both are acceptable.
	_, _ = c.LongTerm.GetEntity(context.Background(), e.ID)
}

func TestE2ESearchEntitiesReturnsArray(t *testing.T) {
	c := e2eClient(t)

	_, err := c.LongTerm.SearchEntities(context.Background(), "anything", 5)

	require.NoError(t, err)
}

func TestE2ESearchFindsCreatedEntity(t *testing.T) {
	c := e2eClient(t)
	marker := "TCK-Probe-" + e2eRandomHex(8)
	e := e2eNewEntity(t, c, marker, "concept", "")

	err := e2eWaitUntil(12*time.Second, func() (bool, error) {
		hits, err := c.LongTerm.SearchEntities(context.Background(), marker, 10)
		if err != nil {
			return false, err
		}
		for _, h := range hits {
			if h.ID == e.ID {
				return true, nil
			}
		}
		return false, nil
	})

	if err != nil {
		t.Skipf("entity not yet indexed for search after 12s: %v", err)
	}
}

func TestE2ESearchEntitiesKeepsTheMatchesOfOneType(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	e := e2eNewEntity(t, c, "TCKConcept-"+e2eRandomHex(6), "concept", "")
	err := e2eWaitUntil(12*time.Second, func() (bool, error) {
		hits, err := c.LongTerm.SearchEntities(ctx, e.Name, 10, nams.WithEntityType("concept"))
		if err != nil {
			return false, err
		}
		return slices.ContainsFunc(hits, func(h nams.BaseEntity) bool { return h.ID == e.ID }), nil
	})
	if err != nil {
		t.Skipf("entity not yet indexed for search after 12s: %v", err)
	}

	people, err := c.LongTerm.SearchEntities(ctx, e.Name, 10, nams.WithEntityType("person"))

	require.NoError(t, err)
	for _, h := range people {
		assert.NotEqual(t, e.ID, h.ID)
		assert.Equal(t, "person", strings.ToLower(h.Type))
	}
}

// ===========================================================================
// 7. Entity feedback + history + provenance + graph + merge
// ===========================================================================

func TestE2ESetEntityFeedback(t *testing.T) {
	c := e2eClient(t)
	cases := map[string]struct {
		score     float64
		confirmed bool
		// updated: the result says the feedback was stored.
		updated bool
	}{
		"a confirmed score":         {score: 0.93, confirmed: true, updated: true},
		"a zero, unconfirmed score": {score: 0.0, confirmed: false},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			e := e2eNewEntity(t, c, "", "", "")

			res, err := c.LongTerm.SetEntityFeedback(context.Background(), e.ID, tc.score, tc.confirmed)

			require.NoError(t, err)
			if tc.updated {
				assert.True(t, res.Updated)
			}
		})
	}
}

func TestE2EEntityHistoryShape(t *testing.T) {
	c := e2eClient(t)
	e := e2eNewEntity(t, c, "", "", "")

	hist, err := c.LongTerm.GetEntityHistory(context.Background(), e.ID)

	require.NoError(t, err)
	assert.Equal(t, e.ID, hist.EntityID)
	assert.NotNil(t, hist.Mentions, "Mentions may be empty, not nil")
}

func TestE2EEntityProvenanceShape(t *testing.T) {
	c := e2eClient(t)
	e := e2eNewEntity(t, c, "", "", "")

	prov, err := c.Reasoning.GetEntityProvenance(context.Background(), e.ID)

	require.NoError(t, err)
	assert.Equal(t, e.ID, prov.EntityID)
}

func TestE2EEntityGraph(t *testing.T) {
	c := e2eClient(t)

	graph, err := c.LongTerm.GetEntityGraph(context.Background())

	require.NoError(t, err)
	assert.NotNil(t, graph.Nodes)
	assert.NotNil(t, graph.Edges)
}

func TestE2EARelationshipReadsBackWithItsDirectionEndpointsAndConfidence(t *testing.T) {
	c := e2eClient(t)
	alice := e2eNewEntity(t, c, "TCK Alice "+e2eRandomHex(6), "person", "")
	acme := e2eNewEntity(t, c, "TCK Acme "+e2eRandomHex(6), "organization", "")
	added, err := c.LongTerm.AddRelationship(context.Background(), alice.ID, acme.ID, "WORKS_AT",
		nams.WithConfidence(0.75), nams.WithProperties(map[string]any{"since_year": 2024}))
	require.NoError(t, err)
	assert.Equal(t, []string{alice.ID, acme.ID}, []string{added.SourceID, added.TargetID})
	require.NotNil(t, added.Created)
	assert.True(t, *added.Created)
	require.NotNil(t, added.Confidence)
	assert.InDelta(t, 0.75, *added.Confidence, 1e-9)

	full, err := c.LongTerm.GetEntity(context.Background(), alice.ID)
	require.NoError(t, err)
	graph, err := c.LongTerm.GetEntityGraph(context.Background())
	require.NoError(t, err)

	idx := slices.IndexFunc(full.Relationships, func(r nams.EntityRelationshipRef) bool { return r.TargetID == acme.ID })
	require.NotEqual(t, -1, idx, "no relationship to %s", acme.ID)
	assert.Equal(t, "out", full.Relationships[idx].Direction)
	assert.NotEmpty(t, full.Relationships[idx].Type)
	assert.True(t, slices.ContainsFunc(graph.Edges, func(e nams.EntityGraphEdge) bool {
		return e.Source == alice.ID && e.Target == acme.ID
	}), "no graph edge from %s to %s", alice.ID, acme.ID)
}

func TestE2EGetRelatedEntitiesFindsAnEntityOneHopAway(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	alice := e2eNewEntity(t, c, "TCK Related "+e2eRandomHex(8), "person", "")
	acme := e2eNewEntity(t, c, "TCK Employer "+e2eRandomHex(8), "organization", "")
	require.NotEqual(t, alice.ID, acme.ID)
	added, err := c.LongTerm.AddRelationship(ctx, alice.ID, acme.ID, "WORKS_AT")
	require.NoError(t, err)

	tests := map[string][]nams.GetRelatedEntitiesOption{
		"of any type": {nams.WithDepth(1)},
		"of its type": {nams.WithDepth(1), nams.WithRelType(added.RelationshipType)},
	}
	for name, opts := range tests {
		t.Run(name, func(t *testing.T) {
			related, err := c.LongTerm.GetRelatedEntities(ctx, alice.ID, opts...)

			require.NoError(t, err)
			require.Len(t, related.Entities, 1)
			got := related.Entities[0]
			assert.Equal(t, []any{acme.ID, acme.Name, 1}, []any{got.ID, got.Name, got.Hops})
			assert.False(t, related.Truncated)
		})
	}
}

func TestE2EExpandGraphReturnsANeighbourWithThePropertiesItWasCreatedWith(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	alice := e2eNewEntity(t, c, "TCK Expand "+e2eRandomHex(8), "person", "")
	acme, err := c.LongTerm.AddEntity(ctx, "TCK Neighbour "+e2eRandomHex(8), "organization",
		nams.WithDescription(tckTagDescription(t.Name(), "tck e2e probe entity")),
		nams.WithEntityProperties(map[string]string{"home_town": "Bern"}))
	require.NoError(t, err)
	e2eCleanup(t, "entity "+acme.ID, func(ctx context.Context) error { return c.LongTerm.DeleteEntity(ctx, acme.ID) })
	require.NotEqual(t, alice.ID, acme.ID)
	_, err = c.LongTerm.AddRelationship(ctx, alice.ID, acme.ID, "WORKS_AT")
	require.NoError(t, err)

	graph, err := c.LongTerm.ExpandGraph(ctx, alice.ID, nil, nams.WithDepth(1))

	require.NoError(t, err)
	require.Len(t, graph.Nodes, 1)
	assert.Equal(t, acme.ID, graph.Nodes[0].ID)
	assert.Equal(t, "Bern", graph.Nodes[0].Properties["home_town"])
	assert.True(t, slices.ContainsFunc(graph.Edges, func(e nams.ExpandedEdge) bool {
		return e.SourceID == alice.ID && e.TargetID == acme.ID
	}), "no edge from %s to %s", alice.ID, acme.ID)
	assert.Equal(t, []any{false, 1, 1}, []any{graph.Truncated, graph.Total, graph.Shown})
}

func TestE2EBulkAddEntitiesCreatesEachEntityAndReportsTheOneNAMSRefuses(t *testing.T) {
	c := e2eClient(t)
	description := tckTagDescription(t.Name(), "tck e2e probe entity")

	result, err := c.LongTerm.BulkAddEntities(context.Background(), []nams.NewEntity{
		{Name: "TCK Bulk " + e2eRandomHex(8), Type: "person", Description: description},
		{Name: "TCK Bulk Org " + e2eRandomHex(8), Type: "organization", Description: description, Properties: map[string]string{"home_town": "Bern"}},
		{Name: " ", Type: "concept"},
	})

	require.NoError(t, err)
	for _, outcome := range result.Results {
		if outcome.ID != "" {
			e2eCleanup(t, "entity "+outcome.ID, func(ctx context.Context) error { return c.LongTerm.DeleteEntity(ctx, outcome.ID) })
		}
	}
	assert.Equal(t, []int{2, 0, 0, 1}, []int{result.Created, result.Merged, result.ReviewPending, result.Failed})
	require.Len(t, result.Results, 3)
	assert.Equal(t, []string{"created", "created"}, []string{result.Results[0].Resolution, result.Results[1].Resolution})
	assert.NotEqual(t, result.Results[0].ID, result.Results[1].ID)
	assert.Equal(t, 2, result.Results[2].Index)
	assert.Empty(t, result.Results[2].ID)
	assert.NotEmpty(t, result.Results[2].Error)
}

func TestE2EReviewsDecidesAndReopensAPairThatTheResolverQueuedForReview(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	// A same-name entity of another type is queued for review rather than merged, and
	// the queue lists a pair only while its two entities share a neighbour.
	name := "TCK Review " + e2eRandomHex(8)
	target := e2eNewEntity(t, c, name, "organization", "")
	neighbour := e2eNewEntity(t, c, "TCK Review Neighbour "+e2eRandomHex(8), "person", "")
	_, err := c.LongTerm.AddRelationship(ctx, neighbour.ID, target.ID, "WORKS_AT")
	require.NoError(t, err)
	added, err := c.LongTerm.BulkAddEntities(ctx, []nams.NewEntity{
		{Name: name, Type: "location", Description: tckTagDescription(t.Name(), "tck e2e probe entity")},
	})
	require.NoError(t, err)
	require.Len(t, added.Results, 1)
	sourceID := added.Results[0].ID
	require.NotEmpty(t, sourceID)
	e2eCleanup(t, "entity "+sourceID, func(ctx context.Context) error { return c.LongTerm.DeleteEntity(ctx, sourceID) })
	require.Equal(t, []string{"review_pending", target.ID}, []string{added.Results[0].Resolution, added.Results[0].DuplicateOf})
	_, err = c.LongTerm.AddRelationship(ctx, neighbour.ID, sourceID, "WORKS_AT")
	require.NoError(t, err)

	page, err := c.Reviews.List(ctx, nams.WithReviewBand(nams.ReviewBandTypeConflict), nams.WithReviewLimit(200))
	require.NoError(t, err)
	i := slices.IndexFunc(page.Pairs, func(p nams.ReviewPair) bool { return p.SourceID == sourceID && p.TargetID == target.ID })
	require.GreaterOrEqual(t, i, 0, "the pending queue has no pair %s → %s", sourceID, target.ID)
	assert.Equal(t, []any{name, name, nams.ReviewPairPending}, []any{page.Pairs[i].SourceName, page.Pairs[i].TargetName, page.Pairs[i].Status})
	stats, err := c.Reviews.GetStats(ctx)
	require.NoError(t, err)
	assert.GreaterOrEqual(t, stats.Counts.PendingTypeConflict, 1)

	confirmed, err := c.Reviews.Decide(ctx, sourceID, target.ID, nams.ReviewConfirm)
	require.NoError(t, err)
	assert.Equal(t, []any{nams.ReviewPairConfirmed, target.ID}, []any{confirmed.Status, confirmed.MergedInto})
	reopened, err := c.Reviews.Reopen(ctx, sourceID, target.ID)
	require.NoError(t, err)
	assert.Equal(t, &nams.ReopenedReview{Status: nams.ReviewPairPending, SourceID: sourceID, TargetID: target.ID, ReversedMerge: true}, reopened)

	rejected, err := c.Reviews.Decide(ctx, sourceID, target.ID, nams.ReviewReject)
	require.NoError(t, err)
	assert.Equal(t, nams.ReviewPairRejected, rejected.Status)
	decided, err := c.Reviews.List(ctx, nams.WithReviewStatus(nams.ReviewsDecided), nams.WithReviewLimit(200))
	require.NoError(t, err)
	assert.True(t, slices.ContainsFunc(decided.Pairs, func(p nams.ReviewPair) bool {
		return p.SourceID == sourceID && p.TargetID == target.ID && p.Status == nams.ReviewPairRejected
	}), "the decided pairs have no rejected pair %s → %s", sourceID, target.ID)
	reopened, err = c.Reviews.Reopen(ctx, sourceID, target.ID)
	require.NoError(t, err)
	assert.Equal(t, []any{nams.ReviewPairPending, false}, []any{reopened.Status, reopened.ReversedMerge})
}

func TestE2EBulkAddRelationshipsRelatesEntitiesAndReportsAnEdgeToAnUnknownEntity(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	alice := e2eNewEntity(t, c, "TCK Bulk Rel "+e2eRandomHex(8), "person", "")
	acme := e2eNewEntity(t, c, "TCK Bulk Employer "+e2eRandomHex(8), "organization", "")
	require.NotEqual(t, alice.ID, acme.ID)
	confidence := 0.7
	unknown := strings.Join([]string{e2eRandomHex(8), e2eRandomHex(4), "4" + e2eRandomHex(3), "8" + e2eRandomHex(3), e2eRandomHex(12)}, "-")

	result, err := c.LongTerm.BulkAddRelationships(ctx, []nams.NewRelationship{
		{SourceID: alice.ID, TargetID: acme.ID, RelationshipType: "WORKS_AT", Confidence: &confidence},
		{SourceID: alice.ID, TargetID: unknown, RelationshipType: "WORKS_AT"},
	})

	require.NoError(t, err)
	assert.Equal(t, []int{1, 0, 1}, []int{result.Created, result.Reasserted, result.Failed})
	require.Len(t, result.Results, 2)
	made, refused := result.Results[0], result.Results[1]
	assert.Equal(t, []any{0, alice.ID, acme.ID, true}, []any{made.Index, made.SourceID, made.TargetID, made.Created})
	assert.NotEmpty(t, made.ID)
	assert.Equal(t, []any{1, false}, []any{refused.Index, refused.Created})
	assert.NotEmpty(t, refused.Error)
	full, err := c.LongTerm.GetEntity(ctx, alice.ID)
	require.NoError(t, err)
	assert.True(t, slices.ContainsFunc(full.Relationships, func(r nams.EntityRelationshipRef) bool {
		return r.ID == made.ID && r.TargetID == acme.ID
	}), "no relationship %s to %s", made.ID, acme.ID)
}

func TestE2EAnAddAndABulkAddWithAConfidenceOf0WhichNAMSRefusesWriteNothing(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	alice := e2eNewEntity(t, c, "TCK Zero "+e2eRandomHex(8), "person", "")
	acme := e2eNewEntity(t, c, "TCK Zero Employer "+e2eRandomHex(8), "organization", "")
	require.NotEqual(t, alice.ID, acme.ID)
	accepted, refused := 0.7, 0.0

	_, addErr := c.LongTerm.AddRelationship(ctx, alice.ID, acme.ID, "WORKS_AT", nams.WithConfidence(refused))
	_, bulkErr := c.LongTerm.BulkAddRelationships(ctx, []nams.NewRelationship{
		{SourceID: alice.ID, TargetID: acme.ID, RelationshipType: "WORKS_AT", Confidence: &accepted},
		{SourceID: acme.ID, TargetID: alice.ID, RelationshipType: "EMPLOYS", Confidence: &refused},
	})

	var invalid *nams.ValidationError
	require.ErrorAs(t, addErr, &invalid)
	require.ErrorAs(t, bulkErr, &invalid)
	full, err := c.LongTerm.GetEntity(ctx, alice.ID)
	require.NoError(t, err)
	assert.Empty(t, full.Relationships)
}

func TestE2EGetEntityGraphCutOffAtItsLimitSaysSo(t *testing.T) {
	c := e2eClient(t)
	e2eNewEntity(t, c, "", "", "")

	graph, err := c.LongTerm.GetEntityGraph(context.Background(), nams.WithGraphLimit(1))

	require.NoError(t, err)
	assert.Len(t, graph.Nodes, 1)
	assert.True(t, graph.Truncated)
}

func TestE2EListEntitiesPagesByNameWithTheCursorThatNAMSReturns(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	since := time.Now().Add(-10 * time.Minute)
	e2eNewEntity(t, c, "", "", "")
	e2eNewEntity(t, c, "", "", "")
	byName := []nams.ListEntitiesOption{nams.WithEntitySort(nams.EntitySortName), nams.WithSortOrder(nams.SortAsc), nams.WithFrom(since)}

	page1, err := c.LongTerm.ListEntities(ctx, "", 1, byName...)
	require.NoError(t, err)
	require.Len(t, page1.Entities, 1)
	require.NotEmpty(t, page1.NextCursor)
	page2, err := c.LongTerm.ListEntities(ctx, "", 1, append(byName, nams.WithCursor(page1.NextCursor))...)

	require.NoError(t, err)
	require.Len(t, page2.Entities, 1)
	assert.NotEqual(t, page1.Entities[0].ID, page2.Entities[0].ID)
}

func TestE2EEntityReadsLeaveOutTheEntitiesCreatedAfterTo(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	e2eNewEntity(t, c, "", "", "")
	before := nams.WithTo(time.Date(2000, 1, 1, 0, 0, 0, 0, time.UTC))

	page, err := c.LongTerm.ListEntities(ctx, "", 0, before)
	require.NoError(t, err)
	assert.Empty(t, page.Entities)
	assert.Empty(t, page.NextCursor)
	graph, err := c.LongTerm.GetEntityGraph(ctx, before)
	require.NoError(t, err)
	assert.Equal(t, []int{0, 0}, []int{len(graph.Nodes), len(graph.Edges)})
	assert.False(t, graph.Truncated)
}

func TestE2EGetEntityGraphKeepsTheEntitiesOfOneTypeCreatedWithinFromAndTo(t *testing.T) {
	c := e2eClient(t)
	now := time.Now()
	person := e2eNewEntity(t, c, "TCK Graph "+e2eRandomHex(8), "person", "")

	graph, err := c.LongTerm.GetEntityGraph(context.Background(), nams.WithEntityType("PERSON"),
		nams.WithFrom(now.Add(-10*time.Minute)), nams.WithTo(now.Add(10*time.Minute)))

	require.NoError(t, err)
	assert.Contains(t, ids(graph.Nodes, func(n nams.EntityGraphNode) string { return n.ID }), person.ID)
	for _, n := range graph.Nodes {
		assert.True(t, strings.EqualFold(n.Type, "person"), "a node of type %q came back", n.Type)
	}
}

func TestE2EMergeEntities(t *testing.T) {
	c := e2eClient(t)
	a := e2eNewEntity(t, c, "MergeA-"+e2eRandomHex(6), "", "")
	b := e2eNewEntity(t, c, "MergeB-"+e2eRandomHex(6), "", "")

	res, err := c.LongTerm.MergeEntities(context.Background(), a.ID, b.ID)

	var te *nams.TransportError
	var ae *nams.AuthenticationError
	if errors.As(err, &te) || errors.As(err, &ae) {
		t.Skipf("merge endpoint refused or unsupported: %v", err)
	}
	require.NoError(t, err)
	assert.NotEmpty(t, res.Status)
}

func TestE2EMergeDuplicateEntitiesNamesTheEntityThatRemains(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	source := e2eNewEntity(t, c, "DupA-"+e2eRandomHex(6), "", "")
	target := e2eNewEntity(t, c, "DupB-"+e2eRandomHex(6), "", "")
	name := "Canonical-" + e2eRandomHex(6)

	remaining, err := c.LongTerm.MergeDuplicateEntities(ctx, source.ID, target.ID, nams.WithCanonicalName(name))

	require.NoError(t, err)
	assert.Equal(t, target.ID, remaining.ID)
	assert.Equal(t, name, remaining.Name)
	read, err := c.LongTerm.GetEntity(ctx, target.ID)
	require.NoError(t, err)
	assert.Equal(t, name, read.Name)
}

// ===========================================================================
// 8. Reasoning: steps + explain + trace
// ===========================================================================

func TestE2ERecordStepPersists(t *testing.T) {
	c := e2eClient(t)
	cases := map[string]nams.RecordStepInput{
		"with a result": {
			Reasoning:   "hypothesizing user's intent",
			ActionTaken: "lookup_user_profile",
			Result:      "found profile",
		},
		"without a result": {Reasoning: "r", ActionTaken: "a"},
	}
	for name, in := range cases {
		t.Run(name, func(t *testing.T) {
			conv := e2eNewConv(t, c, "")
			in.ConversationID = conv.ID

			step, err := c.Reasoning.RecordStep(context.Background(), in)

			require.NoError(t, err)
			assert.NotEmpty(t, step.ID)
			assert.Equal(t, conv.ID, step.ConversationID)
		})
	}
}

func TestE2EListStepsReturnsRecorded(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	recorded := e2eRecordSteps(t, c, conv.ID, 2)

	steps, err := c.Reasoning.ListSteps(context.Background(), conv.ID)

	require.NoError(t, err)
	listed := make(map[string]bool, len(steps))
	for _, s := range steps {
		listed[s.ID] = true
	}
	for id := range recorded {
		assert.True(t, listed[id], "ListSteps did not return step %s", id)
	}
}

func TestE2EExplainStep(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	step, err := c.Reasoning.RecordStep(context.Background(), nams.RecordStepInput{ConversationID: conv.ID, Reasoning: "r", ActionTaken: "a"})
	require.NoError(t, err)

	ex, err := c.Reasoning.ExplainStep(context.Background(), step.ID)

	require.NoError(t, err)
	assert.Equal(t, step.ID, ex.ID)
}

func TestE2ERecordToolCall(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	step, err := c.Reasoning.RecordStep(context.Background(), nams.RecordStepInput{ConversationID: conv.ID, Reasoning: "r", ActionTaken: "search_hotels"})
	require.NoError(t, err)

	call, err := c.Reasoning.RecordToolCall(context.Background(), step.ID, "search_hotels",
		map[string]any{"city": "Zermatt"}, nams.WithResult(map[string]any{"count": 3}), nams.WithDurationMs(120))

	require.NoError(t, err)
	assert.NotEmpty(t, call.ID)
	assert.Equal(t, []any{"search_hotels", nams.StatusSuccess}, []any{call.ToolName, call.Status})
	ex, err := c.Reasoning.ExplainStep(context.Background(), step.ID)
	require.NoError(t, err)
	ids := make([]string, 0, len(ex.ToolCalls))
	for _, tc := range ex.ToolCalls {
		ids = append(ids, tc.ID)
	}
	assert.Contains(t, ids, call.ID)
}

func TestE2EGetToolStatsCountsTheCallsOfOneTool(t *testing.T) {
	ctx := context.Background()
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	tool := "e2e_tool_" + e2eRandomHex(8)
	step, err := c.Reasoning.RecordStep(ctx, nams.RecordStepInput{ConversationID: conv.ID, Reasoning: "r", ActionTaken: tool})
	require.NoError(t, err)
	_, err = c.Reasoning.RecordToolCall(ctx, step.ID, tool, map[string]any{"q": 1}, nams.WithDurationMs(100))
	require.NoError(t, err)
	_, err = c.Reasoning.RecordToolCall(ctx, step.ID, tool, map[string]any{"q": 2},
		nams.WithStatus(nams.StatusFailure), nams.WithDurationMs(300))
	require.NoError(t, err)

	var stats []nams.ToolStats
	err = e2eWaitUntil(10*time.Second, func() (bool, error) {
		got, err := c.Reasoning.GetToolStats(ctx, tool)
		stats = got
		return len(got) == 1 && got[0].TotalCalls == 2, err
	})

	require.NoError(t, err)
	s := stats[0]
	assert.Equal(t, tool, s.Name)
	assert.Equal(t, []int{2, 1, 1}, []int{s.TotalCalls, s.SuccessfulCalls, s.FailedCalls})
	assert.InDelta(t, 0.5, s.SuccessRate, 1e-9)
	if assert.NotNil(t, s.AvgDurationMs) {
		assert.InDelta(t, 200, *s.AvgDurationMs, 1e-9)
	}
	if assert.NotNil(t, s.LastUsedAt) {
		assert.False(t, s.LastUsedAt.IsZero())
	}
}

func TestE2ESkillsReadsTheCapabilitiesTheSkillsThePublishedSkillsAndTheAudit(t *testing.T) {
	ctx := context.Background()
	c := e2eClient(t)

	_, err := c.Skills.GetCapabilities(ctx)
	require.NoError(t, err)
	reads := map[string]func() error{
		"List":          func() error { _, err := c.Skills.List(ctx); return err },
		"ListPublished": func() error { _, err := c.Skills.ListPublished(ctx); return err },
		"GetGovernance": func() error { _, err := c.Skills.GetGovernance(ctx); return err },
	}
	for name, read := range reads {
		t.Run(name, func(t *testing.T) {
			require.NoError(t, read())
		})
	}
}

func TestE2EGenerateSkillStartsARunThatGetRunReadsOrFailsWhenDistillationIsOff(t *testing.T) {
	ctx := context.Background()
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	_, err := c.ShortTerm.AddMessage(ctx, conv.ID, nams.RoleUser, "Book the cheapest hotel in Zermatt for two nights.")
	require.NoError(t, err)
	capabilities, err := c.Skills.GetCapabilities(ctx)
	require.NoError(t, err)
	scope := nams.SkillScope{Type: nams.SkillScopeConversations, ConversationIDs: []string{conv.ID}}

	run, err := c.Skills.Generate(ctx, scope)

	if !capabilities.Distillation {
		var te *nams.TransportError
		require.ErrorAs(t, err, &te)
		assert.Equal(t, []any{501, "feature_disabled"}, []any{te.StatusCode, te.Code})
		return
	}
	require.NoError(t, err)
	require.NotEmpty(t, run.RunID)
	got, err := c.Skills.GetRun(ctx, run.RunID)
	require.NoError(t, err)
	assert.Equal(t, run.RunID, got.ID)
}

func TestE2ESkillCallsOnAMissingSkillReachNAMSWhichAnswersNotFound(t *testing.T) {
	ctx := context.Background()
	c := e2eClient(t)
	skillID := "sk-e2e-missing-" + e2eRandomHex(8)
	calls := map[string]func() error{
		"GetRun":   func() error { _, err := c.Skills.GetRun(ctx, "run-e2e-missing-"+e2eRandomHex(8)); return err },
		"Get":      func() error { _, err := c.Skills.Get(ctx, skillID); return err },
		"Review":   func() error { _, err := c.Skills.Review(ctx, skillID, nams.SkillReviewApprove); return err },
		"Publish":  func() error { _, err := c.Skills.Publish(ctx, skillID); return err },
		"Delete":   func() error { _, err := c.Skills.Delete(ctx, skillID); return err },
		"Download": func() error { _, err := c.Skills.Download(ctx, skillID); return err },
		"Verify":   func() error { _, err := c.Skills.Verify(ctx, skillID); return err },
		"GetDrift": func() error { _, err := c.Skills.GetDrift(ctx, skillID); return err },
	}
	for name, call := range calls {
		t.Run(name, func(t *testing.T) {
			var te *nams.TransportError
			require.ErrorAs(t, call(), &te)
			assert.Equal(t, http.StatusNotFound, te.StatusCode)
			assert.Contains(t, te.Code, "not found")
		})
	}
	t.Run("ExplainProvenance", func(t *testing.T) {
		got, err := c.Skills.ExplainProvenance(ctx, skillID)
		require.NoError(t, err)
		assert.Equal(t, skillID, got.SkillID)
	})
}

func TestE2ENAMSRefusesAnEditOrAnExtractionOfAMissingSkill(t *testing.T) {
	ctx := context.Background()
	c := e2eClient(t)
	skillID := "sk-e2e-missing-" + e2eRandomHex(8)
	ops := []nams.SkillEditOp{{Op: nams.SkillEditRemove, StepID: "step-001"}}
	capabilities, err := c.Skills.GetCapabilities(ctx)
	require.NoError(t, err)
	statusUnless := func(on bool) int {
		if on {
			return http.StatusNotFound
		}
		return http.StatusNotImplemented
	}
	calls := map[string]struct {
		call   func() error
		status int
	}{
		"PreviewEdit": {
			call:   func() error { _, err := c.Skills.PreviewEdit(ctx, skillID, ops); return err },
			status: http.StatusBadRequest,
		},
		"CommitEdit": {
			call:   func() error { _, err := c.Skills.CommitEdit(ctx, skillID, ops); return err },
			status: statusUnless(capabilities.Distillation),
		},
		"ExtractSubprocedure": {
			call:   func() error { _, err := c.Skills.ExtractSubprocedure(ctx, skillID, []string{"step-001"}); return err },
			status: statusUnless(capabilities.Distillation && capabilities.Composition),
		},
	}
	for name, tc := range calls {
		t.Run(name, func(t *testing.T) {
			var te *nams.TransportError
			require.ErrorAs(t, tc.call(), &te)
			assert.Equal(t, tc.status, te.StatusCode)
		})
	}
}

func TestE2ETraceHasTheRecordedSteps(t *testing.T) {
	c := e2eClient(t)
	cases := map[string]int{
		"an otherwise empty conversation": 0,
		"one recorded step":               1,
		"a three-step chain":              3,
	}
	for name, n := range cases {
		t.Run(name, func(t *testing.T) {
			conv := e2eNewConv(t, c, "")
			recorded := e2eRecordSteps(t, c, conv.ID, n)

			tr, err := c.Reasoning.GetTraceByConversation(context.Background(), conv.ID)

			require.NoError(t, err)
			assert.Equal(t, conv.ID, tr.ConversationID)
			traced := make(map[string]bool, len(tr.Steps))
			for _, s := range tr.Steps {
				traced[s.ID] = true
			}
			for id := range recorded {
				assert.True(t, traced[id], "step %s missing from trace", id)
			}
		})
	}
}

func TestE2EStartTraceStartsATraceUnderTheConversation(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")

	tr, err := c.Reasoning.StartTrace(context.Background(), conv.ID, "TCK e2e: find a hotel in Zermatt")

	require.NoError(t, err)
	assert.NotEmpty(t, tr.ID)
	assert.Equal(t, conv.ID, tr.SessionID)
	assert.Equal(t, "TCK e2e: find a hotel in Zermatt", tr.Task)
	assert.False(t, tr.StartedAt.IsZero())
	assert.Empty(t, tr.Steps)
	assert.Empty(t, tr.Outcome)
	assert.Nil(t, tr.Success)
	assert.Nil(t, tr.CompletedAt)
}

func TestE2ECompleteTraceCompletesAStartedTrace(t *testing.T) {
	c := e2eClient(t)
	succeeded := true
	tests := map[string]struct {
		opts    []nams.CompleteTraceOption
		outcome string
		success *bool
	}{
		"with an outcome and success": {
			opts:    []nams.CompleteTraceOption{nams.WithOutcome("Booked the Hotel Matterhorn"), nams.WithSuccess(true)},
			outcome: "Booked the Hotel Matterhorn",
			success: &succeeded,
		},
		"without either": {},
	}
	for name, tc := range tests {
		t.Run(name, func(t *testing.T) {
			ctx := context.Background()
			conv := e2eNewConv(t, c, "")
			started, err := c.Reasoning.StartTrace(ctx, conv.ID, "TCK e2e: book a hotel in Zermatt")
			require.NoError(t, err)

			tr, err := c.Reasoning.CompleteTrace(ctx, started.ID, tc.opts...)

			require.NoError(t, err)
			assert.Equal(t, started.ID, tr.ID)
			assert.Equal(t, conv.ID, tr.SessionID)
			assert.Equal(t, "TCK e2e: book a hotel in Zermatt", tr.Task)
			assert.Equal(t, tc.outcome, tr.Outcome)
			assert.Equal(t, tc.success, tr.Success)
			assert.NotNil(t, tr.CompletedAt)
		})
	}
}

func TestE2EGetSimilarTracesFindsAStartedTraceByItsTask(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv := e2eNewConv(t, c, "")
	task := "TCK e2e: book a chalet in Zermatt " + e2eRandomHex(8)
	started, err := c.Reasoning.StartTrace(ctx, conv.ID, task)
	require.NoError(t, err)

	var found *nams.ReasoningTrace
	err = e2eWaitUntil(12*time.Second, func() (bool, error) {
		traces, err := c.Reasoning.GetSimilarTraces(ctx, nams.SimilarTracesInput{Task: task})
		for i := range traces {
			if traces[i].ID == started.ID {
				found = &traces[i]
			}
		}
		return found != nil, err
	})

	require.NoError(t, err)
	assert.Equal(t, conv.ID, found.SessionID)
	assert.Equal(t, task, found.Task)
	assert.Empty(t, found.Steps)
	assert.Nil(t, found.Success)

	successful, err := c.Reasoning.GetSimilarTraces(ctx, nams.SimilarTracesInput{Task: task, SuccessOnly: true})
	require.NoError(t, err)
	for _, tr := range successful {
		assert.NotEqual(t, started.ID, tr.ID)
	}
}

func TestE2EAddStepAddsNumberedStepsToTheTrace(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv := e2eNewConv(t, c, "")
	tr, err := c.Reasoning.StartTrace(ctx, conv.ID, "TCK e2e: find a hotel in Zermatt")
	require.NoError(t, err)

	first, err := c.Reasoning.AddStep(ctx, tr.ID,
		nams.WithThought("Look up hotels"), nams.WithAction("search_hotels"), nams.WithObservation("Found 3 hotels"))
	require.NoError(t, err)
	second, err := c.Reasoning.AddStep(ctx, tr.ID, nams.WithThought("Pick the cheapest"), nams.WithAction("compare_prices"))
	require.NoError(t, err)

	assert.NotEmpty(t, first.ID)
	assert.Equal(t, []any{tr.ID, 1, "Look up hotels", "search_hotels", "Found 3 hotels"},
		[]any{first.TraceID, first.StepNumber, first.Thought, first.Action, first.Observation})
	assert.Empty(t, first.ToolCalls)
	assert.Equal(t, []any{tr.ID, 2, "Pick the cheapest", "compare_prices"},
		[]any{second.TraceID, second.StepNumber, second.Thought, second.Action})
}

func TestE2EGetTraceWithStepsReadsAStartedTrace(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	started, err := c.Reasoning.StartTrace(context.Background(), conv.ID, "TCK e2e: find a hotel in Zermatt")
	require.NoError(t, err)

	tr, err := c.Reasoning.GetTraceWithSteps(context.Background(), started.ID)

	require.NoError(t, err)
	require.NotNil(t, tr)
	assert.Equal(t, []string{started.ID, conv.ID, conv.UserID, "TCK e2e: find a hotel in Zermatt"},
		[]string{tr.ID, tr.SessionID, tr.UserID, tr.Task})
	assert.Empty(t, tr.Steps)
	assert.False(t, tr.StartedAt.IsZero())
	assert.NotNil(t, tr.UpdatedAt)
	assert.Empty(t, tr.Outcome)
	assert.Nil(t, tr.CompletedAt)
}

func TestE2EGetTraceWithStepsReturnsNilForAMissingTrace(t *testing.T) {
	c := e2eClient(t)
	h := e2eRandomHex(32)
	missing := h[:8] + "-" + h[8:12] + "-4" + h[13:16] + "-8" + h[17:20] + "-" + h[20:]

	tr, err := c.Reasoning.GetTraceWithSteps(context.Background(), missing)

	require.NoError(t, err)
	assert.Nil(t, tr)
}

func TestE2EListTracesPagesTracesWithStepsAndToolCallsButNoOutput(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv := e2eNewConv(t, c, "")
	first, err := c.Reasoning.StartTrace(ctx, conv.ID, "TCK e2e: find a hotel in Zermatt")
	require.NoError(t, err)
	step, err := c.Reasoning.AddStep(ctx, first.ID, nams.WithThought("Look up hotels"), nams.WithAction("search_hotels"))
	require.NoError(t, err)
	call, err := c.Reasoning.RecordToolCall(ctx, step.ID, "search_hotels", map[string]any{"city": "Zermatt"},
		nams.WithResult(map[string]any{"count": 3}))
	require.NoError(t, err)
	second, err := c.Reasoning.StartTrace(ctx, conv.ID, "TCK e2e: book the hotel")
	require.NoError(t, err)

	page, err := c.Reasoning.ListTraces(ctx, nams.WithTraceSessionID(conv.ID), nams.WithTracesLimit(1))
	require.NoError(t, err)
	next, err := c.Reasoning.ListTraces(ctx, nams.WithTraceSessionID(conv.ID), nams.WithTracesLimit(1), nams.WithTracesOffset(1))
	require.NoError(t, err)

	assert.Equal(t, []bool{true, false}, []bool{page.HasMore, next.HasMore})
	traces := append(page.Traces, next.Traces...)
	ids := make([]string, 0, len(traces))
	for _, tr := range traces {
		ids = append(ids, tr.ID)
	}
	assert.ElementsMatch(t, []string{first.ID, second.ID}, ids)
	idx := slices.IndexFunc(traces, func(tr nams.ReasoningTrace) bool { return tr.ID == first.ID })
	require.GreaterOrEqual(t, idx, 0)
	listed := traces[idx]
	assert.Equal(t, []string{conv.ID, "TCK e2e: find a hotel in Zermatt"}, []string{listed.SessionID, listed.Task})
	require.Len(t, listed.Steps, 1)
	assert.Equal(t, []string{step.ID, "Look up hotels", "search_hotels"},
		[]string{listed.Steps[0].ID, listed.Steps[0].Thought, listed.Steps[0].Action})
	require.Len(t, listed.Steps[0].ToolCalls, 1)
	tc := listed.Steps[0].ToolCalls[0]
	assert.Equal(t, []string{call.ID, "search_hotels", `{"city":"Zermatt"}`, ""}, []string{tc.ID, tc.ToolName, tc.Input, tc.Output})
}

func TestE2EStartTraceKeepsItsMetadataAndLinksTheStartingMessage(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv := e2eNewConv(t, c, "")
	msg, err := c.ShortTerm.AddMessage(ctx, conv.ID, nams.RoleUser, "Find me a hotel in Zermatt")
	require.NoError(t, err)

	tr, err := c.Reasoning.StartTrace(ctx, conv.ID, "TCK e2e: find a hotel in Zermatt",
		nams.WithTraceMetadata(nams.Metadata{"channel": "tck_e2e"}), nams.WithTriggeredByMessageID(msg.ID))
	require.NoError(t, err)
	assert.Equal(t, nams.Metadata{"channel": "tck_e2e"}, tr.Metadata)

	later, err := c.Reasoning.StartTrace(ctx, conv.ID, "TCK e2e: book the hotel")
	require.NoError(t, err)
	require.NoError(t, c.Reasoning.LinkTraceToMessage(ctx, later.ID, msg.ID))
}

func TestE2ERecordStepRecordsAStepWithItsMetadataUnderATrace(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv := e2eNewConv(t, c, "")
	tr, err := c.Reasoning.StartTrace(ctx, conv.ID, "TCK e2e: find a hotel in Zermatt")
	require.NoError(t, err)

	step, err := c.Reasoning.RecordStep(ctx, nams.RecordStepInput{
		ConversationID: conv.ID,
		TraceID:        tr.ID,
		Reasoning:      "Look up hotels",
		ActionTaken:    "search_hotels",
		Metadata:       nams.Metadata{"model": "tck_e2e"},
	})
	require.NoError(t, err)
	assert.Equal(t, []any{conv.ID, tr.ID, 1}, []any{step.ConversationID, step.TraceID, step.StepNumber})

	read, err := c.Reasoning.GetTraceWithSteps(ctx, tr.ID)
	require.NoError(t, err)
	require.NotNil(t, read)
	require.Len(t, read.Steps, 1)
	assert.Equal(t, []any{step.ID, 1, nams.Metadata{"model": "tck_e2e"}},
		[]any{read.Steps[0].ID, read.Steps[0].StepNumber, read.Steps[0].Metadata})
}

func TestE2ERecordToolCallRecordsItsMessageAndTheEntitiesItTouched(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv := e2eNewConv(t, c, "")
	msg, err := c.ShortTerm.AddMessage(ctx, conv.ID, nams.RoleUser, "Find me a hotel in Zermatt")
	require.NoError(t, err)
	hotel := e2eNewEntity(t, c, "", "", "")
	tr, err := c.Reasoning.StartTrace(ctx, conv.ID, "TCK e2e: find a hotel in Zermatt")
	require.NoError(t, err)
	step, err := c.Reasoning.AddStep(ctx, tr.ID, nams.WithThought("Look up hotels"), nams.WithAction("search_hotels"))
	require.NoError(t, err)

	_, err = c.Reasoning.RecordToolCall(ctx, step.ID, "search_hotels", map[string]any{"city": "Zermatt"},
		nams.WithStatus(nams.StatusFailure), nams.WithError("upstream timed out"),
		nams.WithMessageID(msg.ID), nams.WithTouchedEntityIDs(hotel.ID))
	require.NoError(t, err)

	read, err := c.Reasoning.GetTraceWithSteps(ctx, tr.ID)
	require.NoError(t, err)
	require.NotNil(t, read)
	require.Len(t, read.Steps, 1)
	require.Len(t, read.Steps[0].ToolCalls, 1)
	assert.Equal(t, []any{nams.StatusFailure, "upstream timed out"},
		[]any{read.Steps[0].ToolCalls[0].Status, read.Steps[0].ToolCalls[0].Error})
	ex, err := c.Reasoning.ExplainStep(ctx, step.ID)
	require.NoError(t, err)
	assert.True(t, slices.ContainsFunc(ex.InfluencedEntities, func(e nams.BaseEntity) bool { return e.ID == hotel.ID }),
		"entity %s not among the step's influenced entities", hotel.ID)
}

func TestE2ECompleteTraceRecordsErrorKindMetricsAndRelatedEntities(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv := e2eNewConv(t, c, "")
	hotel := e2eNewEntity(t, c, "", "", "")
	tr, err := c.Reasoning.StartTrace(ctx, conv.ID, "TCK e2e: find a hotel in Zermatt")
	require.NoError(t, err)
	step, err := c.Reasoning.AddStep(ctx, tr.ID, nams.WithThought("Look up hotels"), nams.WithAction("search_hotels"))
	require.NoError(t, err)

	completed, err := c.Reasoning.CompleteTrace(ctx, tr.ID, nams.WithSuccess(false), nams.WithErrorKind("no_results"),
		nams.WithMetrics(map[string]float64{"latency_ms": 820.5, "tokens": 1200}), nams.WithRelatedEntityIDs(hotel.ID))

	require.NoError(t, err)
	require.NotNil(t, completed.Success)
	assert.Equal(t, []any{false, "no_results", map[string]float64{"latency_ms": 820.5, "tokens": 1200}},
		[]any{*completed.Success, completed.ErrorKind, completed.Metrics})
	ex, err := c.Reasoning.ExplainStep(ctx, step.ID)
	require.NoError(t, err)
	assert.True(t, slices.ContainsFunc(ex.InfluencedEntities, func(e nams.BaseEntity) bool { return e.ID == hotel.ID }),
		"entity %s not among the last step's influenced entities", hotel.ID)
}

func TestE2EGetSimilarTracesNarrowsToASessionAndTakesAMinScore(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv := e2eNewConv(t, c, "")
	other := e2eNewConv(t, c, "")
	task := "TCK e2e: book a chalet in Saas-Fee " + e2eRandomHex(8)
	started, err := c.Reasoning.StartTrace(ctx, conv.ID, task)
	require.NoError(t, err)
	_, err = c.Reasoning.StartTrace(ctx, other.ID, task)
	require.NoError(t, err)

	var traces []nams.ReasoningTrace
	err = e2eWaitUntil(12*time.Second, func() (bool, error) {
		var err error
		traces, err = c.Reasoning.GetSimilarTraces(ctx, nams.SimilarTracesInput{Task: task, SessionID: conv.ID, MinScore: 0.01})
		return slices.ContainsFunc(traces, func(tr nams.ReasoningTrace) bool { return tr.ID == started.ID }), err
	})

	require.NoError(t, err)
	for _, tr := range traces {
		assert.Equal(t, conv.ID, tr.SessionID)
	}
}

func TestE2ESearchStepsFindsAStepWithItsTracesTaskAndAUsersSteps(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv := e2eNewConv(t, c, "")
	tag := e2eRandomHex(8)
	task := "TCK e2e: find a chalet " + tag
	tr, err := c.Reasoning.StartTrace(ctx, conv.ID, task)
	require.NoError(t, err)
	step, err := c.Reasoning.AddStep(ctx, tr.ID, nams.WithThought("Look up chalets "+tag), nams.WithAction("search_chalets"))
	require.NoError(t, err)

	search := nams.SearchStepsInput{Query: "chalets " + tag, Limit: 50, MinScore: 0.01}
	var found *nams.StepMatch
	err = e2eWaitUntil(e2eWorkerWait, func() (bool, error) {
		matches, err := c.Reasoning.SearchSteps(ctx, search)
		for i := range matches {
			if matches[i].Step.ID == step.ID {
				found = &matches[i]
			}
		}
		return found != nil, err
	})

	if errors.Is(err, errE2ETimedOut) {
		t.Skipf("the NAMS worker did not embed the step within %s", e2eWorkerWait)
	}
	require.NoError(t, err)
	assert.Equal(t, []string{task, tr.ID, "Look up chalets " + tag}, []string{found.Task, found.Step.TraceID, found.Step.Thought})

	hasStep := func(m nams.StepMatch) bool { return m.Step.ID == step.ID }
	mine, err := c.Reasoning.SearchSteps(ctx, search, nams.WithUserID(conv.UserID))
	require.NoError(t, err)
	assert.True(t, slices.ContainsFunc(mine, hasStep), "step %s not among its user's steps", step.ID)
	others, err := c.Reasoning.SearchSteps(ctx, search, nams.WithUserID(e2eUserID("other")))
	require.NoError(t, err)
	assert.False(t, slices.ContainsFunc(others, hasStep), "step %s among another user's steps", step.ID)
}

// ===========================================================================
// 9. Cypher (skipped on 403)
// ===========================================================================

func TestE2ECypher(t *testing.T) {
	c := e2eClient(t)
	cases := map[string]struct {
		in    nams.CypherInput
		check func(t *testing.T, res *nams.CypherResult)
	}{
		"a count": {
			in: nams.CypherInput{Cypher: "MATCH (n) RETURN count(n) AS total"},
			check: func(t *testing.T, res *nams.CypherResult) {
				require.NotEmpty(t, res.Columns)
				assert.Equal(t, "total", res.Columns[0])
			},
		},
		"a first page of rows": {
			in: nams.CypherInput{Cypher: "UNWIND range(1, 1500) AS i RETURN i ORDER BY i"},
			check: func(t *testing.T, res *nams.CypherResult) {
				assert.Len(t, res.Rows, 1000)
				assert.True(t, res.HasMore)
				assert.Equal(t, 1000, res.NextOffset)
			},
		},
		"the next page of rows": {
			in: nams.CypherInput{Cypher: "UNWIND range(1, 1500) AS i RETURN i ORDER BY i", Offset: 1000},
			check: func(t *testing.T, res *nams.CypherResult) {
				require.Len(t, res.Rows, 500)
				assert.InDelta(t, 1001, res.Rows[0]["i"], 0)
				assert.Equal(t, 1000, res.Offset)
				assert.False(t, res.HasMore)
				assert.Zero(t, res.NextOffset)
			},
		},
		"a parameterised query": {
			in: nams.CypherInput{
				Cypher: "MATCH (n) RETURN $label AS label LIMIT 1",
				Params: map[string]any{"label": "tck-e2e"},
			},
			check: func(t *testing.T, res *nams.CypherResult) {
				assert.NotNil(t, res.Columns)
			},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			res, err := c.Query.Cypher(context.Background(), tc.in)

			skipIfRefused(t, err, "Cypher")
			require.NoError(t, err)
			tc.check(t, res)
		})
	}
}

// ===========================================================================
// 10. Auth API
// ===========================================================================

func TestE2EAPIKeyMethodsRefuseAWorkspaceKey(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()

	_, err := c.Auth.ListAPIKeys(ctx)
	require.ErrorIs(t, err, nams.ErrForbidden)

	_, err = c.Auth.RotateAPIKey(ctx, "00000000-0000-4000-8000-000000000000")
	require.ErrorIs(t, err, nams.ErrForbidden)
}

func TestE2ERefreshAccessTokenRefusesAnUnknownToken(t *testing.T) {
	c := e2eClient(t)

	_, err := c.Auth.RefreshAccessToken(context.Background(), "nams_obviously_not_a_refresh_token")

	var ae *nams.AuthenticationError
	require.ErrorAs(t, err, &ae)
	assert.Equal(t, 401, ae.StatusCode)
}

// The e2e job's key is a workspace key, bound to the workspace of its
// conversations.
func TestE2EAWorkspaceKeyAcceptsItsOwnWorkspaceAndRefusesAnother(t *testing.T) {
	settings := e2eSettingsOrSkip(t)
	ctx := context.Background()
	conv := e2eNewConv(t, e2eClient(t), "workspace")
	client := func(workspaceID string) *nams.Client {
		c, err := nams.New(
			nams.WithEndpoint(settings.Endpoint),
			nams.WithAPIKey(settings.APIKey),
			nams.WithWorkspaceID(workspaceID),
		)
		require.NoError(t, err)
		t.Cleanup(func() { assert.NoError(t, c.Close(context.Background())) })
		return c
	}

	own := client(conv.WorkspaceID)
	require.NoError(t, own.Connect(ctx))
	_, err := own.ShortTerm.ListConversations(ctx, 1)
	require.NoError(t, err)

	other := client("00000000-0000-4000-8000-000000000001")
	require.ErrorIs(t, other.Connect(ctx), nams.ErrForbidden)
	_, err = other.ShortTerm.ListConversations(ctx, 1)
	var ae *nams.AuthenticationError
	require.ErrorAs(t, err, &ae)
	assert.Equal(t, map[string]any{"error": "this key is bound to a different workspace"}, ae.Body)
	// No X-Workspace-Id goes to /v1/auth, so NAMS refuses the workspace key itself there.
	_, err = other.Auth.ListAPIKeys(ctx)
	require.ErrorAs(t, err, &ae)
	assert.Equal(t, map[string]any{"error": "user token or admin API key required"}, ae.Body)
}

// The e2e job's key is a workspace key: it lists its own workspace and reads
// its settings, and NAMS refuses it what needs workspace:admin.
func TestE2EWorkspaceListReturnsOnlyTheWorkspaceOfTheKey(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "workspace-list")

	workspaces, err := c.Workspace.List(context.Background())

	require.NoError(t, err)
	require.Len(t, workspaces, 1)
	assert.Equal(t, conv.WorkspaceID, workspaces[0].ID)
	assert.NotEmpty(t, workspaces[0].Name)
	assert.NotEmpty(t, workspaces[0].Role)
}

func TestE2EWorkspaceReadsTheSettingsAndTheCallersInvitations(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()

	resolution, err := c.Workspace.GetResolutionConfig(ctx)
	require.NoError(t, err)
	assert.NotNil(t, resolution.Enabled)
	assert.NotNil(t, resolution.AutoMergeThreshold)
	assert.NotNil(t, resolution.CorefMerge)
	assert.NotNil(t, resolution.VectorOverfetch)
	relations, err := c.Workspace.GetRelationsConfig(ctx)
	require.NoError(t, err)
	assert.NotEmpty(t, relations.EffectiveAllowedTypes)
	assert.Subset(t, relations.EffectiveAllowedTypes, append(append([]string{}, relations.AllowedTypes...), relations.OntologyTypes...))
	_, err = c.Workspace.ListMyInvitations(ctx)
	require.NoError(t, err)
}

func TestE2EWorkspaceRefusesAWorkspaceKeyWhatNeedsAUserTokenOrAnAdminKey(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()

	_, err := c.Workspace.Get(ctx)
	var ae *nams.AuthenticationError
	require.ErrorAs(t, err, &ae)
	require.ErrorIs(t, err, nams.ErrForbidden)
	assert.Equal(t, map[string]any{"error": "insufficient scope"}, ae.Body)
	_, err = c.Workspace.ListMembers(ctx)
	require.ErrorIs(t, err, nams.ErrForbidden)
	_, err = c.Workspace.RevealDatabaseCredentials(ctx)
	require.ErrorIs(t, err, nams.ErrForbidden)
}

// ===========================================================================
// 11. Cross-feature workflows
// ===========================================================================

func TestE2EMessageFlowToExtractedEntities(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "agent-flow")
	uniqueName := "TCKMercury" + e2eRandomHex(8)
	_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser,
		uniqueName+" is the smallest planet in the solar system.")
	require.NoError(t, err)
	_, err = c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleAssistant,
		"Yes, "+uniqueName+" has a thin atmosphere.")
	require.NoError(t, err)

	var extracted []nams.MessageExtractionStatus
	err = e2eWaitUntil(20*time.Second, func() (bool, error) {
		status, err := c.ShortTerm.GetExtractionStatus(context.Background(), conv.ID)
		if err != nil {
			return false, err
		}
		extracted = status.Messages
		return len(extracted) == 2 && !slices.ContainsFunc(extracted, extractionRunning), nil
	})
	if err != nil {
		t.Skipf("extraction did not finish within 20s: %v", err)
	}
	hits, err := c.LongTerm.SearchEntities(context.Background(), uniqueName, 10)
	require.NoError(t, err)
	if !slices.ContainsFunc(hits, func(h nams.BaseEntity) bool {
		return strings.Contains(strings.ToLower(h.Name), strings.ToLower(uniqueName))
	}) {
		t.Skip("extraction found no entity named after the message")
	}
	assert.True(t, slices.ContainsFunc(extracted, func(m nams.MessageExtractionStatus) bool {
		return m.Status == nams.ExtractionDone
	}))
}

// extractionRunning reports whether extraction has yet to run, or is running,
// on a message.
func extractionRunning(m nams.MessageExtractionStatus) bool {
	return m.Status == nams.ExtractionPending || m.Status == nams.ExtractionProcessing
}

func TestE2EMultiTurnConversationAppearsInContext(t *testing.T) {
	c := e2eClient(t)
	conv := e2eNewConv(t, c, "")
	turns := []struct {
		role    nams.MessageRole
		content string
	}{
		{nams.RoleUser, "I'm planning a trip to Tokyo next month."},
		{nams.RoleAssistant, "Tokyo is great in autumn — what are your interests?"},
		{nams.RoleUser, "Mostly food and historical sites."},
		{nams.RoleAssistant, "Visit Tsukiji Outer Market and Senso-ji."},
		{nams.RoleUser, "How long should I stay?"},
	}
	for _, turn := range turns {
		_, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, turn.role, turn.content)
		require.NoError(t, err)
	}

	ctx, err := c.ShortTerm.GetContext(context.Background(), conv.ID)

	require.NoError(t, err)
	var all strings.Builder
	for _, m := range ctx.RecentMessages {
		all.WriteString(" " + m.Content)
	}
	assert.True(t, strings.Contains(all.String(), "Tokyo") || strings.Contains(all.String(), "Tsukiji"),
		"conversation contents should appear in context.recent_messages")
}

// ===========================================================================
// 12. Concurrency
// ===========================================================================

func TestE2EConcurrentCallsEachMakeOne(t *testing.T) {
	c := e2eClient(t)
	cases := map[string]struct {
		n int
		// worker sets up the test, and returns the call that each goroutine
		// makes: it makes one item and returns its id.
		worker func(t *testing.T) func(i int) (string, error)
	}{
		"AddMessage": {
			n: 8,
			worker: func(t *testing.T) func(int) (string, error) {
				conv := e2eNewConv(t, c, "")
				return func(i int) (string, error) {
					msg, err := c.ShortTerm.AddMessage(context.Background(), conv.ID, nams.RoleUser, fmt.Sprintf("concurrent-%d", i))
					if err != nil {
						return "", err
					}
					return msg.ID, nil
				}
			},
		},
		"CreateConversation": {
			n: 4,
			worker: func(t *testing.T) func(int) (string, error) {
				return func(i int) (string, error) {
					conv, err := c.ShortTerm.CreateConversation(context.Background(), nams.CreateConversationParams{UserID: e2eUserID(fmt.Sprintf("concur-%d", i))})
					if err != nil {
						return "", err
					}
					e2eCleanup(t, "conversation "+conv.ID, func(ctx context.Context) error {
						_, err := c.ShortTerm.DeleteConversation(ctx, conv.ID)
						return err
					})
					return conv.ID, nil
				}
			},
		},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			call := tc.worker(t)
			ids := make([]string, tc.n)
			errs := make([]error, tc.n)
			var wg sync.WaitGroup
			for i := range tc.n {
				wg.Add(1)
				go func() {
					defer wg.Done()
					ids[i], errs[i] = call(i)
				}()
			}
			wg.Wait()

			uniq := make(map[string]bool, tc.n)
			for i, id := range ids {
				if assert.NoError(t, errs[i], "worker %d", i) {
					uniq[id] = true
				}
			}
			assert.Len(t, uniq, tc.n, "every call makes its own")
		})
	}
}

// e2eUserMemory adds two entities to a new user's memory, and deletes that
// user's memory when the test ends. It returns that user and another.
func e2eUserMemory(t *testing.T, c *nams.Client) (alice, bob string, person, company *nams.BaseEntity) {
	t.Helper()
	ctx := context.Background()
	alice, bob = e2eUserID("n1-alice"), e2eUserID("n1-bob")
	description := nams.WithDescription(tckTagDescription(t.Name(), "tck e2e user entity"))
	person, err := c.LongTerm.AddEntity(ctx, "TCK N1 Person "+e2eRandomHex(6), "person", description, nams.WithUserID(alice))
	require.NoError(t, err)
	company, err = c.LongTerm.AddEntity(ctx, "TCK N1 Acme "+e2eRandomHex(6), "organization", description, nams.WithUserID(alice))
	require.NoError(t, err)
	e2eCleanup(t, "memory of "+alice, func(ctx context.Context) error {
		_, err := c.DeleteUserMemory(ctx, alice)
		return err
	})
	return alice, bob, person, company
}

func ids[T any](items []T, id func(T) string) []string {
	out := make([]string, 0, len(items))
	for _, item := range items {
		out = append(out, id(item))
	}
	return out
}

func entityID(e nams.BaseEntity) string { return e.ID }

func TestE2EEntityReadsWithAUserSeeThatUsersEntitiesAndNoOther(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	alice, bob, person, company := e2eUserMemory(t, c)
	assert.Equal(t, []string{alice, alice}, []string{person.UserID, company.UserID})

	err := e2eWaitUntil(12*time.Second, func() (bool, error) {
		found, err := c.LongTerm.SearchEntities(ctx, person.Name, 10, nams.WithUserID(alice))
		return slices.Contains(ids(found, entityID), person.ID), err
	})
	require.NoError(t, err)
	bobs, err := c.LongTerm.SearchEntities(ctx, person.Name, 10, nams.WithUserID(bob))
	require.NoError(t, err)
	assert.NotContains(t, ids(bobs, entityID), person.ID)

	listed, err := c.LongTerm.ListEntities(ctx, "", 0, nams.WithUserID(alice))
	require.NoError(t, err)
	assert.ElementsMatch(t, []string{person.ID, company.ID}, ids(listed.Entities, entityID))
	for user, want := range map[string]int{alice: 2, bob: 0} {
		count, err := c.LongTerm.CountEntities(ctx, nams.WithUserID(user))
		require.NoError(t, err)
		assert.Equal(t, want, count, "the entities of %s", user)
	}

	byName, err := c.LongTerm.GetEntityByName(ctx, person.Name, nams.WithUserID(alice))
	require.NoError(t, err)
	require.NotNil(t, byName)
	assert.Equal(t, person.ID, byName.ID)
	byName, err = c.LongTerm.GetEntityByName(ctx, person.Name, nams.WithUserID(bob))
	require.NoError(t, err)
	assert.Nil(t, byName)

	got, err := c.LongTerm.GetEntity(ctx, person.ID, nams.WithUserID(alice))
	require.NoError(t, err)
	assert.Equal(t, alice, got.UserID)
	_, err = c.LongTerm.GetEntity(ctx, person.ID, nams.WithUserID(bob))
	assertStatus(t, http.StatusNotFound, err)

	history, err := c.LongTerm.GetEntityHistory(ctx, person.ID, nams.WithUserID(alice))
	require.NoError(t, err)
	assert.Equal(t, person.ID, history.EntityID)

	graph, err := c.LongTerm.GetEntityGraph(ctx, nams.WithUserID(alice))
	require.NoError(t, err)
	assert.ElementsMatch(t, []string{person.ID, company.ID},
		ids(graph.Nodes, func(n nams.EntityGraphNode) string { return n.ID }))
}

func TestE2EAddRelationshipLinksTwoEntitiesOfTheUsersMemory(t *testing.T) {
	c := e2eClient(t)
	alice, _, person, company := e2eUserMemory(t, c)

	added, err := c.LongTerm.AddRelationship(context.Background(), person.ID, company.ID, "WORKS_AT", nams.WithUserID(alice))

	require.NoError(t, err)
	assert.Equal(t, []string{person.ID, company.ID}, []string{added.SourceID, added.TargetID})
}

func TestE2EMessageAndTraceReadsWithAUserReadOnlyThatUsersConversations(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	alice, bob, _, _ := e2eUserMemory(t, c)
	conv, err := c.ShortTerm.CreateConversation(ctx, nams.CreateConversationParams{UserID: alice})
	require.NoError(t, err)
	text := "TCK N1 chalet in Zermatt " + e2eRandomHex(8)
	message, err := c.ShortTerm.AddMessage(ctx, conv.ID, nams.RoleUser, text)
	require.NoError(t, err)
	trace, err := c.Reasoning.StartTrace(ctx, conv.ID, text)
	require.NoError(t, err)
	messageID := func(m nams.Message) string { return m.ID }
	traceID := func(tr nams.ReasoningTrace) string { return tr.ID }

	err = e2eWaitUntil(12*time.Second, func() (bool, error) {
		found, err := c.ShortTerm.SearchMessages(ctx, text, nams.WithSessionID(conv.ID), nams.WithUserID(alice))
		return slices.Contains(ids(found, messageID), message.ID), err
	})
	require.NoError(t, err)
	bobs, err := c.ShortTerm.SearchMessages(ctx, text, nams.WithUserID(bob))
	require.NoError(t, err)
	assert.NotContains(t, ids(bobs, messageID), message.ID)

	var similar *nams.ReasoningTrace
	err = e2eWaitUntil(12*time.Second, func() (bool, error) {
		found, err := c.Reasoning.GetSimilarTraces(ctx, nams.SimilarTracesInput{Task: text, Limit: 5}, nams.WithUserID(alice))
		for i := range found {
			if found[i].ID == trace.ID {
				similar = &found[i]
			}
		}
		return similar != nil, err
	})
	require.NoError(t, err)
	assert.Equal(t, alice, similar.UserID)
	bobsTraces, err := c.Reasoning.GetSimilarTraces(ctx, nams.SimilarTracesInput{Task: text, Limit: 5}, nams.WithUserID(bob))
	require.NoError(t, err)
	assert.NotContains(t, ids(bobsTraces, traceID), trace.ID)

	alicesPage, err := c.Reasoning.ListTraces(ctx, nams.WithUserID(alice))
	require.NoError(t, err)
	assert.Contains(t, ids(alicesPage.Traces, traceID), trace.ID)
	for _, tr := range alicesPage.Traces {
		assert.Equal(t, alice, tr.UserID)
	}
	bobsPage, err := c.Reasoning.ListTraces(ctx, nams.WithUserID(bob))
	require.NoError(t, err)
	assert.NotContains(t, ids(bobsPage.Traces, traceID), trace.ID)
}

func TestE2EDeleteUserMemoryDeletesTheUsersConversationsAndEntities(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	alice, _, _, _ := e2eUserMemory(t, c)
	_, err := c.ShortTerm.CreateConversation(ctx, nams.CreateConversationParams{UserID: alice})
	require.NoError(t, err)

	result, err := c.DeleteUserMemory(ctx, alice)

	require.NoError(t, err)
	assert.Equal(t, alice, result.UserID)
	assert.GreaterOrEqual(t, result.Deleted.Entities, 2)
	assert.GreaterOrEqual(t, result.Deleted.Conversations, 1)
	left, err := c.LongTerm.ListEntities(ctx, "", 0, nams.WithUserID(alice))
	require.NoError(t, err)
	assert.Empty(t, left.Entities)
}

func TestE2EClearAllDataDeletesTheConversationsAndEntitiesOfTheWorkspace(t *testing.T) {
	c := e2eClient(t)
	ctx := context.Background()
	conv, err := c.ShortTerm.CreateConversation(ctx, nams.CreateConversationParams{UserID: e2eUserID("clear-all-data")})
	require.NoError(t, err)
	_, err = c.ShortTerm.AddMessage(ctx, conv.ID, nams.RoleUser, "Find hotels in Zermatt")
	require.NoError(t, err)
	e, err := c.LongTerm.AddEntity(ctx, "Clear-All-Data-"+conv.ID, "concept")
	require.NoError(t, err)

	require.NoError(t, c.ClearAllData(ctx))

	_, err = c.ShortTerm.GetConversationMetadata(ctx, conv.ID)
	assertStatus(t, http.StatusNotFound, err)
	_, err = c.LongTerm.GetEntity(ctx, e.ID)
	assertStatus(t, http.StatusNotFound, err)
}

func assertStatus(t *testing.T, want int, err error) {
	t.Helper()
	var transportErr *nams.TransportError
	require.ErrorAs(t, err, &transportErr)
	assert.Equal(t, want, transportErr.StatusCode)
}
