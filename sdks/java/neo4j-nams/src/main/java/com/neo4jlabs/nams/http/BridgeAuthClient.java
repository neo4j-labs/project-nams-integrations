package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.auth.AccessTokenPair;
import com.neo4jlabs.nams.auth.ApiKey;
import com.neo4jlabs.nams.auth.AuthClient;
import com.neo4jlabs.nams.auth.NewApiKey;
import com.neo4jlabs.nams.exception.NotSupportedException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The auth namespace over the TCK bridge protocol, which has no API-key or token refresh method: each operation fails
 * with {@link NotSupportedException} before any request.
 */
final class BridgeAuthClient implements AuthClient {
    private final BridgeCalls bridge;

    BridgeAuthClient(BridgeCalls bridge) {
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<List<ApiKey>> listApiKeys() {
        return bridge.notSupported("listApiKeys");
    }

    @Override
    public CompletableFuture<ApiKey> createApiKey(NewApiKey key) {
        return bridge.notSupported("createApiKey");
    }

    @Override
    public CompletableFuture<Void> revokeApiKey(String keyId) {
        return bridge.notSupported("revokeApiKey");
    }

    @Override
    public CompletableFuture<ApiKey> rotateApiKey(String keyId) {
        return bridge.notSupported("rotateApiKey");
    }

    @Override
    public CompletableFuture<ApiKey> revealApiKey(String keyId) {
        return bridge.notSupported("revealApiKey");
    }

    @Override
    public CompletableFuture<AccessTokenPair> refreshAccessToken(String refreshToken) {
        return bridge.notSupported("refreshAccessToken");
    }
}
