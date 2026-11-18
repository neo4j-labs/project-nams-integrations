package com.neo4jlabs.nams.auth;

import com.neo4jlabs.nams.MemoryClient;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * API-key management and token refresh. Obtained from {@link MemoryClient#auth()}. The hosted key routes accept a user
 * token or an admin key; a workspace key gets HTTP 403. The key operations and token refresh are hosted-only: on the
 * bridge transport they fail with {@link com.neo4jlabs.nams.exception.NotSupportedException} before any request.
 */
public interface AuthClient {
    /**
     * Lists the caller's API keys, of every workspace, without their plaintext.
     *
     * @return a future containing an immutable list of keys
     */
    CompletableFuture<List<ApiKey>> listApiKeys();

    /**
     * Creates an API key. The service sets its scopes from its category. Its plaintext is returned only here.
     *
     * @param key the label, category, workspace, and {@code allowProvision}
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
     * Mints a key with the label and scopes of a key, and revokes that key.
     *
     * @param keyId the key to rotate
     * @return a future containing the new key with its plaintext
     */
    CompletableFuture<ApiKey> rotateApiKey(String keyId);

    /**
     * Reads the plaintext of a stored API key.
     *
     * @param keyId the key to reveal
     * @return a future containing the key with its plaintext
     */
    CompletableFuture<ApiKey> revealApiKey(String keyId);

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
