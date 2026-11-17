//go:build e2e

// Provenance tagging for e2e tests.
//
// Every conversation, entity, and reasoning step the e2e suite creates is
// tagged with metadata that traces it back to:
//
//   - the language client            (tck_client)
//   - the specific test              (tck_test)
//   - the GitHub Actions run         (tck_run_id, tck_run_attempt)
//   - the commit SHA + branch        (tck_sha, tck_branch)
//   - the suite start time           (tck_started_at)
//   - the runner / hostname          (tck_host)
//
// Querying provenance after the fact (with workspace-admin Cypher access):
//
//	MATCH (c:Conversation) WHERE c.metadata.tck_run_id = '12345' RETURN c
//	MATCH (e:Entity) WHERE e.description STARTS WITH '[tck:go' RETURN e
//	MATCH (s:AgentStep) WHERE s.reasoning STARTS WITH 'TCK e2e' RETURN s

package nams_test

import (
	"context"
	"encoding/json"
	"fmt"
	"maps"
	"os"
	"sync"
	"testing"
	"time"

	"github.com/stretchr/testify/require"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

const tckClientName = "go"

var runInfo = sync.OnceValue(func() map[string]any {
	sha := os.Getenv("GITHUB_SHA")
	if sha == "" {
		sha = "local"
	}
	if len(sha) > 7 {
		sha = sha[:7]
	}
	host := os.Getenv("RUNNER_NAME")
	if host == "" {
		// The tag only describes the run, so it may be empty.
		host, _ = os.Hostname()
	}
	return map[string]any{
		"tck_client":      tckClientName,
		"tck_run_id":      defaultEnv("GITHUB_RUN_ID", "local"),
		"tck_run_attempt": defaultEnv("GITHUB_RUN_ATTEMPT", "1"),
		"tck_workflow":    defaultEnv("GITHUB_WORKFLOW", "local"),
		"tck_sha":         sha,
		"tck_branch":      defaultEnv("GITHUB_REF_NAME", "local"),
		"tck_started_at":  time.Now().UTC().Format(time.RFC3339),
		"tck_host":        host,
	}
})

// tckRunInfo returns a copy of the run's provenance, for the caller to add to.
func tckRunInfo() map[string]any {
	return maps.Clone(runInfo())
}

func defaultEnv(name, fallback string) string {
	if v := os.Getenv(name); v != "" {
		return v
	}
	return fallback
}

// tckMetadataFor returns the per-test metadata bundle.
func tckMetadataFor(testName string, extra map[string]any) map[string]any {
	out := tckRunInfo()
	out["tck_test"] = testName
	for k, v := range extra {
		out[k] = v
	}
	return out
}

// tckTagDescription prefixes an entity description with a searchable
// provenance tag.
func tckTagDescription(testName, description string) string {
	info := tckRunInfo()
	return fmt.Sprintf("[tck:%s:%s:%s] %s",
		info["tck_client"], info["tck_run_id"], testName, description)
}

func tckProvenanceReasoning(testName, phase string) string {
	info := tckRunInfo()
	return fmt.Sprintf("TCK e2e test %s: %s [client=%s, run=%s, sha=%s, branch=%s]",
		phase, testName,
		info["tck_client"], info["tck_run_id"], info["tck_sha"], info["tck_branch"])
}

func tckProvenanceResult(t *testing.T, testName string, extra map[string]any) string {
	t.Helper()
	buf, err := json.Marshal(tckMetadataFor(testName, extra))
	require.NoError(t, err)
	return string(buf)
}

// tckRecordProvenanceStep is the best-effort hook called after a test
// fixture creates a conversation. It records a reasoning step on the
// conversation tying it back to the test/run/sha. A failure is logged, and
// does not fail the test.
func tckRecordProvenanceStep(t *testing.T, c *nams.Client, conversationID, testName, phase, action string) {
	t.Helper()
	_, err := c.Reasoning.RecordStep(context.Background(), nams.RecordStepInput{
		ConversationID: conversationID,
		Reasoning:      tckProvenanceReasoning(testName, phase),
		ActionTaken:    action,
		Result:         tckProvenanceResult(t, testName, map[string]any{"conversation_id": conversationID}),
	})
	if err != nil {
		t.Logf("record the provenance step of %s: %v", conversationID, err)
	}
}
