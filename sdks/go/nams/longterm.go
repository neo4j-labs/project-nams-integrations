package nams

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
)

// LongTermMemory provides entity, preference, fact, and graph operations.
type LongTermMemory struct {
	transport Transport
}

// AddEntity creates an entity in the knowledge graph. When NAMS merges the
// name onto an existing entity, AddEntity returns that entity, read with
// GetEntity, with its Resolution set; when that entity is gone, it returns
// the name and type that were sent, under the existing entity's id.
func (l *LongTermMemory) AddEntity(ctx context.Context, name, entityType string, opts ...AddEntityOption) (*BaseEntity, error) {
	p := addEntityParams{}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"name":        name,
		"entity_type": entityType,
		"type":        entityType,
	}
	if p.description != "" {
		params["description"] = p.description
	}
	var result struct {
		BaseEntity
		Resolution string `json:"resolution"`
		MergedInto string `json:"merged_into"`
	}
	if err := l.transport.Call(ctx, "add_entity", params, &result); err != nil {
		return nil, err
	}
	if result.Resolution != "merged" {
		return &result.BaseEntity, nil
	}

	resolution := &EntityResolution{Outcome: result.Resolution, MergedInto: result.MergedInto, Confidence: result.Confidence}
	if resolution.MergedInto == "" {
		resolution.MergedInto = result.ID
	}
	entity, err := l.GetEntity(ctx, resolution.MergedInto)
	var te *TransportError
	switch {
	case errors.As(err, &te) && te.StatusCode == http.StatusNotFound:
		entity = &BaseEntity{ID: resolution.MergedInto, Name: name, Type: entityType}
	case err != nil:
		return nil, err
	}
	entity.Resolution = resolution
	return entity, nil
}

// AddEntityOption sets an optional field of AddEntity.
type AddEntityOption func(*addEntityParams)

type addEntityParams struct{ description string }

// WithDescription sets the entity description.
func WithDescription(d string) AddEntityOption {
	return func(p *addEntityParams) { p.description = d }
}

// AddPreference stores a user preference.
func (l *LongTermMemory) AddPreference(ctx context.Context, category, preference string, opts ...AddPreferenceOption) (*Preference, error) {
	p := addPreferenceParams{}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"category":   category,
		"preference": preference,
	}
	if p.prefContext != "" {
		params["context"] = p.prefContext
	}
	var result Preference
	if err := l.transport.Call(ctx, "add_preference", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// AddPreferenceOption sets an optional field of AddPreference.
type AddPreferenceOption func(*addPreferenceParams)

type addPreferenceParams struct{ prefContext string }

// WithContext sets the preference context.
func WithContext(c string) AddPreferenceOption {
	return func(p *addPreferenceParams) { p.prefContext = c }
}

// AddFact stores a subject-predicate-object fact triple.
func (l *LongTermMemory) AddFact(ctx context.Context, subject, predicate, obj string) (*Fact, error) {
	var result Fact
	if err := l.transport.Call(ctx, "add_fact", map[string]any{
		"subject":   subject,
		"predicate": predicate,
		"obj":       obj,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// SearchEntities searches entities by semantic similarity.
func (l *LongTermMemory) SearchEntities(ctx context.Context, query string, limit int) ([]BaseEntity, error) {
	var result []BaseEntity
	if err := l.transport.Call(ctx, "search_entities", map[string]any{
		"query": query,
		"limit": limit,
	}, &result); err != nil {
		return nil, err
	}
	if result == nil {
		return []BaseEntity{}, nil
	}
	return result, nil
}

// SearchPreferences searches preferences by semantic similarity.
func (l *LongTermMemory) SearchPreferences(ctx context.Context, query string, opts ...SearchPreferencesOption) ([]Preference, error) {
	p := searchPreferencesParams{limit: 10}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"query": query,
		"limit": p.limit,
	}
	if p.category != "" {
		params["category"] = p.category
	}
	var result []Preference
	if err := l.transport.Call(ctx, "search_preferences", params, &result); err != nil {
		return nil, err
	}
	if result == nil {
		return []Preference{}, nil
	}
	return result, nil
}

// SearchPreferencesOption sets an optional field of SearchPreferences.
type SearchPreferencesOption func(*searchPreferencesParams)

type searchPreferencesParams struct {
	category string
	limit    int
}

// WithCategory filters preferences by category.
func WithCategory(c string) SearchPreferencesOption {
	return func(p *searchPreferencesParams) { p.category = c }
}

// WithPrefsLimit sets the preference search limit.
func WithPrefsLimit(n int) SearchPreferencesOption {
	return func(p *searchPreferencesParams) { p.limit = n }
}

// GetEntityByName returns the entity that best matches name, or nil when
// none does. On REST the match follows NAMS's resolver: case, punctuation and
// corporate suffixes are ignored, aliases count, and one name can match
// entities of several types.
func (l *LongTermMemory) GetEntityByName(ctx context.Context, name string) (*BaseEntity, error) {
	var result *BaseEntity
	if err := l.transport.Call(ctx, "get_entity_by_name", map[string]any{
		"name": name,
	}, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// GetRelatedEntities retrieves entities related to the given entity.
func (l *LongTermMemory) GetRelatedEntities(ctx context.Context, entityID string, opts ...GetRelatedEntitiesOption) ([]BaseEntity, error) {
	p := getRelatedEntitiesParams{depth: 1}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"entity_id": entityID,
		"depth":     p.depth,
	}
	if p.relationshipType != "" {
		params["relationship_type"] = p.relationshipType
	}
	var result []BaseEntity
	if err := l.transport.Call(ctx, "get_related_entities", params, &result); err != nil {
		return nil, err
	}
	if result == nil {
		return []BaseEntity{}, nil
	}
	return result, nil
}

// GetRelatedEntitiesOption sets an optional field of GetRelatedEntities.
type GetRelatedEntitiesOption func(*getRelatedEntitiesParams)

type getRelatedEntitiesParams struct {
	relationshipType string
	depth            int
}

// WithRelType filters related entities by relationship type.
func WithRelType(t string) GetRelatedEntitiesOption {
	return func(p *getRelatedEntitiesParams) { p.relationshipType = t }
}

// WithDepth sets the traversal depth.
func WithDepth(d int) GetRelatedEntitiesOption {
	return func(p *getRelatedEntitiesParams) { p.depth = d }
}

// AddRelationship creates a typed relationship between two entities.
func (l *LongTermMemory) AddRelationship(ctx context.Context, sourceID, targetID, relType string, opts ...AddRelationshipOption) (*Relationship, error) {
	p := addRelationshipParams{}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"source_id":         sourceID,
		"target_id":         targetID,
		"relationship_type": relType,
	}
	if len(p.properties) > 0 {
		params["properties"] = p.properties
	}
	var result Relationship
	if err := l.transport.Call(ctx, "add_relationship", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// AddRelationshipOption sets an optional field of AddRelationship.
type AddRelationshipOption func(*addRelationshipParams)

type addRelationshipParams struct{ properties map[string]any }

// WithProperties sets the relationship's properties, sent as they are.
func WithProperties(props map[string]any) AddRelationshipOption {
	return func(p *addRelationshipParams) { p.properties = props }
}

// MergeDuplicateEntitiesOption sets an optional field of MergeDuplicateEntities.
type MergeDuplicateEntitiesOption func(*mergeDuplicateEntitiesParams)

type mergeDuplicateEntitiesParams struct{ canonicalName string }

// WithCanonicalName names the entity that remains after the merge.
func WithCanonicalName(name string) MergeDuplicateEntitiesOption {
	return func(p *mergeDuplicateEntitiesParams) { p.canonicalName = name }
}

// MergeDuplicateEntities merges sourceID into targetID, and returns the entity
// that remains.
//
// On the REST transport this is two requests with WithCanonicalName: the
// merge, then a PUT that names the entity that remains. NAMS may resolve the
// target to its canonical entity, which is then the entity that remains and
// gets the name. When the PUT fails, the merge has happened, and the call
// returns the error of the PUT.
func (l *LongTermMemory) MergeDuplicateEntities(ctx context.Context, sourceID, targetID string, opts ...MergeDuplicateEntitiesOption) (*BaseEntity, error) {
	p := mergeDuplicateEntitiesParams{}
	for _, o := range opts {
		o(&p)
	}
	params := map[string]any{
		"source_id": sourceID,
		"target_id": targetID,
	}
	if p.canonicalName != "" {
		params["canonical_name"] = p.canonicalName
	}
	var result BaseEntity
	if err := l.transport.Call(ctx, "merge_duplicate_entities", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// ============================================================================
// Volume 5 / hosted-native methods
// ============================================================================

// ListEntities lists entities, most recently updated first, optionally
// filtered by type. NAMS returns at most limit of them (0 leaves its default
// of 50; it takes at most 200) and has no cursor; Truncated reports that there
// may be more.
func (l *LongTermMemory) ListEntities(ctx context.Context, entityType string, limit int) (*EntityList, error) {
	params := map[string]any{}
	if entityType != "" {
		params["type"] = entityType
	}
	if limit > 0 {
		params["limit"] = limit
	}
	var raw json.RawMessage
	if err := l.transport.Call(ctx, "list_entities", params, &raw); err != nil {
		return nil, err
	}
	list := EntityList{}
	if err := decodePage(raw, &list.Entities, &list); err != nil {
		return nil, fmt.Errorf("decoding list_entities: %w", err)
	}
	return &list, nil
}

// GetEntity fetches one entity (with relationships) by id.
func (l *LongTermMemory) GetEntity(ctx context.Context, entityID string) (*BaseEntity, error) {
	var result BaseEntity
	if err := l.transport.Call(ctx, "get_entity", map[string]any{
		"entity_id": entityID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// UpdateEntityParams configures UpdateEntity.
type UpdateEntityParams struct {
	Name        string
	Description string
}

// UpdateEntity updates an existing entity's name and/or description, and
// returns it as it is after the update.
func (l *LongTermMemory) UpdateEntity(ctx context.Context, entityID string, p UpdateEntityParams) (*BaseEntity, error) {
	params := map[string]any{
		"entity_id": entityID,
	}
	if p.Name != "" {
		params["name"] = p.Name
	}
	if p.Description != "" {
		params["description"] = p.Description
	}
	var result BaseEntity
	if err := l.transport.Call(ctx, "update_entity", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// DeleteEntity deletes an entity by id.
func (l *LongTermMemory) DeleteEntity(ctx context.Context, entityID string) error {
	return l.transport.Call(ctx, "delete_entity", map[string]any{
		"entity_id": entityID,
	}, nil)
}

// SetEntityFeedback scores an entity 0-1 and optionally marks it confirmed.
func (l *LongTermMemory) SetEntityFeedback(ctx context.Context, entityID string, userScore float64, confirmed bool) (*EntityFeedbackResult, error) {
	var result EntityFeedbackResult
	if err := l.transport.Call(ctx, "set_entity_feedback", map[string]any{
		"entity_id":  entityID,
		"user_score": userScore,
		"confirmed":  confirmed,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetEntityHistory returns all cross-conversation mentions of this entity.
func (l *LongTermMemory) GetEntityHistory(ctx context.Context, entityID string) (*EntityHistory, error) {
	var result EntityHistory
	if err := l.transport.Call(ctx, "get_entity_history", map[string]any{
		"entity_id": entityID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// MergeEntities merges sourceID into targetID via the hosted REST endpoint.
func (l *LongTermMemory) MergeEntities(ctx context.Context, sourceID, targetID string) (*EntityMergeResult, error) {
	var result EntityMergeResult
	if err := l.transport.Call(ctx, "merge_entities", map[string]any{
		"source_id": sourceID,
		"target_id": targetID,
	}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetEntityGraph returns the graph view of the entities and their edges. NAMS
// returns at most 250 nodes, or the limit of WithGraphLimit (at most 1000);
// Truncated reports that the graph may have more.
func (l *LongTermMemory) GetEntityGraph(ctx context.Context, opts ...GetEntityGraphOption) (*EntityGraph, error) {
	p := getEntityGraphParams{}
	for _, o := range opts {
		o(&p)
	}
	var params map[string]any
	if p.limit > 0 {
		params = map[string]any{"limit": p.limit}
	}
	var result EntityGraph
	if err := l.transport.Call(ctx, "get_entity_graph", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetEntityGraphOption sets an optional field of GetEntityGraph.
type GetEntityGraphOption func(*getEntityGraphParams)

type getEntityGraphParams struct {
	limit int
}

// WithGraphLimit sets the maximum number of nodes, 1 to 1000.
func WithGraphLimit(n int) GetEntityGraphOption {
	return func(p *getEntityGraphParams) { p.limit = n }
}
