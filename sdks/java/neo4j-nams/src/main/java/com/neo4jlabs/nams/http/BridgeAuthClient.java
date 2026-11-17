package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.BridgeCalls.instant;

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
                response ->
                        new AccessTokenPair(response.access_token(), response.refresh_token(), response.expires_in()));
    }

    private record WorkspaceRequest(String workspace_id) {}

    private record CreateKeyRequest(String label, List<String> scopes, String workspace_id) {}

    private record KeyRequest(String key_id, String workspace_id) {}

    private record RefreshRequest(String refresh_token) {}

    private record TokenResponse(String access_token, String refresh_token, Long expires_in) {}

    private record KeyResponse(
            String id,
            String label,
            List<String> scopes,
            String workspace_id,
            String created_at,
            String expires_at,
            String key) {
        ApiKey apiKey() {
            return new ApiKey(id, label, scopes, workspace_id, instant(created_at), instant(expires_at), key);
        }
    }
}
