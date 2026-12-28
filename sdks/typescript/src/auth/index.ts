/**
 * Auth & API-key management — hosted service only.
 *
 * Static `nams_*` keys can be created, listed, rotated, revealed, and revoked.
 * NAMS decides which credential may call each key method, and refuses another
 * with 403 (`ForbiddenError`). A user token may call them all; a Workspace API
 * key or an MCP OAuth token, none. OAuth refresh-token rotation is also exposed
 * for clients running PKCE flows.
 */

import type { Transport } from "../transport/index.js";
import type { AccessTokenPair, ApiKey, ApiKeyCategory, CreateApiKeyInput } from "../types.js";

interface WireApiKey {
  id: string;
  label: string;
  category?: ApiKeyCategory;
  scopes?: string[];
  workspace_id?: string;
  created_at?: string;
  expires_at?: string;
  revoked_at?: string;
  key?: string;
}

interface WireTokenPair {
  access_token: string;
  refresh_token: string;
  expires_in?: number;
}

function toApiKey(w: WireApiKey): ApiKey {
  return {
    id: w.id,
    label: w.label,
    category: w.category,
    scopes: w.scopes ?? [],
    workspaceId: w.workspace_id,
    createdAt: w.created_at,
    expiresAt: w.expires_at,
    revokedAt: w.revoked_at,
    key: w.key,
  };
}

export class AuthClient {
  constructor(private readonly transport: Transport) {}

  /**
   * List the caller's API keys, of every workspace, without their plaintext.
   * Needs a user token or an Admin API key.
   */
  async listApiKeys(): Promise<ApiKey[]> {
    const wire = await this.transport.request<WireApiKey[]>("list_api_keys", {});
    return (wire ?? []).map(toApiKey);
  }

  /**
   * Create an API key. NAMS sets its scopes from the category, and returns the
   * plaintext, which `listApiKeys` leaves out.
   *
   * Needs a user token, or an Admin API key that does not expire before the
   * new key: for a later expiry NAMS answers 400 `invalid_expires_in_minutes`
   * (`BadRequestError`), and a key without `expiresInMinutes` lives 90 days. A
   * Lifecycle API key creates only workspace keys, for workspaces that it
   * created.
   */
  async createApiKey(input: CreateApiKeyInput): Promise<ApiKey> {
    const wire = await this.transport.request<WireApiKey>("create_api_key", {
      label: input.label,
      category: input.category,
      workspace_id: input.workspaceId,
      allow_provision: input.allowProvision,
      expires_in_minutes: input.expiresInMinutes,
    });
    return toApiKey(wire);
  }

  /** Revoke (delete) an API key by id. Needs a user token or an Admin API key. */
  async revokeApiKey(keyId: string): Promise<void> {
    await this.transport.request("revoke_api_key", { key_id: keyId });
  }

  /**
   * Rotate a key: mint a replacement with its label, scopes and lifetime, which
   * starts again, and revoke the old one. Returns the new plaintext. Needs a
   * user token: no API key can rotate a key, itself included.
   */
  async rotateApiKey(keyId: string): Promise<ApiKey> {
    const wire = await this.transport.request<WireApiKey>("rotate_api_key", { key_id: keyId });
    return toApiKey(wire);
  }

  /**
   * Reveal the plaintext value of a stored API key. Needs a user token, or an
   * Admin API key that reveals itself.
   */
  async revealApiKey(keyId: string): Promise<ApiKey> {
    const wire = await this.transport.request<WireApiKey>("reveal_api_key", { key_id: keyId });
    return toApiKey(wire);
  }

  /**
   * Exchange a refresh token for a fresh access/refresh pair. A refresh token
   * that NAMS refuses, such as one from an MCP OAuth grant, rejects with an
   * `AuthenticationError`.
   */
  async refreshAccessToken(refreshToken: string): Promise<AccessTokenPair> {
    const wire = await this.transport.request<WireTokenPair>("refresh_access_token", {
      refresh_token: refreshToken,
    });
    return {
      accessToken: wire.access_token,
      refreshToken: wire.refresh_token,
      expiresIn: wire.expires_in,
    };
  }
}
