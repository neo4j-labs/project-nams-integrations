package com.neo4jlabs.nams.workspace;

import java.util.Objects;

/**
 * What {@link WorkspaceClient#create(NewWorkspace)} creates.
 *
 * @param name the workspace's name, unique per owner; a deleted workspace keeps its own
 * @param deleteAfterMinutes the minutes, 5 through 1440, after which the service deletes the workspace and its
 *     database, with no snapshot, or null for a workspace that stays. The service looks for such workspaces about once
 *     an hour, so one can live longer
 */
public record NewWorkspace(String name, Integer deleteAfterMinutes) {
    /**
     * Validates the workspace.
     *
     * @throws NullPointerException if {@code name} is null
     */
    public NewWorkspace {
        Objects.requireNonNull(name, "name");
    }

    /**
     * A workspace that stays.
     *
     * @param name the workspace's name, unique per owner
     */
    public NewWorkspace(String name) {
        this(name, null);
    }
}
