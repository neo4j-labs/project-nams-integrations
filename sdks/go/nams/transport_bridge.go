package nams

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"
)

// restOnly holds the methods of the hosted REST API that the TCK bridge
// protocol has no method for.
var restOnly = map[string]bool{
	"list_api_keys":          true,
	"create_api_key":         true,
	"revoke_api_key":         true,
	"rotate_api_key":         true,
	"reveal_api_key":         true,
	"refresh_access_token":   true,
	"get_extraction_status":  true,
	"expand_graph":           true,
	"count_entities":         true,
	"bulk_add_entities":      true,
	"bulk_add_relationships": true,
	"delete_user_memory":     true,

	"get_skill_capabilities":     true,
	"generate_skill":             true,
	"get_skill_run":              true,
	"list_skills":                true,
	"get_skill":                  true,
	"review_skill":               true,
	"publish_skill":              true,
	"delete_skill":               true,
	"list_published_skills":      true,
	"download_skill":             true,
	"verify_skill":               true,
	"explain_skill_provenance":   true,
	"get_skill_drift":            true,
	"get_skill_governance":       true,
	"preview_skill_edit":         true,
	"commit_skill_edit":          true,
	"extract_skill_subprocedure": true,

	"list_ontologies":        true,
	"get_ontology_version":   true,
	"get_ontology":           true,
	"get_active_ontology":    true,
	"clone_ontology":         true,
	"create_ontology":        true,
	"update_ontology":        true,
	"activate_ontology":      true,
	"delete_ontology":        true,
	"import_ontology":        true,
	"diff_ontology":          true,
	"migrate_ontology":       true,
	"get_ontology_migration": true,
	"list_pending_types":     true,
	"map_pending_type":       true,

	"search_steps":          true,
	"link_trace_to_message": true,

	"create_workspace":                      true,
	"list_workspaces":                       true,
	"get_workspace":                         true,
	"rename_workspace":                      true,
	"delete_workspace":                      true,
	"provision_workspace":                   true,
	"reprovision_workspace":                 true,
	"list_workspace_archives":               true,
	"list_workspace_members":                true,
	"invite_workspace_member":               true,
	"remove_workspace_member":               true,
	"list_workspace_invitations":            true,
	"revoke_workspace_invitation":           true,
	"list_my_invitations":                   true,
	"accept_invitation":                     true,
	"decline_invitation":                    true,
	"leave_workspace":                       true,
	"get_workspace_database":                true,
	"switch_workspace_database":             true,
	"test_workspace_database_connection":    true,
	"reveal_workspace_database_credentials": true,
	"get_resolution_config":                 true,
	"set_resolution_config":                 true,
	"get_relations_config":                  true,
	"set_relations_config":                  true,
	"list_reviews":                          true,
	"get_review_stats":                      true,
	"decide_review":                         true,
	"reopen_review":                         true,
}

// restOnlyParams holds the params that only NAMS takes: the TCK bridge
// protocol has no field for them in these methods.
var restOnlyParams = map[string][]string{
	"list_conversations":  {"cursor"},
	"delete_conversation": {"purge"},
	"add_entity":          {"properties"},
	"search_entities":     {"type"},
	"get_entity_by_name":  {"type"},
	"list_entities":       {"sort", "order", "cursor", "from", "to"},
	"get_entity_graph":    {"limit", "type", "from", "to"},
	"add_relationship":    {"confidence"},
	"start_trace":         {"metadata", "triggered_by_message_id"},
	"record_step":         {"trace_id", "metadata"},
	"record_tool_call":    {"message_id", "touched_entity_ids"},
	"complete_trace":      {"error_kind", "metrics", "related_entity_ids"},
	"list_traces":         {"offset"},
	"get_similar_traces":  {"min_score", "session_id"},
	"cypher_query":        {"offset"},

	"get_related_entities": {"limit"},
}

// takesUser is the only bridge method that the TCK bridge protocol gives a
// user.
const takesUser = "create_conversation"

// bridgeTransport speaks the TCK bridge protocol.
type bridgeTransport struct {
	endpoint   string
	apiKey     string
	headers    map[string]string
	httpClient *http.Client
}

func newBridgeTransport(cfg config, timeout time.Duration) *bridgeTransport {
	return &bridgeTransport{
		endpoint:   strings.TrimRight(cfg.endpoint, "/"),
		apiKey:     cfg.apiKey,
		headers:    cfg.headers,
		httpClient: &http.Client{Timeout: timeout},
	}
}

func (t *bridgeTransport) Connect(ctx context.Context) error {
	var result map[string]any
	return t.Call(ctx, "setup", nil, &result)
}

func (*bridgeTransport) Close(context.Context) error { return nil }

func (t *bridgeTransport) Call(ctx context.Context, method string, params map[string]any, result any) error {
	if restOnly[method] {
		return &NotSupportedError{MemoryError{Message: fmt.Sprintf("method %q is not supported by BridgeTransport: it is REST-only", method)}}
	}
	if _, user := params["user_id"]; user && method != takesUser {
		return &NotSupportedError{MemoryError{Message: fmt.Sprintf("method %q takes no user on BridgeTransport: a user is REST-only", method)}}
	}
	for _, param := range restOnlyParams[method] {
		if _, ok := params[param]; ok {
			return &NotSupportedError{MemoryError{Message: fmt.Sprintf("method %q takes no %q on BridgeTransport: it is REST-only", method, param)}}
		}
	}
	body, err := json.Marshal(params)
	if err != nil {
		return &MemoryError{Message: "failed to marshal request", Cause: err}
	}

	url := fmt.Sprintf("%s/%s", t.endpoint, method)
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, url, bytes.NewReader(body))
	if err != nil {
		return &ConnectionError{MemoryError{Message: "failed to create request", Cause: err}}
	}

	req.Header.Set("Content-Type", "application/json")
	for k, v := range t.headers {
		req.Header.Set(k, v)
	}
	if t.apiKey != "" {
		req.Header.Set("Authorization", "Bearer "+t.apiKey)
	}

	resp, err := t.httpClient.Do(req)
	if err != nil {
		return &ConnectionError{MemoryError{Message: fmt.Sprintf("request to %s failed", url), Cause: err}}
	}
	defer resp.Body.Close()

	if resp.StatusCode == 401 || resp.StatusCode == 403 {
		return &AuthenticationError{MemoryError: MemoryError{Message: fmt.Sprintf("authentication failed: %d", resp.StatusCode)}}
	}

	if resp.StatusCode == 204 {
		return nil
	}

	respBody, err := io.ReadAll(resp.Body)
	if err != nil {
		return &MemoryError{Message: "failed to read response", Cause: err}
	}

	if resp.StatusCode >= 400 {
		var errResp struct {
			Error string `json:"error"`
		}
		if json.Unmarshal(respBody, &errResp) == nil && errResp.Error != "" {
			return &TransportError{
				MemoryError: MemoryError{Message: fmt.Sprintf("%s failed: %s", method, errResp.Error)},
				StatusCode:  resp.StatusCode,
			}
		}
		return &TransportError{
			MemoryError: MemoryError{Message: fmt.Sprintf("%s failed: HTTP %d", method, resp.StatusCode)},
			StatusCode:  resp.StatusCode,
		}
	}

	if result != nil && len(respBody) > 0 {
		if err := json.Unmarshal(respBody, result); err != nil {
			return &MemoryError{Message: "failed to decode response", Cause: err}
		}
	}

	return nil
}
