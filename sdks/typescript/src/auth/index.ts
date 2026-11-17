/**
 * Auth & API-key management — hosted service only.
 *
 * Static `nams_*` keys can be created, listed, rotated, revealed, and revoked.
 * The key methods accept a user token or an admin key: NAMS answers a
 * workspace key or an MCP OAuth token with 403 (`ForbiddenError`). OAuth
 * refresh-token rotation is also exposed for clients running PKCE flows.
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

  /** List the caller's API keys, of every workspace, without their plaintext. */
  async listApiKeys(): Promise<ApiKey[]> {
    const wire = await this.transport.request<WireApiKey[]>("list_api_keys", {});
    return (wire ?? []).map(toApiKey);
  }

  /**
   * Create an API key. NAMS sets its scopes from the category. The plaintext
   * is returned only here.
   */
  async createApiKey(input: CreateApiKeyInput): Promise<ApiKey> {
    const wire = await this.transport.request<WireApiKey>("create_api_key", {
      label: input.label,
      category: input.category,
      workspace_id: input.workspaceId,
      allow_provision: input.allowProvision,
    });
    return toApiKey(wire);
  }

  /** Revoke (delete) an API key by id. */
  async revokeApiKey(keyId: string): Promise<void> {
    await this.transport.request("revoke_api_key", { key_id: keyId });
  }

  /** Rotate a key: mint a replacement and revoke the old one. Plaintext returned once. */
  async rotateApiKey(keyId: string): Promise<ApiKey> {
    const wire = await this.transport.request<WireApiKey>("rotate_api_key", { key_id: keyId });
    return toApiKey(wire);
  }

  /** Reveal the plaintext value of a stored API key. */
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
