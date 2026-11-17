package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.BridgeCalls.instant;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.auth.AccessTokenPair;
import com.neo4jlabs.nams.auth.ApiKey;
import com.neo4jlabs.nams.auth.AuthClient;
import com.neo4jlabs.nams.auth.NewApiKey;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** API-key management and token refresh over the TCK bridge protocol. */
final class BridgeAuthClient implements AuthClient {
    private final BridgeCalls bridge;

    BridgeAuthClient(BridgeCalls bridge) {
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<List<ApiKey>> listApiKeys(String workspaceId) {
        return bridge.call(
                "listApiKeys",
                "list_api_keys",
                () -> new WorkspaceRequest(workspaceId),
                KeyResponse[].class,
                response -> Arrays.stream(response)
                        .map(key -> Objects.requireNonNull(key, "key").apiKey())
                        .toList());
    }

    @Override
    public CompletableFuture<ApiKey> createApiKey(NewApiKey key) {
        return bridge.call(
                "createApiKey",
                "create_api_key",
                () -> new CreateKeyRequest(key.label(), key.scopes(), key.workspaceId()),
                KeyResponse.class,
                KeyResponse::apiKey);
    }

    @Override
    public CompletableFuture<Void> revokeApiKey(String keyId) {
        return bridge.call("revokeApiKey", "revoke_api_key", () -> new KeyRequest(keyId, null), null, ignored -> null);
    }

    @Override
    public CompletableFuture<ApiKey> revealApiKey(String keyId, String workspaceId) {
        return bridge.call(
                "revealApiKey",
                "reveal_api_key",
                () -> new KeyRequest(keyId, workspaceId),
                KeyResponse.class,
                KeyResponse::apiKey);
    }

    @Override
    public CompletableFuture<AccessTokenPair> refreshAccessToken(String refreshToken) {
        return bridge.call(
                "refreshAccessToken",
                "refresh_access_token",
                () -> new RefreshRequest(refreshToken),
                TokenResponse.class,
                response -> new AccessTokenPair(response.accessToken(), response.refreshToken(), response.expiresIn()));
    }

    private record WorkspaceRequest(
            @JsonProperty("workspace_id") String workspaceId) {}

    private record CreateKeyRequest(
            String label,
            List<String> scopes,
            @JsonProperty("workspace_id") String workspaceId) {}

    private record KeyRequest(
            @JsonProperty("key_id") String keyId,
            @JsonProperty("workspace_id") String workspaceId) {}

    private record RefreshRequest(
            @JsonProperty("refresh_token") String refreshToken) {}

    private record TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("refresh_token") String refreshToken,
            @JsonProperty("expires_in") Long expiresIn) {}

    private record KeyResponse(
            String id,
            String label,
            List<String> scopes,
            @JsonProperty("workspace_id") String workspaceId,
            @JsonProperty("created_at") String createdAt,
            @JsonProperty("expires_at") String expiresAt,
            String key) {
        ApiKey apiKey() {
            return new ApiKey(id, label, scopes, workspaceId, instant(createdAt), instant(expiresAt), key);
        }
    }
}
