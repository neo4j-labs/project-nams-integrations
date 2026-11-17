package com.neo4jlabs.nams.auth;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * A stored API key. Its plaintext is present only when the key is created, rotated or revealed, and {@link #toString()}
 * never includes it.
 *
 * @param id the key's identity
 * @param label its label
 * @param category its category, or null when the response has none
 * @param scopes an immutable list of its scopes, empty for a legacy key, which the service treats as holding every
 *     scope
 * @param workspaceId the workspace it is bound to, or null
 * @param createdAt its creation time, or null when the response has none
 * @param expiresAt its expiry, or null
 * @param revokedAt its revocation time, or null
 * @param key its plaintext, or null
 */
public record ApiKey(
        String id,
        String label,
        ApiKeyCategory category,
        List<String> scopes,
        String workspaceId,
        Instant createdAt,
        Instant expiresAt,
        Instant revokedAt,
        String key) {
    public ApiKey {
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
    }

    public Optional<String> getKey() {
        return Optional.ofNullable(key);
    }

    @Override
    public String toString() {
        return "ApiKey[id=" + id + ", label=" + label + ", category=" + category + ", scopes=" + scopes
                + ", workspaceId=" + workspaceId + ", createdAt=" + createdAt + ", expiresAt=" + expiresAt
                + ", revokedAt=" + revokedAt + ", key=" + (key == null ? null : "***") + "]";
    }
}
