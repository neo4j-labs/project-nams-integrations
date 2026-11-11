package com.neo4jlabs.nams.auth;

import java.util.List;

/**
 * API key creation input. The hosted service sets a key's scopes itself, so REST does
 * not send them.
 *
 * @param label the key's label
 * @param scopes the requested scopes
 * @param workspaceId the workspace to bind the key to
 */
public record NewApiKey(String label, List<String> scopes, String workspaceId) {
    public NewApiKey {
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
    }
}
