package com.neo4jlabs.nams.workspace;

import com.neo4jlabs.nams.MemoryClient;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Workspace administration: creating and provisioning workspaces, their members and invitations, their database, and
 * their resolution and relations settings. Obtained from {@link MemoryClient#workspace()}. The operations are
 * hosted-only: on the bridge transport they fail with {@link com.neo4jlabs.nams.exception.NotSupportedException} before
 * any request.
 *
 * <p>The service decides which credential may call each operation, and fails another with a
 * {@link com.neo4jlabs.nams.exception.ForbiddenException}. Most need a user token, which the client sends where it sends
 * an API key: {@link com.neo4jlabs.nams.MemoryClientConfiguration.Builder#apiKey(String)}, or
 * {@link com.neo4jlabs.nams.MemoryClientConfiguration.Builder#tokenProvider(com.neo4jlabs.nams.TokenProvider)}. On a
 * workspace, the caller must be an owner or admin, except to read the resolution and relations settings. The
 * operations that act on the caller, not on a workspace, send no workspace: {@link #create(NewWorkspace)},
 * {@link #list()}, {@link #listMyInvitations()}, {@link #acceptInvitation(String)},
 * {@link #declineInvitation(String)} and {@link #leave(String)}.
 */
public interface WorkspaceClient {
    /**
     * Creates a workspace that stays. Delegates to {@link #create(NewWorkspace)} with no deadline.
     *
     * @param name the workspace's name, unique per owner
     * @return a future containing the workspace's identity, name and status
     */
    default CompletableFuture<Workspace> create(String name) {
        return create(new NewWorkspace(name));
    }

    /**
     * Creates a workspace, owned by the caller, with status {@code pending}. A managed workspace has no database until
     * {@link #provision()}. A deleted workspace keeps its name: for a name that is in use or was, the service answers
     * 409 {@code name_taken}, a {@link com.neo4jlabs.nams.exception.ConflictException}.
     *
     * <p>Needs a user token, an Admin API key or a Lifecycle API key. A Lifecycle API key must send a deadline: without
     * one the service answers 400 {@code invalid_delete_after_minutes}, a
     * {@link com.neo4jlabs.nams.exception.BadRequestException}. A self-hosted service answers a deadline, and a
     * Lifecycle API key, with 409 {@code managed_provisioning_disabled}.
     *
     * @param workspace the name, and the deadline of a temporary workspace
     * @return a future containing the workspace's identity, name, status and deadline
     * @throws NullPointerException if {@code workspace} is null
     * @throws IllegalArgumentException on REST, if the deadline is outside 5 through 1440 minutes; thrown before this
     *     method returns a future
     */
    CompletableFuture<Workspace> create(NewWorkspace workspace);

    /**
     * Lists the workspaces that the caller is a member of, with the caller's role. A Workspace API key sees only its
     * own workspace.
     *
     * @return a future containing an immutable list of the workspaces, possibly empty
     */
    CompletableFuture<List<Workspace>> list();

    /**
     * Reads the client's workspace. Needs a user token or an Admin API key.
     *
     * @return a future containing the workspace
     */
    CompletableFuture<Workspace> get();

    /**
     * Renames the client's workspace. Needs a user token.
     *
     * @param name the new name, unique per owner
     * @return a future that completes when the service has renamed it
     */
    CompletableFuture<Void> rename(String name);

    /**
     * Deletes the client's workspace, and a managed database with it, permanently, and revokes the API keys bound to
     * it. The service keeps a user's last workspace.
     *
     * <p>Needs a user token of an owner, or an API key of one: the key that created the workspace, or a key rotated
     * from it. An Admin API key also deletes a workspace that has no creating key on record, such as one that a user
     * made.
     *
     * @return a future that completes when the service has deleted it
     */
    CompletableFuture<Void> delete();

    /**
     * Creates the workspace's managed database. Delegates to {@link #provision(String)} with no snapshot.
     *
     * @return a future containing the service's answer
     */
    default CompletableFuture<ProvisionResult> provision() {
        return provision(null);
    }

    /**
     * Creates the workspace's managed database, and answers once it serves. When it is still starting, the result has
     * {@code retry}: call again, and that call continues; the client does not. A self-hosted service has no managed
     * database, and fails with a {@link com.neo4jlabs.nams.exception.ConflictException} with code
     * {@code managed_provisioning_disabled}.
     *
     * <p>Needs a user token or an Admin API key; a Workspace API key created with {@code allowProvision}; or the
     * Lifecycle API key that created the workspace, or a key rotated from it. A Workspace or Lifecycle API key cannot
     * choose a snapshot.
     *
     * @param restoreFromArchive a snapshot from {@link #listArchives()}, restored into the new database, or null for
     *     none
     * @return a future containing the service's answer
     */
    CompletableFuture<ProvisionResult> provision(String restoreFromArchive);

    /**
     * Brings back a workspace's database. Delegates to {@link #reprovision(String)} with no snapshot.
     *
     * @return a future containing the service's answer
     */
    default CompletableFuture<ProvisionResult> reprovision() {
        return reprovision(null);
    }

    /**
     * Brings back a workspace whose database failed or was deleted for inactivity, as {@link #provision(String)}
     * does. A Workspace or Lifecycle API key restores the newest snapshot, and cannot choose one.
     *
     * @param restoreFromArchive a snapshot from {@link #listArchives()}, restored into the new database, or null for
     *     none
     * @return a future containing the service's answer
     */
    CompletableFuture<ProvisionResult> reprovision(String restoreFromArchive);

    /**
     * Lists the snapshots that {@link #provision(String)} can restore, newest first. Needs a user token or an Admin API
     * key.
     *
     * @return a future containing an immutable list of the snapshots, possibly empty
     */
    CompletableFuture<List<WorkspaceArchive>> listArchives();

    /**
     * Lists the workspace's members. Needs a user token or an Admin API key.
     *
     * @return a future containing an immutable list of the members
     */
    CompletableFuture<List<WorkspaceMember>> listMembers();

    /**
     * Invites a user, or gives a member a new role. A user becomes a member only by accepting. Needs a user token.
     *
     * @param invitation whom to invite, and the role
     * @return a future containing the service's answer
     * @throws NullPointerException if {@code invitation} is null
     */
    CompletableFuture<MemberInvite> inviteMember(NewInvitation invitation);

    /**
     * Removes a member. Needs a user token. The service keeps a workspace's last owner.
     *
     * @param userId the member's user identity
     * @return a future that completes when the service has removed the member
     */
    CompletableFuture<Void> removeMember(String userId);

    /**
     * Lists the workspace's open invitations, newest first. Needs a user token.
     *
     * @return a future containing an immutable list of the invitations, possibly empty
     */
    CompletableFuture<List<WorkspaceInvitation>> listInvitations();

    /**
     * Closes a pending invitation. Needs a user token.
     *
     * @param invitationId the invitation
     * @return a future that completes when the service has closed it
     */
    CompletableFuture<Void> revokeInvitation(String invitationId);

    /**
     * Lists the invitations that the caller can accept. An API key lists those of its owner.
     *
     * @return a future containing an immutable list of the invitations, possibly empty
     */
    CompletableFuture<List<WorkspaceInvitation>> listMyInvitations();

    /**
     * Joins the workspace of an invitation addressed to the caller. Needs a user token.
     *
     * @param invitationId the invitation
     * @return a future containing the accepted invitation
     */
    CompletableFuture<WorkspaceInvitation> acceptInvitation(String invitationId);

    /**
     * Closes an invitation addressed to the caller. Needs a user token.
     *
     * @param invitationId the invitation
     * @return a future that completes when the service has closed it
     */
    CompletableFuture<Void> declineInvitation(String invitationId);

    /**
     * Leaves a workspace. Needs a user token. The service keeps a workspace's last owner.
     *
     * @param workspaceId the workspace to leave
     * @return a future that completes when the caller has left
     */
    CompletableFuture<Void> leave(String workspaceId);

    /**
     * Reads the workspace's database mode and connection, without the password. Needs a user token or an Admin API key.
     *
     * @return a future containing the database
     */
    CompletableFuture<DatabaseConfig> getDatabase();

    /**
     * Switches the workspace's database mode without a connection, as a switch to {@link DatabaseMode#MANAGED} is.
     * Delegates to {@link #switchDatabase(DatabaseMode, ExternalDatabase)}.
     *
     * @param mode the mode to switch to
     * @return a future containing the service's answer
     * @throws NullPointerException if {@code mode} is null
     */
    default CompletableFuture<DatabaseSwitch> switchDatabase(DatabaseMode mode) {
        return switchDatabase(mode, null);
    }

    /**
     * Switches between a managed database and an external Neo4j. The service tests an external one before it switches,
     * and copies no data. When a managed database is still starting, the result has {@code retry}: the workspace is
     * managed, and {@link #provision()} continues the work. A self-hosted service fails a switch to managed with a
     * {@link com.neo4jlabs.nams.exception.ConflictException} with code {@code managed_provisioning_disabled}. Needs a
     * user token.
     *
     * @param mode the mode to switch to
     * @param connection the external Neo4j, or null for a switch to managed
     * @return a future containing the service's answer
     * @throws NullPointerException if {@code mode} is null
     * @throws IllegalArgumentException on the REST transport, if {@code mode} is {@link DatabaseMode#EXTERNAL} and
     *     {@code connection} is null
     */
    CompletableFuture<DatabaseSwitch> switchDatabase(DatabaseMode mode, ExternalDatabase connection);

    /**
     * Tests an external Neo4j without storing anything. Needs a user token.
     *
     * @param connection the external Neo4j
     * @return a future containing whether the service reached it
     * @throws NullPointerException if {@code connection} is null
     */
    CompletableFuture<ConnectionTestResult> testDatabaseConnection(ExternalDatabase connection);

    /**
     * Reads the workspace's database with its password. The service audits each call. The client logs no response
     * body and keeps no copy; keep the result out of logs too. Needs a user token.
     *
     * @return a future containing the database with its password
     */
    CompletableFuture<DatabaseConfig> revealDatabaseCredentials();

    /**
     * Reads the workspace's Entity-resolution thresholds, or the service's defaults.
     *
     * @return a future containing the thresholds
     */
    CompletableFuture<ResolutionConfig> getResolutionConfig();

    /**
     * Sets the Entity-resolution thresholds. A null component takes the service's default, not its stored value. The
     * service corrects a combination that cannot work, and returns what it stored. Needs a user token.
     *
     * @param config the thresholds
     * @return a future containing the thresholds that the service stored
     * @throws NullPointerException if {@code config} is null
     */
    CompletableFuture<ResolutionConfig> setResolutionConfig(ResolutionConfig config);

    /**
     * Reads the workspace's typed-relation allowlist, or the service's defaults, with what the active ontology adds.
     *
     * @return a future containing the allowlist
     */
    CompletableFuture<RelationsConfig> getRelationsConfig();

    /**
     * Sets the typed-relation allowlist. A null component takes the service's default, not its stored value;
     * {@code ontologyTypes} and {@code effectiveAllowedTypes} are not sent. Needs a user token.
     *
     * @param config the allowlist
     * @return a future containing the allowlist that the service stored, with what the active ontology adds
     * @throws NullPointerException if {@code config} is null
     */
    CompletableFuture<RelationsConfig> setRelationsConfig(RelationsConfig config);
}
