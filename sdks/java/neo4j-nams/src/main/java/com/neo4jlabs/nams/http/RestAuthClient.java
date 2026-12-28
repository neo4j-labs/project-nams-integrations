package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.RestCalls.instant;
import static com.neo4jlabs.nams.http.RestCalls.nullToEmpty;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.auth.AccessTokenPair;
import com.neo4jlabs.nams.auth.ApiKey;
import com.neo4jlabs.nams.auth.ApiKeyCategory;
import com.neo4jlabs.nams.auth.AuthClient;
import com.neo4jlabs.nams.auth.NewApiKey;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** API-key management and token refresh over the hosted REST API. */
final class RestAuthClient implements AuthClient {
    private static final int MIN_LIFETIME_MINUTES = 5;
    private static final int MAX_LIFETIME_MINUTES = 1440;

    private final RestCalls rest;

    RestAuthClient(RestCalls rest) {
        this.rest = rest;
    }

    @Override
    public CompletableFuture<List<ApiKey>> listApiKeys() {
        return rest.get(
                "listApiKeys",
                "/auth/api-keys",
                Map.of(),
                KeysResponse.class,
                response -> nullToEmpty(response.keys()).stream()
                        .map(key -> Objects.requireNonNull(key, "key").apiKey())
                        .toList());
    }

    @Override
    public CompletableFuture<ApiKey> createApiKey(NewApiKey key) {
        var minutes = key.expiresInMinutes();
        if (minutes != null && (minutes < MIN_LIFETIME_MINUTES || minutes > MAX_LIFETIME_MINUTES)) {
            throw new IllegalArgumentException(
                    "createApiKey needs expiresInMinutes from 5 to 1440 on the REST transport: NAMS requires it");
        }
        return rest.post(
                "createApiKey",
                "/auth/api-keys",
                Map.of(),
                new CreateKeyRequest(
                        key.label(),
                        key.category().wireValue(),
                        key.workspaceId(),
                        key.allowProvision() ? Boolean.TRUE : null,
                        minutes),
                KeyResponse.class,
                KeyResponse::apiKey);
    }

    @Override
    public CompletableFuture<Void> revokeApiKey(String keyId) {
        return rest.delete("revokeApiKey", "/auth/api-keys/{keyId}", Map.of("keyId", keyId), null, ignored -> null);
    }

    @Override
    public CompletableFuture<ApiKey> rotateApiKey(String keyId) {
        return rest.postWithoutBody(
                "rotateApiKey",
                "/auth/api-keys/{keyId}/rotate",
                Map.of("keyId", keyId),
                KeyResponse.class,
                KeyResponse::apiKey);
    }

    @Override
    public CompletableFuture<ApiKey> revealApiKey(String keyId) {
        return rest.get(
                "revealApiKey",
                "/auth/api-keys/{keyId}/reveal",
                Map.of("keyId", keyId),
                KeyResponse.class,
                KeyResponse::apiKey);
    }

    /** The service names the access token {@code token} and sends no lifetime. */
    @Override
    public CompletableFuture<AccessTokenPair> refreshAccessToken(String refreshToken) {
        return rest.post(
                "refreshAccessToken",
                "/auth/refresh",
                Map.of(),
                new RefreshRequest(refreshToken),
                RefreshResponse.class,
                response -> new AccessTokenPair(response.token(), response.refreshToken(), null));
    }

    private record CreateKeyRequest(
            String label, String category, String workspaceId, Boolean allowProvision, Integer expiresInMinutes) {}

    private record RefreshRequest(
            @JsonProperty("refresh_token") String refreshToken) {}

    private record RefreshResponse(
            String token, @JsonProperty("refresh_token") String refreshToken) {}

    private record KeysResponse(List<KeyResponse> keys) {}

    /** The service sends a key's scopes as one comma-separated string. */
    private record KeyResponse(
            String id,
            String label,
            String category,
            String scopes,
            String workspaceId,
            String createdAt,
            String expiresAt,
            String revokedAt,
            String key) {
        ApiKey apiKey() {
            var scopeList = scopes == null
                    ? List.<String>of()
                    : Arrays.stream(scopes.split(","))
                            .map(String::trim)
                            .filter(scope -> !scope.isEmpty())
                            .toList();
            return new ApiKey(
                    id,
                    label,
                    ApiKeyCategory.fromWireValue(category),
                    scopeList,
                    workspaceId,
                    instant(createdAt),
                    instant(expiresAt),
                    instant(revokedAt),
                    key);
        }
    }
}
