package nams

import (
	"context"
	"strings"
)

// OntologyClient manages the ontologies that extraction validates against.
// Hosted only: on the bridge transport each method returns a
// *NotSupportedError before any request.
type OntologyClient struct {
	transport Transport
}

// PropertyDef is a typed property of an entity or relationship type.
type PropertyDef struct {
	Name string `json:"name"`
	// Type is string, datetime, date, float or integer.
	Type     string   `json:"type"`
	Required bool     `json:"required,omitempty"`
	Unique   bool     `json:"unique,omitempty"`
	Enum     []string `json:"enum,omitempty"`
	// PII has the workspace's PII action transform the property's values
	// wherever they flow.
	PII bool `json:"pii,omitempty"`
	// Default is any JSON value, passed as it is.
	Default any `json:"default,omitempty"`
}

// EntityTypeDef is an entity type, mapped onto a POLE+O type.
type EntityTypeDef struct {
	Label string `json:"label"`
	// PoleType is PERSON, ORGANIZATION, LOCATION, EVENT or OBJECT.
	PoleType    string `json:"pole_type"`
	Subtype     string `json:"subtype,omitempty"`
	Description string `json:"description,omitempty"`
	Color       string `json:"color,omitempty"`
	Icon        string `json:"icon,omitempty"`
	// PIISensitive subjects the type's entities to redaction policies.
	PIISensitive bool          `json:"pii_sensitive,omitempty"`
	Properties   []PropertyDef `json:"properties,omitempty"`
}

// RelationshipDef is a relationship type between two entity types.
type RelationshipDef struct {
	Type        string        `json:"type"`
	Source      string        `json:"source"`
	Target      string        `json:"target"`
	Description string        `json:"description,omitempty"`
	Cardinality string        `json:"cardinality,omitempty"`
	Properties  []PropertyDef `json:"properties,omitempty"`
}

// DomainInfo names an ontology: NAMS takes its identity from ID and Name.
type DomainInfo struct {
	ID          string `json:"id"`
	Name        string `json:"name"`
	Description string `json:"description,omitempty"`
	Tagline     string `json:"tagline,omitempty"`
	Emoji       string `json:"emoji,omitempty"`
}

// OntologyDocument is the schema of an ontology. Its json tags name the
// fields as NAMS spells them.
type OntologyDocument struct {
	Domain        *DomainInfo       `json:"domain,omitempty"`
	EntityTypes   []EntityTypeDef   `json:"entity_types,omitempty"`
	Relationships []RelationshipDef `json:"relationships,omitempty"`
	// ExtractionAliases maps an extraction surface form to a declared
	// entity-type label.
	ExtractionAliases map[string]string `json:"extraction_aliases,omitempty"`
}

// OntologySummary is one system template or workspace-owned ontology.
type OntologySummary struct {
	ID              string `json:"id"`
	Name            string `json:"name"`
	DisplayName     string `json:"display_name,omitempty"`
	Description     string `json:"description,omitempty"`
	Emoji           string `json:"emoji,omitempty"`
	Tagline         string `json:"tagline,omitempty"`
	IsSystem        bool   `json:"is_system"`
	CurrentRevision int    `json:"current_revision,omitempty"`
	IsActive        bool   `json:"is_active"`
}

// OntologyVersion is one immutable revision of an ontology.
type OntologyVersion struct {
	ID         string `json:"id"`
	OntologyID string `json:"ontology_id"`
	Revision   int    `json:"revision"`
	// ValidationMode is strict, permissive or review.
	ValidationMode string            `json:"validation_mode"`
	Document       *OntologyDocument `json:"document,omitempty"`
	SchemaHash     string            `json:"schema_hash,omitempty"`
	CreatedBy      string            `json:"created_by,omitempty"`
	CreatedAt      FlexTime          `json:"created_at"`
	// Message is the revision's commit-style note.
	Message string `json:"message,omitempty"`
}

// OntologyRecord is an ontology without its versions.
type OntologyRecord struct {
	ID          string   `json:"id"`
	Name        string   `json:"name"`
	Description string   `json:"description,omitempty"`
	WorkspaceID string   `json:"workspace_id,omitempty"`
	IsSystem    bool     `json:"is_system"`
	SourceSHA   string   `json:"source_sha,omitempty"`
	CreatedBy   string   `json:"created_by,omitempty"`
	CreatedAt   FlexTime `json:"created_at"`
	// DeletedAt is set on a deleted ontology.
	DeletedAt *FlexTime `json:"deleted_at,omitempty"`
}

// Ontology is an ontology with its version history.
type Ontology struct {
	Record   OntologyRecord    `json:"record"`
	Versions []OntologyVersion `json:"versions"`
}

// ActiveOntology is the active document and the version it is bound to,
// which can be older than the ontology's latest revision.
type ActiveOntology struct {
	// Document is nil when NAMS sends no ontology.
	Document       *OntologyDocument `json:"document,omitempty"`
	ValidationMode string            `json:"validation_mode,omitempty"`
	Revision       int               `json:"revision,omitempty"`
	OntologyID     string            `json:"ontology_id,omitempty"`
	VersionID      string            `json:"version_id,omitempty"`
	SchemaHash     string            `json:"schema_hash,omitempty"`
}

// OntologyInput is a schema to store as a revision.
type OntologyInput struct {
	Schema OntologyDocument
	// ValidationMode is strict, permissive or review; empty leaves NAMS's
	// default.
	ValidationMode string
	// Message is a commit-style note on the revision.
	Message string
}

// ImportDocumentInput is a document to convert. Give Content, or a URL that
// NAMS fetches (https only).
type ImportDocumentInput struct {
	Content string
	URL     string
	// Format names the converter, such as "arrows"; empty lets NAMS detect
	// it.
	Format string
}

// ImportWarning is where a conversion guessed or dropped something.
type ImportWarning struct {
	Code    string `json:"code,omitempty"`
	Message string `json:"message,omitempty"`
	Path    string `json:"path,omitempty"`
}

// OntologyImportResult is a draft converted from an external format, which
// NAMS does not store.
type OntologyImportResult struct {
	Document       *OntologyDocument `json:"document,omitempty"`
	Warnings       []ImportWarning   `json:"warnings"`
	DetectedFormat string            `json:"detected_format,omitempty"`
	SuggestedName  string            `json:"suggested_name,omitempty"`
}

// EntityTypeChange names the fields of an entity type that changed.
type EntityTypeChange struct {
	Label  string   `json:"label"`
	Fields []string `json:"fields"`
}

// TypeRename is an entity type that was renamed.
type TypeRename struct {
	From string `json:"from"`
	To   string `json:"to"`
}

// EntityTypeDiff is how the entity types of two revisions differ.
type EntityTypeDiff struct {
	Added    []EntityTypeDef    `json:"added"`
	Removed  []EntityTypeDef    `json:"removed"`
	Modified []EntityTypeChange `json:"modified"`
	Renamed  []TypeRename       `json:"renamed"`
}

// RelationshipDiff is how the relationship types of two revisions differ.
type RelationshipDiff struct {
	Added   []RelationshipDef `json:"added"`
	Removed []RelationshipDef `json:"removed"`
}

// ModeChange is a change of validation mode.
type ModeChange struct {
	From string `json:"from"`
	To   string `json:"to"`
}

// OntologyDiff is how two revisions of an ontology differ.
type OntologyDiff struct {
	FromRevision  int              `json:"from_revision"`
	ToRevision    int              `json:"to_revision"`
	EntityTypes   EntityTypeDiff   `json:"entity_types"`
	Relationships RelationshipDiff `json:"relationships"`
	// ModeChange is nil when the validation mode did not change.
	ModeChange *ModeChange `json:"mode_change,omitempty"`
}

// TypeMapping re-labels the entities of one type as another.
type TypeMapping struct {
	From string `json:"from"`
	To   string `json:"to"`
	// MatchBy is "label" (NAMS's default), which matches nodes by label, or
	// "property", which matches them by Entity.type.
	MatchBy string `json:"match_by,omitempty"`
	// ToPole is the POLE base label to add in property mode.
	ToPole string `json:"to_pole,omitempty"`
}

// MigrationSpec is the migration that a job runs. Its json tags name the
// fields as NAMS spells them.
type MigrationSpec struct {
	FromVersionID string        `json:"from_version_id"`
	ToVersionID   string        `json:"to_version_id"`
	TypeMappings  []TypeMapping `json:"type_mappings"`
	// BatchSize caps the nodes of one transaction; 0 leaves NAMS's default
	// of 1000.
	BatchSize int `json:"batch_size,omitempty"`
	// DryRun only counts the nodes that would change.
	DryRun bool `json:"dry_run"`
	// DedupByName merges same-name entities of one type after the mappings.
	DedupByName bool `json:"dedup_by_name,omitempty"`
}

// MigrationJob is an asynchronous migration that re-labels entities.
type MigrationJob struct {
	ID          string         `json:"id"`
	OntologyID  string         `json:"ontology_id,omitempty"`
	WorkspaceID string         `json:"workspace_id,omitempty"`
	Spec        *MigrationSpec `json:"spec,omitempty"`
	// Status is pending, running, paused, completed or failed.
	Status       string    `json:"status,omitempty"`
	Total        int       `json:"total"`
	Processed    int       `json:"processed"`
	Errored      int       `json:"errored"`
	ErrorMessage string    `json:"error_message,omitempty"`
	CreatedBy    string    `json:"created_by,omitempty"`
	CreatedAt    FlexTime  `json:"created_at"`
	UpdatedAt    FlexTime  `json:"updated_at"`
	StartedAt    *FlexTime `json:"started_at,omitempty"`
	CompletedAt  *FlexTime `json:"completed_at,omitempty"`
}

// PendingType is a type that extraction met and the ontology version did not
// declare, in the ontology's review queue.
type PendingType struct {
	ID string `json:"id"`
	// Label is the type as extraction named it.
	Label string `json:"label"`
	// Status is pending, review, rejected or mapped, as NAMS names it; a
	// status that NAMS adds reads as it is.
	Status string `json:"status"`
	// Count is how many times extraction has met the type.
	Count int `json:"count"`
	// VersionID is the ontology version that extraction met the type under.
	VersionID         string   `json:"version_id"`
	FirstSeenEntityID string   `json:"first_seen_entity_id"`
	FirstSeenAt       FlexTime `json:"first_seen_at"`
}

// ListPendingTypesOption sets an optional field of ListPendingTypes.
type ListPendingTypesOption interface{ applyListPendingTypes(*listPendingTypesParams) }

type listPendingTypesParams struct {
	ontologyID    string
	ontologyIDSet bool
}

type listPendingTypesFunc func(*listPendingTypesParams)

func (f listPendingTypesFunc) applyListPendingTypes(p *listPendingTypesParams) { f(p) }

// WithPendingTypesOntologyID lists the pending types of every version of one
// ontology, not only those of the workspace's active version. A blank id,
// empty or whitespace only, fails the call with *ValidationError, before any
// request.
func WithPendingTypesOntologyID(id string) ListPendingTypesOption {
	return listPendingTypesFunc(func(p *listPendingTypesParams) {
		p.ontologyID = id
		p.ontologyIDSet = true
	})
}

// List lists the system templates and the workspace's own ontologies.
func (o *OntologyClient) List(ctx context.Context) ([]OntologySummary, error) {
	result := []OntologySummary{}
	if err := o.transport.Call(ctx, "list_ontologies", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// Get returns one ontology, system or workspace-owned, with its version
// history.
func (o *OntologyClient) Get(ctx context.Context, ontologyID string) (*Ontology, error) {
	var result Ontology
	if err := o.transport.Call(ctx, "get_ontology", map[string]any{"ontology_id": ontologyID}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetVersion returns one revision of an ontology, with its document.
func (o *OntologyClient) GetVersion(ctx context.Context, ontologyID string, revision int) (*OntologyVersion, error) {
	var result OntologyVersion
	params := map[string]any{"ontology_id": ontologyID, "revision": revision}
	if err := o.transport.Call(ctx, "get_ontology_version", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetActive returns the active document and the version it is bound to.
func (o *OntologyClient) GetActive(ctx context.Context) (*ActiveOntology, error) {
	var result ActiveOntology
	if err := o.transport.Call(ctx, "get_active_ontology", map[string]any{}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// CloneTemplate copies a system template into a workspace-owned ontology,
// and returns its first revision.
func (o *OntologyClient) CloneTemplate(ctx context.Context, templateName string) (*OntologyVersion, error) {
	return o.version(ctx, "clone_ontology", map[string]any{"template_name": templateName})
}

// Create stores in.Schema as a new ontology. NAMS takes its identity from
// the schema's Domain.
func (o *OntologyClient) Create(ctx context.Context, in OntologyInput) (*OntologyVersion, error) {
	return o.version(ctx, "create_ontology", revisionParams(in))
}

// Update stores in.Schema as the next revision of a workspace-owned
// ontology.
func (o *OntologyClient) Update(ctx context.Context, ontologyID string, in OntologyInput) (*OntologyVersion, error) {
	params := revisionParams(in)
	params["ontology_id"] = ontologyID
	return o.version(ctx, "update_ontology", params)
}

// Activate binds a version: extraction validates against it from now on.
func (o *OntologyClient) Activate(ctx context.Context, versionID string) (*OntologyVersion, error) {
	return o.version(ctx, "activate_ontology", map[string]any{"version_id": versionID})
}

// Delete deletes a workspace-owned ontology.
func (o *OntologyClient) Delete(ctx context.Context, ontologyID string) error {
	return o.transport.Call(ctx, "delete_ontology", map[string]any{"ontology_id": ontologyID}, nil)
}

// ImportDocument converts an Arrows, Neo4j Data Importer, RDF, GraphQL,
// Cypher, LinkML or native document into a draft, which NAMS does not store.
// Pass the draft's Document to Create to store it.
func (o *OntologyClient) ImportDocument(ctx context.Context, in ImportDocumentInput) (*OntologyImportResult, error) {
	if in.Content == "" && in.URL == "" {
		return nil, &ValidationError{MemoryError{Message: "ImportDocument needs Content or URL"}}
	}
	params := map[string]any{}
	for name, value := range map[string]string{"content": in.Content, "url": in.URL, "format": in.Format} {
		if value != "" {
			params[name] = value
		}
	}
	var result OntologyImportResult
	if err := o.transport.Call(ctx, "import_ontology", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// Diff returns how two revisions of an ontology differ.
func (o *OntologyClient) Diff(ctx context.Context, ontologyID string, fromRevision, toRevision int) (*OntologyDiff, error) {
	var result OntologyDiff
	if err := o.transport.Call(ctx, "diff_ontology", map[string]any{
		"ontology_id":   ontologyID,
		"from_revision": fromRevision,
		"to_revision":   toRevision,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// Migrate queues a migration that re-labels the entities of the graph, and
// returns its job; poll GetMigration for its progress.
func (o *OntologyClient) Migrate(ctx context.Context, ontologyID string, spec MigrationSpec) (*MigrationJob, error) {
	return o.job(ctx, "migrate_ontology", map[string]any{"ontology_id": ontologyID, "spec": spec})
}

// GetMigration returns a migration job.
func (o *OntologyClient) GetMigration(ctx context.Context, jobID string) (*MigrationJob, error) {
	return o.job(ctx, "get_ontology_migration", map[string]any{"job_id": jobID})
}

// ListPendingTypes returns the pending types that extraction met under the
// workspace's active version, or with WithPendingTypesOntologyID under any
// version of that ontology, the most often seen first.
func (o *OntologyClient) ListPendingTypes(ctx context.Context, opts ...ListPendingTypesOption) ([]PendingType, error) {
	var p listPendingTypesParams
	for _, opt := range opts {
		opt.applyListPendingTypes(&p)
	}
	params := map[string]any{}
	if p.ontologyIDSet {
		// The transport reads an empty id as none, which would list the active
		// version's types instead.
		if strings.TrimSpace(p.ontologyID) == "" {
			return nil, &ValidationError{MemoryError{Message: `method "list_pending_types": the ontology ID must not be blank`}}
		}
		params["ontology_id"] = p.ontologyID
	}
	result := []PendingType{}
	if err := o.transport.Call(ctx, "list_pending_types", params, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// MapPendingType maps a pending type to target, an entity type that the
// ontology declares: NAMS stores a new revision with the type's label as an
// extraction alias of target, and marks the type mapped. The revision is not
// active until Activate binds it. A pending type that was not met under a
// version of this ontology fails with NAMS's 404, a system template with
// ErrForbidden, and a target that the ontology does not declare with
// ErrUnprocessableEntity.
func (o *OntologyClient) MapPendingType(ctx context.Context, ontologyID, pendingTypeID, target string) (*OntologyVersion, error) {
	return o.version(ctx, "map_pending_type", map[string]any{
		"ontology_id":     ontologyID,
		"pending_type_id": pendingTypeID,
		"target":          target,
	})
}

func revisionParams(in OntologyInput) map[string]any {
	params := map[string]any{"ontology": in.Schema}
	if in.ValidationMode != "" {
		params["validation_mode"] = in.ValidationMode
	}
	if in.Message != "" {
		params["message"] = in.Message
	}
	return params
}

func (o *OntologyClient) version(ctx context.Context, method string, params map[string]any) (*OntologyVersion, error) {
	var result OntologyVersion
	if err := o.transport.Call(ctx, method, params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

func (o *OntologyClient) job(ctx context.Context, method string, params map[string]any) (*MigrationJob, error) {
	var result MigrationJob
	if err := o.transport.Call(ctx, method, params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}
