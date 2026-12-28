package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.workspace.ConnectionTestResult;
import com.neo4jlabs.nams.workspace.DatabaseConfig;
import com.neo4jlabs.nams.workspace.DatabaseMode;
import com.neo4jlabs.nams.workspace.DatabaseSwitch;
import com.neo4jlabs.nams.workspace.ExternalDatabase;
import com.neo4jlabs.nams.workspace.MemberInvite;
import com.neo4jlabs.nams.workspace.NewInvitation;
import com.neo4jlabs.nams.workspace.NewWorkspace;
import com.neo4jlabs.nams.workspace.ProvisionResult;
import com.neo4jlabs.nams.workspace.RelationsConfig;
import com.neo4jlabs.nams.workspace.ResolutionConfig;
import com.neo4jlabs.nams.workspace.Workspace;
import com.neo4jlabs.nams.workspace.WorkspaceArchive;
import com.neo4jlabs.nams.workspace.WorkspaceClient;
import com.neo4jlabs.nams.workspace.WorkspaceInvitation;
import com.neo4jlabs.nams.workspace.WorkspaceMember;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Workspace administration over the TCK bridge protocol, which has no workspace method: each operation fails with
 * {@link NotSupportedException} before any request.
 */
final class BridgeWorkspaceClient implements WorkspaceClient {
    private final BridgeCalls bridge;

    BridgeWorkspaceClient(BridgeCalls bridge) {
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<Workspace> create(NewWorkspace workspace) {
        Objects.requireNonNull(workspace, "workspace");
        return bridge.notSupported("createWorkspace");
    }

    @Override
    public CompletableFuture<List<Workspace>> list() {
        return bridge.notSupported("listWorkspaces");
    }

    @Override
    public CompletableFuture<Workspace> get() {
        return bridge.notSupported("getWorkspace");
    }

    @Override
    public CompletableFuture<Void> rename(String name) {
        return bridge.notSupported("renameWorkspace");
    }

    @Override
    public CompletableFuture<Void> delete() {
        return bridge.notSupported("deleteWorkspace");
    }

    @Override
    public CompletableFuture<ProvisionResult> provision(String restoreFromArchive) {
        return bridge.notSupported("provisionWorkspace");
    }

    @Override
    public CompletableFuture<ProvisionResult> reprovision(String restoreFromArchive) {
        return bridge.notSupported("reprovisionWorkspace");
    }

    @Override
    public CompletableFuture<List<WorkspaceArchive>> listArchives() {
        return bridge.notSupported("listWorkspaceArchives");
    }

    @Override
    public CompletableFuture<List<WorkspaceMember>> listMembers() {
        return bridge.notSupported("listWorkspaceMembers");
    }

    @Override
    public CompletableFuture<MemberInvite> inviteMember(NewInvitation invitation) {
        Objects.requireNonNull(invitation, "invitation");
        return bridge.notSupported("inviteWorkspaceMember");
    }

    @Override
    public CompletableFuture<Void> removeMember(String userId) {
        return bridge.notSupported("removeWorkspaceMember");
    }

    @Override
    public CompletableFuture<List<WorkspaceInvitation>> listInvitations() {
        return bridge.notSupported("listWorkspaceInvitations");
    }

    @Override
    public CompletableFuture<Void> revokeInvitation(String invitationId) {
        return bridge.notSupported("revokeWorkspaceInvitation");
    }

    @Override
    public CompletableFuture<List<WorkspaceInvitation>> listMyInvitations() {
        return bridge.notSupported("listMyInvitations");
    }

    @Override
    public CompletableFuture<WorkspaceInvitation> acceptInvitation(String invitationId) {
        return bridge.notSupported("acceptInvitation");
    }

    @Override
    public CompletableFuture<Void> declineInvitation(String invitationId) {
        return bridge.notSupported("declineInvitation");
    }

    @Override
    public CompletableFuture<Void> leave(String workspaceId) {
        return bridge.notSupported("leaveWorkspace");
    }

    @Override
    public CompletableFuture<DatabaseConfig> getDatabase() {
        return bridge.notSupported("getWorkspaceDatabase");
    }

    @Override
    public CompletableFuture<DatabaseSwitch> switchDatabase(DatabaseMode mode, ExternalDatabase connection) {
        Objects.requireNonNull(mode, "mode");
        return bridge.notSupported("switchWorkspaceDatabase");
    }

    @Override
    public CompletableFuture<ConnectionTestResult> testDatabaseConnection(ExternalDatabase connection) {
        Objects.requireNonNull(connection, "connection");
        return bridge.notSupported("testWorkspaceDatabaseConnection");
    }

    @Override
    public CompletableFuture<DatabaseConfig> revealDatabaseCredentials() {
        return bridge.notSupported("revealWorkspaceDatabaseCredentials");
    }

    @Override
    public CompletableFuture<ResolutionConfig> getResolutionConfig() {
        return bridge.notSupported("getResolutionConfig");
    }

    @Override
    public CompletableFuture<ResolutionConfig> setResolutionConfig(ResolutionConfig config) {
        Objects.requireNonNull(config, "config");
        return bridge.notSupported("setResolutionConfig");
    }

    @Override
    public CompletableFuture<RelationsConfig> getRelationsConfig() {
        return bridge.notSupported("getRelationsConfig");
    }

    @Override
    public CompletableFuture<RelationsConfig> setRelationsConfig(RelationsConfig config) {
        Objects.requireNonNull(config, "config");
        return bridge.notSupported("setRelationsConfig");
    }
}
