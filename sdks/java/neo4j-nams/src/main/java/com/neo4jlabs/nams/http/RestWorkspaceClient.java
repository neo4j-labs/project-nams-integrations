package com.neo4jlabs.nams.http;

import static com.neo4jlabs.nams.http.RestCalls.instant;
import static com.neo4jlabs.nams.http.RestCalls.nullToEmpty;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.workspace.ConnectionTestResult;
import com.neo4jlabs.nams.workspace.DatabaseConfig;
import com.neo4jlabs.nams.workspace.DatabaseConnection;
import com.neo4jlabs.nams.workspace.DatabaseConnections;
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
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** Workspace administration over the hosted REST API. */
final class RestWorkspaceClient implements WorkspaceClient {
    private final RestCalls rest;

    RestWorkspaceClient(RestCalls rest) {
        this.rest = rest;
    }

    @Override
    public CompletableFuture<Workspace> create(NewWorkspace workspace) {
        Objects.requireNonNull(workspace, "workspace");
        LifetimeMinutes.requireServed("createWorkspace", "deleteAfterMinutes", workspace.deleteAfterMinutes());
        return rest.post(
                "createWorkspace",
                "/workspaces",
                Map.of(),
                new CreateRequest(workspace.name(), workspace.deleteAfterMinutes()),
                WorkspaceResponse.class,
                WorkspaceResponse::workspace);
    }

    @Override
    public CompletableFuture<List<Workspace>> list() {
        return rest.get(
                "listWorkspaces",
                "/users/me/workspaces",
                Map.of(),
                WorkspacesResponse.class,
                response -> nullToEmpty(response.workspaces()).stream()
                        .map(WorkspaceResponse::workspace)
                        .toList());
    }

    @Override
    public CompletableFuture<Workspace> get() {
        return rest.get("getWorkspace", "/workspace", Map.of(), WorkspaceResponse.class, WorkspaceResponse::workspace);
    }

    @Override
    public CompletableFuture<Void> rename(String name) {
        return rest.put("renameWorkspace", "/workspace", Map.of(), new NameRequest(name), null, ignored -> null);
    }

    @Override
    public CompletableFuture<Void> delete() {
        return rest.delete("deleteWorkspace", "/workspace", Map.of(), null, ignored -> null);
    }

    @Override
    public CompletableFuture<ProvisionResult> provision(String restoreFromArchive) {
        return rest.post(
                "provisionWorkspace",
                "/workspace/provision",
                Map.of(),
                new ProvisionRequest(restoreFromArchive),
                ProvisionResponse.class,
                ProvisionResponse::result);
    }

    @Override
    public CompletableFuture<ProvisionResult> reprovision(String restoreFromArchive) {
        return rest.post(
                "reprovisionWorkspace",
                "/workspace/reprovision",
                Map.of(),
                new ProvisionRequest(restoreFromArchive),
                ProvisionResponse.class,
                ProvisionResponse::result);
    }

    @Override
    public CompletableFuture<List<WorkspaceArchive>> listArchives() {
        return rest.get(
                "listWorkspaceArchives",
                "/workspace/archives",
                Map.of(),
                ArchivesResponse.class,
                response -> nullToEmpty(response.archives()).stream()
                        .map(ArchiveResponse::archive)
                        .toList());
    }

    @Override
    public CompletableFuture<List<WorkspaceMember>> listMembers() {
        return rest.get(
                "listWorkspaceMembers",
                "/workspace/members",
                Map.of(),
                MembersResponse.class,
                response -> nullToEmpty(response.members()).stream()
                        .map(MemberResponse::member)
                        .toList());
    }

    @Override
    public CompletableFuture<MemberInvite> inviteMember(NewInvitation invitation) {
        Objects.requireNonNull(invitation, "invitation");
        return rest.post(
                "inviteWorkspaceMember",
                "/workspace/members",
                Map.of(),
                new InviteRequest(
                        invitation.email(),
                        invitation.userId(),
                        invitation.role().wireValue()),
                InviteResponse.class,
                response -> new MemberInvite(
                        response.status(),
                        response.invitation() == null
                                ? null
                                : response.invitation().invitation(),
                        response.inviteToken(),
                        response.inviteUrl()));
    }

    @Override
    public CompletableFuture<Void> removeMember(String userId) {
        return rest.delete(
                "removeWorkspaceMember",
                "/workspace/members/{userId}",
                Map.of("userId", userId),
                null,
                ignored -> null);
    }

    @Override
    public CompletableFuture<List<WorkspaceInvitation>> listInvitations() {
        return rest.get(
                "listWorkspaceInvitations",
                "/workspace/invitations",
                Map.of(),
                InvitationsResponse.class,
                InvitationsResponse::invitationList);
    }

    @Override
    public CompletableFuture<Void> revokeInvitation(String invitationId) {
        return rest.delete(
                "revokeWorkspaceInvitation",
                "/workspace/invitations/{invitationId}",
                Map.of("invitationId", invitationId),
                null,
                ignored -> null);
    }

    @Override
    public CompletableFuture<List<WorkspaceInvitation>> listMyInvitations() {
        return rest.get(
                "listMyInvitations",
                "/users/me/invitations",
                Map.of(),
                InvitationsResponse.class,
                InvitationsResponse::invitationList);
    }

    @Override
    public CompletableFuture<WorkspaceInvitation> acceptInvitation(String invitationId) {
        return rest.postWithoutBody(
                "acceptInvitation",
                "/users/me/invitations/{invitationId}/accept",
                Map.of("invitationId", invitationId),
                AcceptResponse.class,
                response -> Objects.requireNonNull(response.invitation(), "invitation")
                        .invitation());
    }

    @Override
    public CompletableFuture<Void> declineInvitation(String invitationId) {
        return rest.postWithoutBody(
                "declineInvitation",
                "/users/me/invitations/{invitationId}/decline",
                Map.of("invitationId", invitationId),
                null,
                ignored -> null);
    }

    @Override
    public CompletableFuture<Void> leave(String workspaceId) {
        return rest.delete(
                "leaveWorkspace",
                "/users/me/workspaces/{workspaceId}",
                Map.of("workspaceId", workspaceId),
                null,
                ignored -> null);
    }

    @Override
    public CompletableFuture<DatabaseConfig> getDatabase() {
        return rest.get(
                "getWorkspaceDatabase",
                "/workspace/database",
                Map.of(),
                DatabaseResponse.class,
                DatabaseResponse::config);
    }

    /** The service needs the connection of an external database, and takes none for a managed one. */
    @Override
    public CompletableFuture<DatabaseSwitch> switchDatabase(DatabaseMode mode, ExternalDatabase connection) {
        Objects.requireNonNull(mode, "mode");
        if (mode == DatabaseMode.EXTERNAL && connection == null) {
            throw new IllegalArgumentException(
                    "switchDatabase needs a connection on the REST transport: NAMS requires it for an external"
                            + " database");
        }
        return rest.put(
                "switchWorkspaceDatabase",
                "/workspace/database",
                Map.of(),
                new SwitchRequest(mode.wireValue(), connection == null ? null : ConnectionRequest.of(connection)),
                SwitchResponse.class,
                response -> new DatabaseSwitch(
                        response.mode(),
                        response.status(),
                        Boolean.TRUE.equals(response.reused()),
                        Boolean.TRUE.equals(response.retry()),
                        response.message()));
    }

    @Override
    public CompletableFuture<ConnectionTestResult> testDatabaseConnection(ExternalDatabase connection) {
        Objects.requireNonNull(connection, "connection");
        return rest.post(
                "testWorkspaceDatabaseConnection",
                "/workspace/database/test",
                Map.of(),
                ConnectionRequest.of(connection),
                TestResponse.class,
                response -> new ConnectionTestResult(Boolean.TRUE.equals(response.success()), response.error()));
    }

    @Override
    public CompletableFuture<DatabaseConfig> revealDatabaseCredentials() {
        return rest.get(
                "revealWorkspaceDatabaseCredentials",
                "/workspace/database/credentials",
                Map.of(),
                DatabaseResponse.class,
                DatabaseResponse::config);
    }

    @Override
    public CompletableFuture<ResolutionConfig> getResolutionConfig() {
        return rest.get(
                "getResolutionConfig", "/workspace/resolution", Map.of(), ResolutionWire.class, ResolutionWire::config);
    }

    @Override
    public CompletableFuture<ResolutionConfig> setResolutionConfig(ResolutionConfig config) {
        Objects.requireNonNull(config, "config");
        return rest.put(
                "setResolutionConfig",
                "/workspace/resolution",
                Map.of(),
                ResolutionWire.of(config),
                ResolutionWire.class,
                ResolutionWire::config);
    }

    @Override
    public CompletableFuture<RelationsConfig> getRelationsConfig() {
        return rest.get(
                "getRelationsConfig",
                "/workspace/relations",
                Map.of(),
                RelationsResponse.class,
                RelationsResponse::config);
    }

    @Override
    public CompletableFuture<RelationsConfig> setRelationsConfig(RelationsConfig config) {
        Objects.requireNonNull(config, "config");
        return rest.put(
                "setRelationsConfig",
                "/workspace/relations",
                Map.of(),
                new RelationsRequest(
                        config.enabled(),
                        config.allowedTypes(),
                        config.fallbackType(),
                        config.minConfidence(),
                        config.customDescriptions()),
                RelationsResponse.class,
                RelationsResponse::config);
    }

    private record CreateRequest(String name, Integer deleteAfterMinutes) {}

    private record NameRequest(String name) {}

    private record ProvisionRequest(String restoreFromArchive) {}

    private record InviteRequest(
            String email, @JsonProperty("user_id") String userId, String role) {}

    private record SwitchRequest(String mode, ConnectionRequest connection) {}

    private record ConnectionRequest(String uri, String username, String password, String database) {
        static ConnectionRequest of(ExternalDatabase connection) {
            return new ConnectionRequest(
                    connection.uri(), connection.username(), connection.password(), connection.database());
        }
    }

    private record WorkspacesResponse(List<WorkspaceResponse> workspaces) {}

    private record WorkspaceResponse(
            String id,
            String name,
            String status,
            String statusMessage,
            String role,
            String dbMode,
            String plan,
            String createdAt,
            Integer managedDbInactivityDays,
            String deleteAt) {
        Workspace workspace() {
            return new Workspace(
                    id,
                    name,
                    status,
                    statusMessage,
                    role,
                    dbMode,
                    plan,
                    instant(createdAt),
                    managedDbInactivityDays,
                    instant(deleteAt));
        }
    }

    private record ProvisionResponse(String status, Boolean adopted, Boolean retry, String message) {
        ProvisionResult result() {
            return new ProvisionResult(status, Boolean.TRUE.equals(adopted), Boolean.TRUE.equals(retry), message);
        }
    }

    private record ArchivesResponse(List<ArchiveResponse> archives) {}

    private record ArchiveResponse(String id, String createdAt, String expiresAt, long nodes, long relationships) {
        WorkspaceArchive archive() {
            return new WorkspaceArchive(id, instant(createdAt), instant(expiresAt), nodes, relationships);
        }
    }

    private record MembersResponse(List<MemberResponse> members) {}

    private record MemberResponse(String id, String email, String name, String role, String joinedAt) {
        WorkspaceMember member() {
            return new WorkspaceMember(id, email, name, role, instant(joinedAt));
        }
    }

    private record InvitationsResponse(List<InvitationResponse> invitations) {
        List<WorkspaceInvitation> invitationList() {
            return nullToEmpty(invitations).stream()
                    .map(InvitationResponse::invitation)
                    .toList();
        }
    }

    private record InvitationResponse(
            String id,
            String workspaceId,
            String workspaceName,
            String email,
            String inviteeUserId,
            String role,
            String status,
            String invitedBy,
            String invitedByName,
            String createdAt,
            String expiresAt) {
        WorkspaceInvitation invitation() {
            return new WorkspaceInvitation(
                    id,
                    workspaceId,
                    workspaceName,
                    email,
                    inviteeUserId,
                    role,
                    status,
                    invitedBy,
                    invitedByName,
                    instant(createdAt),
                    instant(expiresAt));
        }
    }

    private record InviteResponse(
            String status,
            InvitationResponse invitation,
            @JsonProperty("invite_token") String inviteToken,
            @JsonProperty("invite_url") String inviteUrl) {}

    private record AcceptResponse(InvitationResponse invitation) {}

    private record ConnectionResponse(String uri, String database, String username, String password) {
        DatabaseConnection connection() {
            return new DatabaseConnection(uri, database, username, password);
        }
    }

    private record ConnectionsResponse(ConnectionResponse rw) {}

    private record DatabaseResponse(String mode, ConnectionResponse connection, ConnectionsResponse connections) {
        DatabaseConfig config() {
            return new DatabaseConfig(
                    mode,
                    connection == null ? null : connection.connection(),
                    connections == null
                            ? null
                            : new DatabaseConnections(
                                    connections.rw() == null
                                            ? null
                                            : connections.rw().connection()));
        }
    }

    private record SwitchResponse(String mode, String status, Boolean reused, Boolean retry, String message) {}

    private record TestResponse(Boolean success, String error) {}

    /** The service names the thresholds in snake_case, in its requests and its answers. */
    private record ResolutionWire(
            Boolean enabled,
            @JsonProperty("auto_merge_threshold") Double autoMergeThreshold,
            @JsonProperty("review_threshold") Double reviewThreshold,
            @JsonProperty("embedding_weight") Double embeddingWeight,
            @JsonProperty("fuzzy_weight") Double fuzzyWeight,
            @JsonProperty("fuzzy_min_score") Double fuzzyMinScore,
            @JsonProperty("semantic_min_score") Double semanticMinScore,
            @JsonProperty("top_k") Integer topK,
            @JsonProperty("type_strict") Boolean typeStrict,
            @JsonProperty("coref_merge") Boolean corefMerge,
            @JsonProperty("vector_overfetch") Integer vectorOverfetch) {
        static ResolutionWire of(ResolutionConfig config) {
            return new ResolutionWire(
                    config.enabled(),
                    config.autoMergeThreshold(),
                    config.reviewThreshold(),
                    config.embeddingWeight(),
                    config.fuzzyWeight(),
                    config.fuzzyMinScore(),
                    config.semanticMinScore(),
                    config.topK(),
                    config.typeStrict(),
                    config.corefMerge(),
                    config.vectorOverfetch());
        }

        ResolutionConfig config() {
            return new ResolutionConfig(
                    enabled,
                    autoMergeThreshold,
                    reviewThreshold,
                    embeddingWeight,
                    fuzzyWeight,
                    fuzzyMinScore,
                    semanticMinScore,
                    topK,
                    typeStrict,
                    corefMerge,
                    vectorOverfetch);
        }
    }

    private record RelationsRequest(
            Boolean enabled,
            @JsonProperty("allowed_types") List<String> allowedTypes,
            @JsonProperty("fallback_type") String fallbackType,
            @JsonProperty("min_confidence") Double minConfidence,
            @JsonProperty("custom_descriptions") Map<String, String> customDescriptions) {}

    private record RelationsResponse(
            Boolean enabled,
            @JsonProperty("allowed_types") List<String> allowedTypes,
            @JsonProperty("fallback_type") String fallbackType,
            @JsonProperty("min_confidence") Double minConfidence,
            @JsonProperty("custom_descriptions") Map<String, String> customDescriptions,
            @JsonProperty("ontology_types") List<String> ontologyTypes,
            @JsonProperty("effective_allowed_types") List<String> effectiveAllowedTypes) {
        RelationsConfig config() {
            return new RelationsConfig(
                    enabled,
                    allowedTypes,
                    fallbackType,
                    minConfidence,
                    customDescriptions,
                    ontologyTypes,
                    effectiveAllowedTypes);
        }
    }
}
