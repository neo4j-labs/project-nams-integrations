package com.neo4jlabs.nams.auth;

import com.neo4jlabs.nams.MemoryClient;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * API-key management and token refresh. Obtained from {@link MemoryClient#auth()}. The
 * hosted key routes accept a user token or an admin key; a workspace key gets HTTP 403.
 */
public interface AuthClient {
    /**
     * Lists API keys without their plaintext. The hosted service takes no workspace
     * filter, so REST sends none.
     *
     * @param workspaceId the workspace whose keys to list
     * @return a future containing an immutable list of keys
     */
    CompletableFuture<List<ApiKey>> listApiKeys(String workspaceId);

    /**
     * Creates an API key. Its plaintext is returned only here.
     *
     * @param key the label, scopes, and workspace
     * @return a future containing the new key with its plaintext
     */
    CompletableFuture<ApiKey> createApiKey(NewApiKey key);

    /**
     * Revokes an API key.
     *
     * @param keyId the key to revoke
     * @return a future that completes with null when the key is revoked
     */
    CompletableFuture<Void> revokeApiKey(String keyId);

    /**
     * Reads the plaintext of a stored API key. The hosted service takes no workspace,
     * so REST sends none.
     *
     * @param keyId the key to reveal
     * @param workspaceId the key's workspace
     * @return a future containing the key with its plaintext
     */
    CompletableFuture<ApiKey> revealApiKey(String keyId, String workspaceId);

    /**
     * Exchanges a refresh token for a new access token and refresh token. A refresh token that
     * NAMS refuses, such as one from an MCP OAuth grant, fails with an
     * {@link com.neo4jlabs.nams.exception.AuthenticationException}.
     *
     * @param refreshToken the refresh token to use
     * @return a future containing the new tokens
     */
    CompletableFuture<AccessTokenPair> refreshAccessToken(String refreshToken);
}
