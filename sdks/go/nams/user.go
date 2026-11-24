package nams

import (
	"fmt"
	"strings"
)

// UserOption scopes a call to one user's memory, by exact match. Each method
// whose NAMS operation takes a user accepts it. A read with a user returns
// only that user's memory, so shared entities are left out; a read without
// one returns every user's memory and the shared one. A create with a user
// puts the entity in that user's memory, and without one shares it.
//
// A user is REST only: on the bridge transport the call fails with
// *NotSupportedError, before any request.
type UserOption struct{ userID string }

// WithUserID scopes a call to the memory of userID. A blank userID, empty or
// whitespace only, fails the call with *ValidationError, before any request:
// NAMS reads an empty user as none.
func WithUserID(userID string) UserOption { return UserOption{userID: userID} }

// userScope is the user that a UserOption gave a call.
type userScope struct {
	id  string
	set bool
}

func (o UserOption) scope() userScope { return userScope{id: o.userID, set: true} }

// addTo puts the user in params as user_id, and refuses a blank one.
func (u userScope) addTo(method string, params map[string]any) error {
	if !u.set {
		return nil
	}
	if strings.TrimSpace(u.id) == "" {
		return &ValidationError{MemoryError{Message: fmt.Sprintf("method %q: the user ID must not be blank", method)}}
	}
	params["user_id"] = u.id
	return nil
}

func (o UserOption) applyAddEntity(p *addEntityParams)                 { p.user = o.scope() }
func (o UserOption) applySearchEntities(p *searchEntitiesParams)       { p.user = o.scope() }
func (o UserOption) applyGetEntityByName(p *getEntityByNameParams)     { p.user = o.scope() }
func (o UserOption) applyAddRelationship(p *addRelationshipParams)     { p.user = o.scope() }
func (o UserOption) applyListEntities(p *listEntitiesParams)           { p.user = o.scope() }
func (o UserOption) applyGetEntity(p *getEntityParams)                 { p.user = o.scope() }
func (o UserOption) applyGetEntityHistory(p *getEntityHistoryParams)   { p.user = o.scope() }
func (o UserOption) applyGetEntityGraph(p *getEntityGraphParams)       { p.user = o.scope() }
func (o UserOption) applyCountEntities(p *countEntitiesParams)         { p.user = o.scope() }
func (o UserOption) applySearchMessages(p *searchMessagesParams)       { p.user = o.scope() }
func (o UserOption) applyListConversations(p *listConversationsParams) { p.user = o.scope() }
func (o UserOption) applyGetSimilarTraces(p *getSimilarTracesParams)   { p.user = o.scope() }
func (o UserOption) applyListTraces(p *listTracesParams)               { p.user = o.scope() }
func (o UserOption) applySearchSteps(p *searchStepsParams)             { p.user = o.scope() }

func (o UserOption) applyGetRelatedEntities(p *getRelatedEntitiesParams) { p.user = o.scope() }
func (o UserOption) applyExpandGraph(p *expandGraphParams)               { p.user = o.scope() }
