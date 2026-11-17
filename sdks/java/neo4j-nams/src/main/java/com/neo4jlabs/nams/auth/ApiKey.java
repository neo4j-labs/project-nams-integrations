package com.neo4jlabs.nams.auth;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * A stored API key. Its plaintext is present only when the key is created or revealed,
 * and {@link #toString()} never includes it.
 *
 * @param id the key's identity
 * @param label its label
 * @param scopes an immutable list of its scopes
 * @param workspaceId the workspace it is bound to, or null
 * @param createdAt its creation time, or null when the response has none
 * @param expiresAt its expiry, or null
 * @param key its plaintext, or null
 */
public record ApiKey(
        String id,
        String label,
        List<String> scopes,
        String workspaceId,
        Instant createdAt,
        Instant expiresAt,
        String key) {
    public ApiKey {
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
    }

    public Optional<String> getKey() {
        return Optional.ofNullable(key);
    }

    @Override
    public String toString() {
        return "ApiKey[id=" + id + ", label=" + label + ", scopes=" + scopes + ", workspaceId=" + workspaceId
                + ", createdAt=" + createdAt + ", expiresAt=" + expiresAt + ", key=" + (key == null ? null : "***")
                + "]";
    }
}
