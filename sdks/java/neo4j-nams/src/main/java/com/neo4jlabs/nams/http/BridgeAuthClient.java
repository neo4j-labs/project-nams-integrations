package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.auth.AccessTokenPair;
import com.neo4jlabs.nams.auth.ApiKey;
import com.neo4jlabs.nams.auth.AuthClient;
import com.neo4jlabs.nams.auth.NewApiKey;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Token refresh over the TCK bridge protocol, which has no API-key methods. */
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
        return bridge.call("refreshAccessToken", "refresh_access_token", () -> new RefreshRequest(refreshToken),
                TokenResponse.class, response -> new AccessTokenPair(response.access_token(),
                        response.refresh_token(), response.expires_in()));
    }

    private record RefreshRequest(String refresh_token) {}

    private record TokenResponse(String access_token, String refresh_token, Long expires_in) {}
}
