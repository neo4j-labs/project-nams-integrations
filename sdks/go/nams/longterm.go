package nams

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"time"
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
		o.applyAddEntity(&p)
	}
	params := map[string]any{
		"name":        name,
		"entity_type": entityType,
		"type":        entityType,
	}
	if p.description != "" {
		params["description"] = p.description
	}
	if p.properties != nil {
		params["properties"] = p.properties
	}
	if err := p.user.addTo("add_entity", params); err != nil {
		return nil, err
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
	var read []GetEntityOption
	if p.user.set {
		read = append(read, WithUserID(p.user.id))
	}
	entity, err := l.GetEntity(ctx, resolution.MergedInto, read...)
	var te *TransportError
	switch {
	case errors.As(err, &te) && te.StatusCode == http.StatusNotFound:
		entity = &BaseEntity{ID: resolution.MergedInto, Name: name, Type: entityType, UserID: p.user.id}
	case err != nil:
		return nil, err
	}
	entity.Resolution = resolution
	return entity, nil
}

// AddEntityOption sets an optional field of AddEntity: WithDescription,
// WithEntityProperties, or WithUserID for the user whose memory the entity
// belongs to. With a user, the name resolves only against that user's
// entities; without one, the entity is shared and resolves only against
// shared ones.
type AddEntityOption interface{ applyAddEntity(*addEntityParams) }

type addEntityParams struct {
	description string
	properties  map[string]string
	user        userScope
}

type addEntityFunc func(*addEntityParams)

func (f addEntityFunc) applyAddEntity(p *addEntityParams) { f(p) }

// WithDescription sets the entity description.
func WithDescription(d string) AddEntityOption {
	return addEntityFunc(func(p *addEntityParams) { p.description = d })
}

// WithEntityProperties sets the entity's typed property values, sent with
// their keys as written; the active ontology's required properties must be
// there. REST only: the bridge transport fails with a *NotSupportedError
// before any request.
func WithEntityProperties(props map[string]string) AddEntityOption {
	return addEntityFunc(func(p *addEntityParams) { p.properties = props })
}

// BulkAddEntities creates entities in one request, in order: each one is
// resolved against those before it, so a duplicate in the list merges. An
// entity that NAMS does not write has its Error in its outcome, and the
// others are written. NAMS takes at most 100 entities per call, and refuses a
// longer or empty list with its 400. REST only: the bridge transport fails
// with a *NotSupportedError before any request.
func (l *LongTermMemory) BulkAddEntities(ctx context.Context, entities []NewEntity) (*BulkEntitiesResult, error) {
	items := make([]any, 0, len(entities))
	for _, e := range entities {
		item := map[string]any{"name": e.Name, "type": e.Type}
		if e.Description != "" {
			item["description"] = e.Description
		}
		if e.Properties != nil {
			item["properties"] = e.Properties
		}
		if err := itemUser(e.UserID).addTo("bulk_add_entities", item); err != nil {
			return nil, err
		}
		items = append(items, item)
	}
	result := BulkEntitiesResult{Results: []BulkEntityOutcome{}}
	if err := l.transport.Call(ctx, "bulk_add_entities", map[string]any{"entities": items}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// BulkAddRelationships creates relationships in one request. A relationship
// that NAMS does not write has its Error in its outcome, and the others are
// written. NAMS takes at most 100 relationships per call, and refuses a longer
// or empty list with its 400. REST only: the bridge transport fails with a
// *NotSupportedError before any request.
func (l *LongTermMemory) BulkAddRelationships(ctx context.Context, relationships []NewRelationship) (*BulkRelationshipsResult, error) {
	items := make([]any, 0, len(relationships))
	for _, r := range relationships {
		item := map[string]any{"source_id": r.SourceID, "target_id": r.TargetID, "relationship_type": r.RelationshipType}
		if r.Confidence != nil {
			if err := checkRelationshipConfidence("BulkAddRelationships", *r.Confidence); err != nil {
				return nil, err
			}
			item["confidence"] = *r.Confidence
		}
		if r.Properties != nil {
			item["properties"] = r.Properties
		}
		if err := itemUser(r.UserID).addTo("bulk_add_relationships", item); err != nil {
			return nil, err
		}
		items = append(items, item)
	}
	result := BulkRelationshipsResult{Results: []BulkRelationshipOutcome{}}
	if err := l.transport.Call(ctx, "bulk_add_relationships", map[string]any{"relationships": items}, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// checkRelationshipConfidence refuses a confidence that NAMS refuses, 0 or
// below or above 1. NaN and an infinity, which JSON cannot carry, fall
// outside the range too.
func checkRelationshipConfidence(method string, confidence float64) error {
	if confidence > 0 && confidence <= 1 {
		return nil
	}
	return &ValidationError{MemoryError{Message: method + ": confidence must be above 0 and at most 1"}}
}

// itemUser is the user of one item of a bulk write, where an empty one is a
// shared item.
func itemUser(userID string) userScope { return userScope{id: userID, set: userID != ""} }

// ExpandGraph returns the neighbourhood of a node of any memory label, up to
// the depth of WithDepth (NAMS walks 1 hop by default): its new neighbours,
// and the relationships among them, the node and loadedIDs. Pass the ids
// already shown as loadedIDs to read only what is new. NAMS returns 200 new
// neighbours at most, and takes 1000 loadedIDs at most. With WithUserID, only
// that user's memory. REST only: the bridge transport fails with a
// *NotSupportedError before any request.
func (l *LongTermMemory) ExpandGraph(ctx context.Context, nodeID string, loadedIDs []string, opts ...ExpandGraphOption) (*ExpandedGraph, error) {
	p := expandGraphParams{}
	for _, o := range opts {
		o.applyExpandGraph(&p)
	}
	if loadedIDs == nil {
		loadedIDs = []string{}
	}
	params := map[string]any{"node_id": nodeID, "loaded_ids": loadedIDs}
	if p.depth != nil {
		params["depth"] = *p.depth
	}
	if err := p.user.addTo("expand_graph", params); err != nil {
		return nil, err
	}
	result := ExpandedGraph{Nodes: []ExpandedNode{}, Edges: []ExpandedEdge{}}
	if err := l.transport.Call(ctx, "expand_graph", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// ExpandGraphOption sets an optional field of ExpandGraph: WithDepth or
// WithUserID.
type ExpandGraphOption interface{ applyExpandGraph(*expandGraphParams) }

type expandGraphParams struct {
	depth *int
	user  userScope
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
func (l *LongTermMemory) SearchEntities(ctx context.Context, query string, limit int, opts ...SearchEntitiesOption) ([]BaseEntity, error) {
	p := searchEntitiesParams{}
	for _, o := range opts {
		o.applySearchEntities(&p)
	}
	params := map[string]any{
		"query": query,
		"limit": limit,
	}
	if p.entityType != "" {
		params["type"] = p.entityType
	}
	if err := p.user.addTo("search_entities", params); err != nil {
		return nil, err
	}
	var result []BaseEntity
	if err := l.transport.Call(ctx, "search_entities", params, &result); err != nil {
		return nil, err
	}
	if result == nil {
		return []BaseEntity{}, nil
	}
	return result, nil
}

// SearchEntitiesOption sets an optional field of SearchEntities:
// WithEntityType or WithUserID.
type SearchEntitiesOption interface{ applySearchEntities(*searchEntitiesParams) }

type searchEntitiesParams struct {
	entityType string
	user       userScope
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
func (l *LongTermMemory) GetEntityByName(ctx context.Context, name string, opts ...GetEntityByNameOption) (*BaseEntity, error) {
	p := getEntityByNameParams{}
	for _, o := range opts {
		o.applyGetEntityByName(&p)
	}
	params := map[string]any{"name": name}
	if p.entityType != "" {
		params["type"] = p.entityType
	}
	if err := p.user.addTo("get_entity_by_name", params); err != nil {
		return nil, err
	}
	var result *BaseEntity
	if err := l.transport.Call(ctx, "get_entity_by_name", params, &result); err != nil {
		return nil, err
	}
	return result, nil
}

// GetEntityByNameOption sets an optional field of GetEntityByName:
// WithEntityType or WithUserID.
type GetEntityByNameOption interface{ applyGetEntityByName(*getEntityByNameParams) }

type getEntityByNameParams struct {
	entityType string
	user       userScope
}

// EntityTypeOption keeps the matches of GetEntityByName or SearchEntities,
// or the nodes of GetEntityGraph, that have one type.
type EntityTypeOption struct{ entityType string }

// WithEntityType keeps the entities that have this type, which NAMS compares
// without regard to case; for GetEntityGraph, "__other__" keeps those whose
// type the active ontology does not declare. REST only: the bridge transport
// fails with a *NotSupportedError before any request.
func WithEntityType(t string) EntityTypeOption { return EntityTypeOption{entityType: t} }

func (o EntityTypeOption) applyGetEntityByName(p *getEntityByNameParams) { p.entityType = o.entityType }

func (o EntityTypeOption) applySearchEntities(p *searchEntitiesParams) { p.entityType = o.entityType }

func (o EntityTypeOption) applyGetEntityGraph(p *getEntityGraphParams) { p.entityType = o.entityType }

// GetRelatedEntities returns the entities that relationships between
// entities reach from entityID, in both directions, up to the depth of
// WithDepth (1 by default). Over REST NAMS returns them nearest first, each
// with its Hops, at most the limit of WithRelatedLimit (50 by default, 200 at
// most), and sets Truncated when it reached more. An unknown entity, or one
// outside the memory of WithUserID, fails with NAMS's 404.
func (l *LongTermMemory) GetRelatedEntities(ctx context.Context, entityID string, opts ...GetRelatedEntitiesOption) (*RelatedEntityList, error) {
	p := getRelatedEntitiesParams{depth: 1}
	for _, o := range opts {
		o.applyGetRelatedEntities(&p)
	}
	params := map[string]any{
		"entity_id": entityID,
		"depth":     p.depth,
	}
	if p.relationshipType != "" {
		params["relationship_type"] = p.relationshipType
	}
	if p.limit > 0 {
		params["limit"] = p.limit
	}
	if err := p.user.addTo("get_related_entities", params); err != nil {
		return nil, err
	}
	var raw json.RawMessage
	if err := l.transport.Call(ctx, "get_related_entities", params, &raw); err != nil {
		return nil, err
	}
	list := RelatedEntityList{Entities: []RelatedEntity{}}
	if err := decodePage(raw, &list.Entities, &list); err != nil {
		return nil, fmt.Errorf("decoding get_related_entities: %w", err)
	}
	return &list, nil
}

// GetRelatedEntitiesOption sets an optional field of GetRelatedEntities:
// WithRelType, WithDepth, WithRelatedLimit or WithUserID.
type GetRelatedEntitiesOption interface {
	applyGetRelatedEntities(*getRelatedEntitiesParams)
}

type getRelatedEntitiesParams struct {
	relationshipType string
	depth            int
	limit            int
	user             userScope
}

type getRelatedEntitiesFunc func(*getRelatedEntitiesParams)

func (f getRelatedEntitiesFunc) applyGetRelatedEntities(p *getRelatedEntitiesParams) { f(p) }

// WithRelType walks only relationships of this type. NAMS normalizes it as
// AddRelationship does: "works at" is WORKS_AT.
func WithRelType(t string) GetRelatedEntitiesOption {
	return getRelatedEntitiesFunc(func(p *getRelatedEntitiesParams) { p.relationshipType = t })
}

// DepthOption sets the hops that GetRelatedEntities or ExpandGraph walks.
type DepthOption struct{ depth int }

// WithDepth sets the hops to walk. The REST transport refuses one outside 1
// to 3 with a *ValidationError, before any request.
func WithDepth(d int) DepthOption { return DepthOption{depth: d} }

func (o DepthOption) applyGetRelatedEntities(p *getRelatedEntitiesParams) { p.depth = o.depth }

func (o DepthOption) applyExpandGraph(p *expandGraphParams) { p.depth = &o.depth }

// WithRelatedLimit sets the most entities to return, 1 to 200. REST only: the
// bridge transport fails with a *NotSupportedError before any request.
func WithRelatedLimit(n int) GetRelatedEntitiesOption {
	return getRelatedEntitiesFunc(func(p *getRelatedEntitiesParams) { p.limit = n })
}

// AddRelationship creates a typed relationship between two entities.
func (l *LongTermMemory) AddRelationship(ctx context.Context, sourceID, targetID, relType string, opts ...AddRelationshipOption) (*Relationship, error) {
	p := addRelationshipParams{}
	for _, o := range opts {
		o.applyAddRelationship(&p)
	}
	params := map[string]any{
		"source_id":         sourceID,
		"target_id":         targetID,
		"relationship_type": relType,
	}
	if p.confidence != nil {
		if err := checkRelationshipConfidence("AddRelationship", *p.confidence); err != nil {
			return nil, err
		}
		params["confidence"] = *p.confidence
	}
	if len(p.properties) > 0 {
		params["properties"] = p.properties
	}
	if err := p.user.addTo("add_relationship", params); err != nil {
		return nil, err
	}
	var result Relationship
	if err := l.transport.Call(ctx, "add_relationship", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// AddRelationshipOption sets an optional field of AddRelationship:
// WithConfidence, WithProperties, or WithUserID for the user whose memory both
// entities must belong to. Without a user, both must still belong to one user,
// or both be shared.
type AddRelationshipOption interface{ applyAddRelationship(*addRelationshipParams) }

type addRelationshipParams struct {
	confidence *float64
	properties map[string]any
	user       userScope
}

type addRelationshipFunc func(*addRelationshipParams)

func (f addRelationshipFunc) applyAddRelationship(p *addRelationshipParams) { f(p) }

// WithConfidence sets the relationship's confidence, from above 0 to 1.
// Without it, NAMS takes 1. One of 0 or below or above 1, NaN or an infinity
// fails the call with *ValidationError, before any request. REST only: the
// bridge transport fails with a *NotSupportedError before any request.
func WithConfidence(c float64) AddRelationshipOption {
	return addRelationshipFunc(func(p *addRelationshipParams) { p.confidence = &c })
}

// WithProperties sets the relationship's properties, sent as they are.
func WithProperties(props map[string]any) AddRelationshipOption {
	return addRelationshipFunc(func(p *addRelationshipParams) { p.properties = props })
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

// ListEntities reads one page of entities, most recently updated first unless
// WithEntitySort and WithSortOrder say otherwise, optionally filtered by type,
// leaving out those merged into another. NAMS returns at most limit of them (0
// leaves its default of 50; it takes at most 200). Pass the page's NextCursor
// to WithCursor to read the next page, with the same sort, order and filters.
func (l *LongTermMemory) ListEntities(ctx context.Context, entityType string, limit int, opts ...ListEntitiesOption) (*EntityPage, error) {
	p := listEntitiesParams{}
	for _, o := range opts {
		o.applyListEntities(&p)
	}
	params := map[string]any{}
	if entityType != "" {
		params["type"] = entityType
	}
	if limit > 0 {
		params["limit"] = limit
	}
	if err := p.user.addTo("list_entities", params); err != nil {
		return nil, err
	}
	if p.sort != "" {
		params["sort"] = string(p.sort)
	}
	if p.order != "" {
		params["order"] = string(p.order)
	}
	if p.cursor != "" {
		params["cursor"] = p.cursor
	}
	p.created.addTo(params)
	var raw json.RawMessage
	if err := l.transport.Call(ctx, "list_entities", params, &raw); err != nil {
		return nil, err
	}
	page := EntityPage{}
	if err := decodePage(raw, &page.Entities, &page); err != nil {
		return nil, fmt.Errorf("decoding list_entities: %w", err)
	}
	return &page, nil
}

// ListEntitiesOption sets an optional field of ListEntities: WithEntitySort,
// WithSortOrder, WithCursor, WithFrom, WithTo, or WithUserID for only that
// user's entities.
type ListEntitiesOption interface{ applyListEntities(*listEntitiesParams) }

type listEntitiesParams struct {
	user    userScope
	sort    EntitySort
	order   SortOrder
	cursor  string
	created createdWithin
}

type listEntitiesFunc func(*listEntitiesParams)

func (f listEntitiesFunc) applyListEntities(p *listEntitiesParams) { f(p) }

// WithEntitySort orders the entities by sort; NAMS's default is
// EntitySortUpdatedAt. NAMS lists only the entities that have a value for it:
// EntitySortConfidence leaves out the entities added without extraction. REST
// only: the bridge transport fails with a *NotSupportedError before any
// request.
func WithEntitySort(sort EntitySort) ListEntitiesOption {
	return listEntitiesFunc(func(p *listEntitiesParams) { p.sort = sort })
}

// WithSortOrder sets the direction of the sort; NAMS's default is SortDesc.
// REST only: the bridge transport fails with a *NotSupportedError before any
// request.
func WithSortOrder(order SortOrder) ListEntitiesOption {
	return listEntitiesFunc(func(p *listEntitiesParams) { p.order = order })
}

// createdWithin holds the creation-time bounds that WithFrom and WithTo set.
type createdWithin struct{ from, to *time.Time }

// addTo puts the bounds in params as RFC 3339 in UTC, which NAMS reads with
// Cypher datetime().
func (c createdWithin) addTo(params map[string]any) {
	if c.from != nil {
		params["from"] = c.from.UTC().Format(time.RFC3339Nano)
	}
	if c.to != nil {
		params["to"] = c.to.UTC().Format(time.RFC3339Nano)
	}
}

// CreatedOption bounds the creation time of the entities that ListEntities
// or GetEntityGraph reads.
type CreatedOption struct{ bound func(*createdWithin) }

// WithFrom keeps the entities created at or after t. REST only: the bridge
// transport fails with a *NotSupportedError before any request.
func WithFrom(t time.Time) CreatedOption {
	return CreatedOption{bound: func(c *createdWithin) { c.from = &t }}
}

// WithTo keeps the entities created at or before t. REST only: the bridge
// transport fails with a *NotSupportedError before any request.
func WithTo(t time.Time) CreatedOption {
	return CreatedOption{bound: func(c *createdWithin) { c.to = &t }}
}

func (o CreatedOption) applyListEntities(p *listEntitiesParams)     { o.bound(&p.created) }
func (o CreatedOption) applyGetEntityGraph(p *getEntityGraphParams) { o.bound(&p.created) }

// GetEntity fetches one entity (with relationships) by id. With WithUserID,
// an entity outside that user's memory is not found.
func (l *LongTermMemory) GetEntity(ctx context.Context, entityID string, opts ...GetEntityOption) (*BaseEntity, error) {
	p := getEntityParams{}
	for _, o := range opts {
		o.applyGetEntity(&p)
	}
	params := map[string]any{"entity_id": entityID}
	if err := p.user.addTo("get_entity", params); err != nil {
		return nil, err
	}
	var result BaseEntity
	if err := l.transport.Call(ctx, "get_entity", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetEntityOption sets an optional field of GetEntity: WithUserID.
type GetEntityOption interface{ applyGetEntity(*getEntityParams) }

type getEntityParams struct{ user userScope }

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
// With WithUserID, an entity outside that user's memory has none, and only
// that user's conversations are read.
func (l *LongTermMemory) GetEntityHistory(ctx context.Context, entityID string, opts ...GetEntityHistoryOption) (*EntityHistory, error) {
	p := getEntityHistoryParams{}
	for _, o := range opts {
		o.applyGetEntityHistory(&p)
	}
	params := map[string]any{"entity_id": entityID}
	if err := p.user.addTo("get_entity_history", params); err != nil {
		return nil, err
	}
	var result EntityHistory
	if err := l.transport.Call(ctx, "get_entity_history", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// GetEntityHistoryOption sets an optional field of GetEntityHistory:
// WithUserID.
type GetEntityHistoryOption interface{ applyGetEntityHistory(*getEntityHistoryParams) }

type getEntityHistoryParams struct{ user userScope }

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
// returns at most 250 nodes, the most recently updated, or the limit of
// WithGraphLimit (at most 1000); Truncated reports that the graph may have
// more.
func (l *LongTermMemory) GetEntityGraph(ctx context.Context, opts ...GetEntityGraphOption) (*EntityGraph, error) {
	p := getEntityGraphParams{}
	for _, o := range opts {
		o.applyGetEntityGraph(&p)
	}
	params := map[string]any{}
	if p.limit > 0 {
		params["limit"] = p.limit
	}
	if err := p.user.addTo("get_entity_graph", params); err != nil {
		return nil, err
	}
	if p.entityType != "" {
		params["type"] = p.entityType
	}
	p.created.addTo(params)
	var result EntityGraph
	if err := l.transport.Call(ctx, "get_entity_graph", params, &result); err != nil {
		return nil, err
	}
	return &result, nil
}

// CountEntities returns the number of entities, leaving out those merged into
// another; with WithUserID, only that user's. REST only: the bridge transport
// fails with a *NotSupportedError before any request.
func (l *LongTermMemory) CountEntities(ctx context.Context, opts ...CountEntitiesOption) (int, error) {
	p := countEntitiesParams{}
	for _, o := range opts {
		o.applyCountEntities(&p)
	}
	params := map[string]any{}
	if err := p.user.addTo("count_entities", params); err != nil {
		return 0, err
	}
	var result struct {
		Count int `json:"count"`
	}
	if err := l.transport.Call(ctx, "count_entities", params, &result); err != nil {
		return 0, err
	}
	return result.Count, nil
}

// CountEntitiesOption sets an optional field of CountEntities: WithUserID.
type CountEntitiesOption interface{ applyCountEntities(*countEntitiesParams) }

type countEntitiesParams struct{ user userScope }

// GetEntityGraphOption sets an optional field of GetEntityGraph:
// WithGraphLimit, WithEntityType, WithFrom, WithTo, or WithUserID for only
// that user's entities and the relationships among them.
type GetEntityGraphOption interface{ applyGetEntityGraph(*getEntityGraphParams) }

type getEntityGraphParams struct {
	limit      int
	user       userScope
	entityType string
	created    createdWithin
}

type getEntityGraphFunc func(*getEntityGraphParams)

func (f getEntityGraphFunc) applyGetEntityGraph(p *getEntityGraphParams) { f(p) }

// WithGraphLimit sets the maximum number of nodes, 1 to 1000. REST only: the
// bridge transport fails with a *NotSupportedError before any request.
func WithGraphLimit(n int) GetEntityGraphOption {
	return getEntityGraphFunc(func(p *getEntityGraphParams) { p.limit = n })
}
