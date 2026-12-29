package nams

import "context"

// WorkspaceClient administers workspaces: creating and provisioning them,
// their members and invitations, their database, and their resolution and
// relations settings. REST only: the bridge transport fails with a
// *NotSupportedError.
//
// NAMS decides which credential may call each method. Most refuse an API key
// with 403 and need a user token, which the client sends where it sends an
// API key: WithAPIKey, or WithTokenProvider.
type WorkspaceClient struct {
	transport Transport
}

// WorkspaceRole is a member's role in a workspace.
type WorkspaceRole string

// The workspace roles. An invitation cannot give WorkspaceRoleOwner.
const (
	WorkspaceRoleOwner     WorkspaceRole = "owner"
	WorkspaceRoleAdmin     WorkspaceRole = "admin"
	WorkspaceRoleDeveloper WorkspaceRole = "developer"
	WorkspaceRoleViewer    WorkspaceRole = "viewer"
)

// DatabaseMode is where a workspace's memory is stored.
type DatabaseMode string

// The database modes.
const (
	DatabaseModeManaged  DatabaseMode = "managed"
	DatabaseModeExternal DatabaseMode = "external"
)

// Workspace is a workspace. Each method fills the fields that its NAMS
// operation returns.
type Workspace struct {
	ID   string `json:"id"`
	Name string `json:"name"`
	// Status is pending, active, restoring or error.
	Status string `json:"status,omitempty"`
	// StatusMessage says why the workspace is in error.
	StatusMessage string `json:"status_message,omitempty"`
	// Role is the caller's role, from List.
	Role      WorkspaceRole `json:"role,omitempty"`
	DBMode    DatabaseMode  `json:"db_mode,omitempty"`
	Plan      string        `json:"plan,omitempty"`
	CreatedAt *FlexTime     `json:"created_at,omitempty"`
	// DeleteAt is the time from which NAMS deletes the workspace, and nil for a
	// workspace that stays.
	DeleteAt *FlexTime `json:"delete_at,omitempty"`
	// ManagedDBInactivityDays is how many days without activity NAMS waits
	// before it deletes a managed database, keeping a snapshot.
	ManagedDBInactivityDays *int `json:"managed_db_inactivity_days,omitempty"`
}

// CreateWorkspaceInput is the input to Create.
type CreateWorkspaceInput struct {
	Name string
	// DeleteAfterMinutes makes the workspace temporary: once this many minutes
	// have passed, NAMS deletes it and its database, with no snapshot. NAMS
	// looks for such workspaces about once an hour, so one can live longer. It
	// is from 5 to 1440; Create fails with a *ValidationError for another
	// value.
	DeleteAfterMinutes *int
}

// ProvisionResult is the answer to Provision or Reprovision.
type ProvisionResult struct {
	// Status is active, restoring or provisioning.
	Status string `json:"status"`
	// Adopted reports that NAMS reused a database that it had already started.
	Adopted bool `json:"adopted,omitempty"`
	// Retry reports that the database is still starting: call again, and that
	// call continues the work.
	Retry   bool   `json:"retry,omitempty"`
	Message string `json:"message,omitempty"`
}

// WorkspaceArchive is a snapshot of the workspace's database, written when
// NAMS deleted it for inactivity.
type WorkspaceArchive struct {
	ID            string    `json:"id"`
	CreatedAt     *FlexTime `json:"created_at,omitempty"`
	ExpiresAt     *FlexTime `json:"expires_at,omitempty"`
	Nodes         int       `json:"nodes"`
	Relationships int       `json:"relationships"`
}

// WorkspaceMember is a member of a workspace; ID is the member's user id.
type WorkspaceMember struct {
	ID       string        `json:"id"`
	Email    string        `json:"email,omitempty"`
	Name     string        `json:"name,omitempty"`
	Role     WorkspaceRole `json:"role"`
	JoinedAt *FlexTime     `json:"joined_at,omitempty"`
}

// WorkspaceInvitation is an invitation to a workspace, addressed by Email or
// by InviteeUserID.
type WorkspaceInvitation struct {
	ID            string        `json:"id"`
	WorkspaceID   string        `json:"workspace_id"`
	WorkspaceName string        `json:"workspace_name,omitempty"`
	Email         string        `json:"email,omitempty"`
	InviteeUserID string        `json:"invitee_user_id,omitempty"`
	Role          WorkspaceRole `json:"role"`
	// Status is pending, accepted, declined, revoked or expired.
	Status        string    `json:"status"`
	InvitedBy     string    `json:"invited_by,omitempty"`
	InvitedByName string    `json:"invited_by_name,omitempty"`
	CreatedAt     *FlexTime `json:"created_at,omitempty"`
	ExpiresAt     *FlexTime `json:"expires_at,omitempty"`
}

// InviteMemberInput is the input to InviteMember: a role, and exactly one of
// Email and UserID.
type InviteMemberInput struct {
	Role   WorkspaceRole
	Email  string
	UserID string
}

// MemberInvite is the answer to InviteMember: invited, with the invitation,
// or updated when the user was a member and has the new role.
type MemberInvite struct {
	Status     string               `json:"status"`
	Invitation *WorkspaceInvitation `json:"invitation,omitempty"`
	// InviteToken accepts the invitation for whoever holds it: send it only
	// to the invitee.
	InviteToken string `json:"invite_token,omitempty"`
	InviteURL   string `json:"invite_url,omitempty"`
}

// DatabaseConnection is a connection to the workspace's database, as NAMS
// reports it.
type DatabaseConnection struct {
	URI      string `json:"uri,omitempty"`
	Database string `json:"database,omitempty"`
	Username string `json:"username,omitempty"`
	// Password is set only by RevealDatabaseCredentials.
	Password string `json:"password,omitempty"`
}

// DatabaseConnections are the connections of a managed database.
type DatabaseConnections struct {
	RW *DatabaseConnection `json:"rw,omitempty"`
}

// DatabaseConfig is the workspace's database: Connections for a managed one,
// Connection for an external one.
type DatabaseConfig struct {
	Mode        DatabaseMode         `json:"mode"`
	Connection  *DatabaseConnection  `json:"connection,omitempty"`
	Connections *DatabaseConnections `json:"connections,omitempty"`
}

// DatabaseConnectionInput is an external Neo4j. An empty Database is the
// instance's home database.
type DatabaseConnectionInput struct {
	URI      string
	Username string
	Password string
	Database string
}

// DatabaseSwitch is the answer to SwitchDatabase.
type DatabaseSwitch struct {
	Mode DatabaseMode `json:"mode"`
	// Status is active, or provisioning while the managed database starts.
	Status string `json:"status,omitempty"`
	// Reused reports that a switch to managed reused the workspace's earlier
	// managed database.
	Reused bool `json:"reused,omitempty"`
	// Retry reports that the managed database is still starting: the
	// workspace is managed, and Provision continues the work.
	Retry   bool   `json:"retry,omitempty"`
	Message string `json:"message,omitempty"`
}

// DatabaseConnectionTest is the answer to TestDatabaseConnection.
type DatabaseConnectionTest struct {
	Success bool   `json:"success"`
	Error   string `json:"error,omitempty"`
}

// ResolutionConfig holds the entity-resolution thresholds. A nil field is
// one that NAMS did not send, or that a set leaves to NAMS's default.
type ResolutionConfig struct {
	Enabled            *bool    `json:"enabled,omitempty"`
	AutoMergeThreshold *float64 `json:"auto_merge_threshold,omitempty"`
	ReviewThreshold    *float64 `json:"review_threshold,omitempty"`
	EmbeddingWeight    *float64 `json:"embedding_weight,omitempty"`
	FuzzyWeight        *float64 `json:"fuzzy_weight,omitempty"`
	FuzzyMinScore      *float64 `json:"fuzzy_min_score,omitempty"`
	SemanticMinScore   *float64 `json:"semantic_min_score,omitempty"`
	TopK               *int     `json:"top_k,omitempty"`
	TypeStrict         *bool    `json:"type_strict,omitempty"`
	// CorefMerge merges an entity into the one that a coreference resolves it
	// to.
	CorefMerge *bool `json:"coref_merge,omitempty"`
	// VectorOverfetch is how many more vector candidates than TopK NAMS reads
	// before it scores them.
	VectorOverfetch *int `json:"vector_overfetch,omitempty"`
}

// RelationsConfig is the typed-relation allowlist. A nil or empty field is
// one that NAMS did not send, or that a set leaves to NAMS's default.
type RelationsConfig struct {
	Enabled       *bool    `json:"enabled,omitempty"`
	AllowedTypes  []string `json:"allowed_types,omitempty"`
	FallbackType  string   `json:"fallback_type,omitempty"`
	MinConfidence *float64 `json:"min_confidence,omitempty"`
	// CustomDescriptions is keyed by relation type, as written.
	CustomDescriptions map[string]string `json:"custom_descriptions,omitempty"`
	// OntologyTypes is read-only: what the active ontology declares.
	OntologyTypes []string `json:"ontology_types,omitempty"`
	// EffectiveAllowedTypes is read-only: AllowedTypes and OntologyTypes
	// together.
	EffectiveAllowedTypes []string `json:"effective_allowed_types,omitempty"`
}

// Create creates a workspace, owned by the caller, with status pending. A
// managed workspace has no database until Provision. A name is unique per
// owner, and a deleted workspace keeps its own: NAMS answers 409 name_taken
// (ErrConflict) for a name that is in use or was.
//
// It needs a user token, an Admin API key or a Lifecycle API key. A Lifecycle
// API key must send DeleteAfterMinutes: without it NAMS answers 400
// invalid_delete_after_minutes (ErrBadRequest). A self-hosted NAMS answers a
// deadline, and a Lifecycle API key, with 409 managed_provisioning_disabled
// (ErrConflict).
func (w *WorkspaceClient) Create(ctx context.Context, in CreateWorkspaceInput) (*Workspace, error) {
	params := map[string]any{"name": in.Name}
	setIf(params, "delete_after_minutes", in.DeleteAfterMinutes)
	var result Workspace
	if err := w.transport.Call(ctx, "create_workspace", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// List lists the workspaces that the caller is a member of, with the caller's
// role. A Workspace API key sees only its own workspace.
func (w *WorkspaceClient) List(ctx context.Context) ([]Workspace, error) {
	var result []Workspace
	if err := w.transport.Call(ctx, "list_workspaces", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// Get reads the client's workspace. It needs a user token or an Admin API key.
func (w *WorkspaceClient) Get(ctx context.Context) (*Workspace, error) {
	var result Workspace
	if err := w.transport.Call(ctx, "get_workspace", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// Rename renames the client's workspace. It needs a user token of an owner or
// admin.
func (w *WorkspaceClient) Rename(ctx context.Context, name string) error {
	return w.transport.Call(ctx, "rename_workspace", map[string]any{"name": name}, nil)
}

// Delete deletes the client's workspace, and a managed database with it,
// permanently, and revokes the API keys bound to it. NAMS keeps a user's last
// workspace.
//
// It needs a user token of an owner, or an API key of one: the key that created
// the workspace, or a key rotated from it. An Admin API key also deletes a
// workspace that has no creating key on record, such as one that a user made.
func (w *WorkspaceClient) Delete(ctx context.Context) error {
	return w.transport.Call(ctx, "delete_workspace", map[string]any{}, nil)
}

// ProvisionOption configures Provision.
type ProvisionOption func(*provisionParams)

type provisionParams struct{ restoreFromArchive string }

// WithRestoreFromArchive restores the snapshot archiveID, from ListArchives,
// into the new database.
func WithRestoreFromArchive(archiveID string) ProvisionOption {
	return func(p *provisionParams) { p.restoreFromArchive = archiveID }
}

// Provision creates the workspace's managed database, and answers once it
// serves. When it is still starting, the result has Retry: call again, and
// that call continues. A self-hosted NAMS has no managed database, and
// answers 409 managed_provisioning_disabled.
//
// It needs a user token or an Admin API key of an owner or admin; a Workspace
// API key created with AllowProvision; or the Lifecycle API key that created the
// workspace, or a key rotated from it. A Workspace or Lifecycle API key cannot
// choose a snapshot.
func (w *WorkspaceClient) Provision(ctx context.Context, opts ...ProvisionOption) (*ProvisionResult, error) {
	var result ProvisionResult
	if err := w.transport.Call(ctx, "provision_workspace", provisionCallParams(opts), &result); err != nil {
		return nil, err
	}
	return &result, nil
}

func provisionCallParams(opts []ProvisionOption) map[string]any {
	var p provisionParams
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{}
	if p.restoreFromArchive != "" {
		params["restore_from_archive"] = p.restoreFromArchive
	}
	return params
}

// Reprovision brings back a workspace whose database failed or was deleted
// for inactivity, as Provision does, from the snapshot that
// WithRestoreFromArchive names. A Workspace or Lifecycle API key restores the
// newest snapshot, and cannot choose one.
func (w *WorkspaceClient) Reprovision(ctx context.Context, opts ...ProvisionOption) (*ProvisionResult, error) {
	var result ProvisionResult
	if err := w.transport.Call(ctx, "reprovision_workspace", provisionCallParams(opts), &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// ListArchives lists the snapshots that Provision can restore, newest first.
// It needs a user token or an Admin API key.
func (w *WorkspaceClient) ListArchives(ctx context.Context) ([]WorkspaceArchive, error) {
	var result []WorkspaceArchive
	if err := w.transport.Call(ctx, "list_workspace_archives", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// ListMembers lists the workspace's members. It needs a user token or an Admin
// API key.
func (w *WorkspaceClient) ListMembers(ctx context.Context) ([]WorkspaceMember, error) {
	var result []WorkspaceMember
	if err := w.transport.Call(ctx, "list_workspace_members", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// InviteMember invites a user by email or by user id, or gives a member a new
// role. A user becomes a member only by accepting. It needs a user token of an
// owner or admin. On the REST transport, a call with neither or both of Email
// and UserID fails with a *ValidationError before any request.
func (w *WorkspaceClient) InviteMember(ctx context.Context, in InviteMemberInput) (*MemberInvite, error) {
	params := map[string]any{"role": in.Role}
	if in.Email != "" {
		params["email"] = in.Email
	}
	if in.UserID != "" {
		params["user_id"] = in.UserID
	}
	var result MemberInvite
	if err := w.transport.Call(ctx, "invite_workspace_member", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// RemoveMember removes a member. It needs a user token of an owner or admin.
func (w *WorkspaceClient) RemoveMember(ctx context.Context, userID string) error {
	return w.transport.Call(ctx, "remove_workspace_member", map[string]any{"user_id": userID}, nil)
}

// ListInvitations lists the workspace's open invitations, newest first. It
// needs a user token of an owner or admin.
func (w *WorkspaceClient) ListInvitations(ctx context.Context) ([]WorkspaceInvitation, error) {
	var result []WorkspaceInvitation
	if err := w.transport.Call(ctx, "list_workspace_invitations", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// RevokeInvitation closes a pending invitation. It needs a user token of an
// owner or admin.
func (w *WorkspaceClient) RevokeInvitation(ctx context.Context, invitationID string) error {
	return w.transport.Call(ctx, "revoke_workspace_invitation", map[string]any{"invitation_id": invitationID}, nil)
}

// ListMyInvitations lists the invitations that the caller can accept. An API
// key lists those of its owner.
func (w *WorkspaceClient) ListMyInvitations(ctx context.Context) ([]WorkspaceInvitation, error) {
	var result []WorkspaceInvitation
	if err := w.transport.Call(ctx, "list_my_invitations", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// AcceptInvitation joins the workspace of an invitation addressed to the
// caller. It needs a user token.
func (w *WorkspaceClient) AcceptInvitation(ctx context.Context, invitationID string) (*WorkspaceInvitation, error) {
	var result WorkspaceInvitation
	if err := w.transport.Call(ctx, "accept_invitation", map[string]any{"invitation_id": invitationID}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// DeclineInvitation closes an invitation addressed to the caller. It needs a
// user token.
func (w *WorkspaceClient) DeclineInvitation(ctx context.Context, invitationID string) error {
	return w.transport.Call(ctx, "decline_invitation", map[string]any{"invitation_id": invitationID}, nil)
}

// Leave leaves the workspace workspaceID. It needs a user token. NAMS keeps a
// workspace's last owner.
func (w *WorkspaceClient) Leave(ctx context.Context, workspaceID string) error {
	return w.transport.Call(ctx, "leave_workspace", map[string]any{"workspace_id": workspaceID}, nil)
}

// GetDatabase reads the workspace's database mode and connection, without the
// password. It needs a user token or an Admin API key.
func (w *WorkspaceClient) GetDatabase(ctx context.Context) (*DatabaseConfig, error) {
	var result DatabaseConfig
	if err := w.transport.Call(ctx, "get_workspace_database", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// SwitchDatabaseOption configures SwitchDatabase.
type SwitchDatabaseOption func(*switchDatabaseParams)

type switchDatabaseParams struct{ connection *DatabaseConnectionInput }

// WithDatabaseConnection names the external Neo4j that SwitchDatabase
// switches to.
func WithDatabaseConnection(conn DatabaseConnectionInput) SwitchDatabaseOption {
	return func(p *switchDatabaseParams) { p.connection = &conn }
}

func connectionParams(conn DatabaseConnectionInput) map[string]any {
	params := map[string]any{"uri": conn.URI, "username": conn.Username, "password": conn.Password}
	if conn.Database != "" {
		params["database"] = conn.Database
	}
	return params
}

// SwitchDatabase switches between a managed database and an external Neo4j.
// NAMS tests an external one before it switches, and copies no data. When a
// managed database is still starting, the result has Retry: the workspace is
// managed, and Provision continues the work. A self-hosted NAMS answers a
// switch to managed with 409 managed_provisioning_disabled. It needs a user token of an owner or admin.
// On the REST transport, a switch to external without WithDatabaseConnection
// fails with a *ValidationError before any request.
func (w *WorkspaceClient) SwitchDatabase(ctx context.Context, mode DatabaseMode, opts ...SwitchDatabaseOption) (*DatabaseSwitch, error) {
	var p switchDatabaseParams
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{"mode": mode}
	if p.connection != nil {
		params["connection"] = connectionParams(*p.connection)
	}
	var result DatabaseSwitch
	if err := w.transport.Call(ctx, "switch_workspace_database", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// TestDatabaseConnection tests an external Neo4j without storing anything. It
// needs a user token of an owner or admin.
func (w *WorkspaceClient) TestDatabaseConnection(ctx context.Context, conn DatabaseConnectionInput) (*DatabaseConnectionTest, error) {
	var result DatabaseConnectionTest
	if err := w.transport.Call(ctx, "test_workspace_database_connection", connectionParams(conn), &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// RevealDatabaseCredentials reads the workspace's database with its password.
// NAMS audits each call. The client never logs a response body, and keeps no
// copy: do not log the result. It needs a user token of an owner or admin.
func (w *WorkspaceClient) RevealDatabaseCredentials(ctx context.Context) (*DatabaseConfig, error) {
	var result DatabaseConfig
	if err := w.transport.Call(ctx, "reveal_workspace_database_credentials", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetResolutionConfig reads the workspace's entity-resolution thresholds, or
// NAMS's defaults.
func (w *WorkspaceClient) GetResolutionConfig(ctx context.Context) (*ResolutionConfig, error) {
	var result ResolutionConfig
	if err := w.transport.Call(ctx, "get_resolution_config", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// SetResolutionConfig sets the entity-resolution thresholds. A nil field takes
// NAMS's default, not its stored value. NAMS corrects a combination that
// cannot work, and returns what it stored. It needs a user token of an owner
// or admin.
func (w *WorkspaceClient) SetResolutionConfig(ctx context.Context, cfg ResolutionConfig) (*ResolutionConfig, error) {
	params := map[string]any{}
	setIf(params, "enabled", cfg.Enabled)
	setIf(params, "auto_merge_threshold", cfg.AutoMergeThreshold)
	setIf(params, "review_threshold", cfg.ReviewThreshold)
	setIf(params, "embedding_weight", cfg.EmbeddingWeight)
	setIf(params, "fuzzy_weight", cfg.FuzzyWeight)
	setIf(params, "fuzzy_min_score", cfg.FuzzyMinScore)
	setIf(params, "semantic_min_score", cfg.SemanticMinScore)
	setIf(params, "top_k", cfg.TopK)
	setIf(params, "type_strict", cfg.TypeStrict)
	setIf(params, "coref_merge", cfg.CorefMerge)
	setIf(params, "vector_overfetch", cfg.VectorOverfetch)
	var result ResolutionConfig
	if err := w.transport.Call(ctx, "set_resolution_config", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// setIf sets params[name] to *v when v is not nil.
func setIf[T any](params map[string]any, name string, v *T) {
	if v != nil {
		params[name] = *v
	}
}

// GetRelationsConfig reads the workspace's typed-relation allowlist, or NAMS's
// defaults, with what the active ontology adds.
func (w *WorkspaceClient) GetRelationsConfig(ctx context.Context) (*RelationsConfig, error) {
	var result RelationsConfig
	if err := w.transport.Call(ctx, "get_relations_config", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// SetRelationsConfig sets the typed-relation allowlist. A nil field takes
// NAMS's default, not its stored value; OntologyTypes and
// EffectiveAllowedTypes are not sent. It needs a user token of an owner or
// admin.
func (w *WorkspaceClient) SetRelationsConfig(ctx context.Context, cfg RelationsConfig) (*RelationsConfig, error) {
	params := map[string]any{}
	setIf(params, "enabled", cfg.Enabled)
	if cfg.AllowedTypes != nil {
		params["allowed_types"] = cfg.AllowedTypes
	}
	if cfg.FallbackType != "" {
		params["fallback_type"] = cfg.FallbackType
	}
	setIf(params, "min_confidence", cfg.MinConfidence)
	if cfg.CustomDescriptions != nil {
		params["custom_descriptions"] = cfg.CustomDescriptions
	}
	var result RelationsConfig
	if err := w.transport.Call(ctx, "set_relations_config", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}
