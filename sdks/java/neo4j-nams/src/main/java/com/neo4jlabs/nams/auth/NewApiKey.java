package com.neo4jlabs.nams.auth;

import java.util.Objects;

/**
 * API key creation input. The hosted service sets a key's scopes from its category. A workspace key needs a workspace;
 * the service refuses a workspace and {@code allowProvision} for another key.
 *
 * @param label the key's label
 * @param category the key's category
 * @param workspaceId the workspace to bind a workspace key to, or null
 * @param allowProvision whether a workspace key may provision its workspace's managed database
 * @param expiresInMinutes the key's lifetime in minutes, 5 through 1440, or null for the service's 90 days
 */
public record NewApiKey(
        String label, ApiKeyCategory category, String workspaceId, boolean allowProvision, Integer expiresInMinutes) {
    public NewApiKey {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(category, "category");
    }

    /**
     * A key without {@code allowProvision} that lives the service's 90 days.
     *
     * @param label the key's label
     * @param category the key's category
     * @param workspaceId the workspace to bind a workspace key to, or null
     */
    public NewApiKey(String label, ApiKeyCategory category, String workspaceId) {
        this(label, category, workspaceId, false, null);
    }

    /**
     * A key bound to no workspace, as an admin or lifecycle key is, that lives the service's 90 days.
     *
     * @param label the key's label
     * @param category the key's category
     */
    public NewApiKey(String label, ApiKeyCategory category) {
        this(label, category, null, false, null);
    }
}
