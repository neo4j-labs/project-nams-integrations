package com.neo4jlabs.nams.auth;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.exception.AuthenticationException;
import com.neo4jlabs.nams.exception.BadRequestException;
import com.neo4jlabs.nams.exception.ForbiddenException;
import com.neo4jlabs.nams.exception.NotSupportedException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * API-key management and token refresh. Obtained from {@link MemoryClient#auth()}. The key operations and token refresh
 * are hosted-only: on the bridge transport they fail with {@link NotSupportedException} before any request.
 *
 * <p>The service decides which credential may call each key operation, and refuses another with
 * {@link ForbiddenException}. A user token may call them all; a Workspace API key or an MCP OAuth token, none.
 */
public interface AuthClient {
    /**
     * Lists the caller's API keys, of every workspace, without their plaintext. Needs a user token or an Admin API key.
     *
     * @return a future containing an immutable list of keys
     */
    CompletableFuture<List<ApiKey>> listApiKeys();

    /**
     * Creates an API key. The service sets its scopes from its category.
     *
     * <p>Needs a user token, or an Admin API key that does not expire before the new key: for a later expiry the service
     * answers 400 {@code invalid_expires_in_minutes}, a {@link BadRequestException}. A Lifecycle API key creates only
     * workspace keys, for workspaces that it created.
     *
     * @param key the label, category, workspace, {@code allowProvision} and lifetime
     * @return a future containing the new key with its plaintext, which {@link #listApiKeys()} leaves out
     * @throws IllegalArgumentException on REST, if the lifetime is outside 5 through 1440 minutes; thrown before this
     *     method returns a future
     */
    CompletableFuture<ApiKey> createApiKey(NewApiKey key);

    /**
     * Revokes an API key. Needs a user token or an Admin API key.
     *
     * @param keyId the key to revoke
     * @return a future that completes with null when the key is revoked
     */
    CompletableFuture<Void> revokeApiKey(String keyId);

    /**
     * Mints a key with the label and scopes of a key, and its lifetime from the start, and revokes that key. Needs a
     * user token: no API key can rotate a key, itself included.
     *
     * @param keyId the key to rotate
     * @return a future containing the new key with its plaintext
     */
    CompletableFuture<ApiKey> rotateApiKey(String keyId);

    /**
     * Reads the plaintext of a stored API key. Needs a user token, or an Admin API key that reveals itself.
     *
     * @param keyId the key to reveal
     * @return a future containing the key with its plaintext
     */
    CompletableFuture<ApiKey> revealApiKey(String keyId);

    /**
     * Exchanges a refresh token for a new access token and refresh token. A refresh token that
     * NAMS refuses, such as one from an MCP OAuth grant, fails with an {@link AuthenticationException}.
     *
     * @param refreshToken the refresh token to use
     * @return a future containing the new tokens
     */
    CompletableFuture<AccessTokenPair> refreshAccessToken(String refreshToken);
}
