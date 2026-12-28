package nams

import "context"

// AuthClient provides API-key and OAuth refresh management. Hosted only.
//
// NAMS decides which credential may call each key method, and refuses another
// with 403 (ErrForbidden). A user token may call them all; a Workspace API key
// or an MCP OAuth token, none.
type AuthClient struct {
	transport Transport
}

// ListAPIKeys lists the caller's API keys, of every workspace, without their
// plaintext. It needs a user token or an Admin API key.
func (a *AuthClient) ListAPIKeys(ctx context.Context) ([]APIKey, error) {
	var result []APIKey
	if err := a.transport.Call(ctx, "list_api_keys", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// CreateAPIKeyInput is the input to CreateAPIKey. A workspace key needs
// WorkspaceID; NAMS refuses WorkspaceID and AllowProvision for another key.
type CreateAPIKeyInput struct {
	Label    string
	Category APIKeyCategory
	// WorkspaceID binds a workspace key to its workspace.
	WorkspaceID string
	// AllowProvision lets a workspace key provision its workspace's managed
	// database.
	AllowProvision bool
	// ExpiresInMinutes is the key's lifetime, from 5 to 1440; CreateAPIKey
	// fails with a *ValidationError for another value. A key without one lives
	// 90 days.
	ExpiresInMinutes *int
}

// CreateAPIKey creates an API key; NAMS sets its scopes from its category. The
// result has the plaintext, which ListAPIKeys leaves out.
//
// It needs a user token, or an Admin API key that does not expire before the
// new key: for a later expiry NAMS answers 400 invalid_expires_in_minutes
// (ErrBadRequest). A Lifecycle API key creates only workspace keys, for
// workspaces that it created.
func (a *AuthClient) CreateAPIKey(ctx context.Context, in CreateAPIKeyInput) (*APIKey, error) {
	params := map[string]any{"label": in.Label, "category": in.Category}
	if in.WorkspaceID != "" {
		params["workspace_id"] = in.WorkspaceID
	}
	if in.AllowProvision {
		params["allow_provision"] = true
	}
	if in.ExpiresInMinutes != nil {
		params["expires_in_minutes"] = *in.ExpiresInMinutes
	}
	var result APIKey
	if err := a.transport.Call(ctx, "create_api_key", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// RevokeAPIKey revokes (deletes) an API key by id. It needs a user token or an
// Admin API key.
func (a *AuthClient) RevokeAPIKey(ctx context.Context, keyID string) error {
	return a.transport.Call(ctx, "revoke_api_key", map[string]any{
		"key_id": keyID,
	}, nil)
}

// RotateAPIKey mints a key with the label and scopes of keyID, and its lifetime
// from the start, revokes keyID, and returns the new key with its plaintext. It
// needs a user token: no API key can rotate a key, itself included.
func (a *AuthClient) RotateAPIKey(ctx context.Context, keyID string) (*APIKey, error) {
	var result APIKey
	if err := a.transport.Call(ctx, "rotate_api_key", map[string]any{
		"key_id": keyID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// RevealAPIKey returns the plaintext value of a stored API key. It needs a user
// token, or an Admin API key that reveals itself.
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
