package nams

import "context"

// AuthClient provides API-key and OAuth refresh management. Hosted only. The
// key methods accept a user token or an admin key: NAMS answers a workspace
// key or an MCP OAuth token with 403.
type AuthClient struct {
	transport Transport
}

// ListAPIKeys lists the caller's API keys, of every workspace, without their
// plaintext.
func (a *AuthClient) ListAPIKeys(ctx context.Context) ([]APIKey, error) {
	var result []APIKey
	if err := a.transport.Call(ctx, "list_api_keys", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// CreateAPIKeyInput is the input to CreateAPIKey. A workspace key needs
// WorkspaceID; NAMS refuses WorkspaceID and AllowProvision for an admin key.
type CreateAPIKeyInput struct {
	Label    string
	Category APIKeyCategory
	// WorkspaceID binds a workspace key to its workspace.
	WorkspaceID string
	// AllowProvision lets a workspace key provision its workspace's managed
	// database.
	AllowProvision bool
}

// CreateAPIKey creates an API key; NAMS sets its scopes from its category.
// The plaintext is returned only here.
func (a *AuthClient) CreateAPIKey(ctx context.Context, in CreateAPIKeyInput) (*APIKey, error) {
	params := map[string]any{"label": in.Label, "category": in.Category}
	if in.WorkspaceID != "" {
		params["workspace_id"] = in.WorkspaceID
	}
	if in.AllowProvision {
		params["allow_provision"] = true
	}
	var result APIKey
	if err := a.transport.Call(ctx, "create_api_key", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// RevokeAPIKey revokes (deletes) an API key by id.
func (a *AuthClient) RevokeAPIKey(ctx context.Context, keyID string) error {
	return a.transport.Call(ctx, "revoke_api_key", map[string]any{
		"key_id": keyID,
	}, nil)
}

// RotateAPIKey mints a key with the label and scopes of keyID, revokes keyID,
// and returns the new key with its plaintext.
func (a *AuthClient) RotateAPIKey(ctx context.Context, keyID string) (*APIKey, error) {
	var result APIKey
	if err := a.transport.Call(ctx, "rotate_api_key", map[string]any{
		"key_id": keyID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// RevealAPIKey returns the plaintext value of a stored API key.
func (a *AuthClient) RevealAPIKey(ctx context.Context, keyID string) (*APIKey, error) {
	var result APIKey
	if err := a.transport.Call(ctx, "reveal_api_key", map[string]any{
		"key_id": keyID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// RefreshAccessToken exchanges a refresh token for a fresh access/refresh pair.
// A refresh token that NAMS refuses, such as one from an MCP OAuth grant, fails
// with an *AuthenticationError.
func (a *AuthClient) RefreshAccessToken(ctx context.Context, refreshToken string) (*AccessTokenPair, error) {
	var result AccessTokenPair
	if err := a.transport.Call(ctx, "refresh_access_token", map[string]any{
		"refresh_token": refreshToken,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}
