package nams

import (
	"bytes"
	"encoding/json"
	"maps"
	"net/http"
	"slices"
	"strconv"
	"strings"
	"time"
)

// The REST route of each bridge method: how its params become the NAMS
// request, and how the NAMS reply becomes the value the SDK type decodes.
//
// Field names are written as the pinned spec spells them, and NAMS mixes
// camelCase and snake_case (next_cursor, refresh_token). Values are copied as
// they are, so user data (metadata, Cypher params and rows, tool-call
// arguments) keeps its keys.

// fieldMap pairs an SDK name with a NAMS name. A request sends each SDK param
// under its NAMS name, and a result reads each NAMS field into its SDK name,
// the json name of the SDK type. A nest value maps an object, or each object
// of a list, by its own fieldMap. A jsonText value sends a param as its JSON
// text.
type fieldMap map[string]any

type nest struct {
	name   string
	fields fieldMap
}

// jsonText names a NAMS field that holds JSON as a string. A string param is
// sent as it is, and any other value as its JSON text.
type jsonText string

// entry returns the NAMS name of an SDK field, and the fieldMap of its
// objects when it nests.
func (fm fieldMap) entry(sdk string) (string, fieldMap) {
	switch to := fm[sdk].(type) {
	case nest:
		return to.name, to.fields
	case jsonText:
		return string(to), nil
	}
	// A fieldMap holds only names, nests and jsonText names.
	name, _ := fm[sdk].(string)
	return name, nil
}

// encodedJSON marshals as the JSON text of its value, as a JSON string.
type encodedJSON struct{ value any }

func (e encodedJSON) MarshalJSON() ([]byte, error) {
	var text bytes.Buffer
	enc := json.NewEncoder(&text)
	enc.SetEscapeHTML(false)
	if err := enc.Encode(e.value); err != nil {
		return nil, err
	}
	return json.Marshal(string(bytes.TrimSuffix(text.Bytes(), []byte("\n"))))
}

func eachObject(value any, mapOne func(map[string]any) map[string]any) any {
	switch v := value.(type) {
	case map[string]any:
		return mapOne(v)
	case []any:
		out := make([]any, len(v))
		for i, item := range v {
			if m, ok := item.(map[string]any); ok {
				out[i] = mapOne(m)
			} else {
				out[i] = item
			}
		}
		return out
	default:
		return value
	}
}

// send returns the NAMS fields for params; an absent or nil param is left out.
func send(params map[string]any, fields fieldMap) map[string]any {
	out := map[string]any{}
	for sdk := range fields {
		v, ok := params[sdk]
		if !ok || v == nil {
			continue
		}
		name, nested := fields.entry(sdk)
		if nested != nil {
			v = eachObject(v, func(m map[string]any) map[string]any { return send(m, nested) })
		}
		if _, ok := fields[sdk].(jsonText); ok {
			if _, isString := v.(string); !isString {
				v = encodedJSON{v}
			}
		}
		out[name] = v
	}
	return out
}

// read returns the SDK fields of a NAMS object; a field NAMS left out is left
// out.
func read(raw map[string]any, fields fieldMap) map[string]any {
	out := map[string]any{}
	for sdk := range fields {
		name, nested := fields.entry(sdk)
		v, ok := raw[name]
		if !ok {
			continue
		}
		if nested != nil {
			v = eachObject(v, func(m map[string]any) map[string]any { return read(m, nested) })
		}
		out[sdk] = v
	}
	return out
}

// object reads a NAMS object by fields.
func object(fields fieldMap) func(any, map[string]any) any {
	return func(raw any, _ map[string]any) any {
		if m, ok := raw.(map[string]any); ok {
			return read(m, fields)
		}
		return raw
	}
}

// listOf reads the list under key of a NAMS envelope, each item by fields.
// objectOf reads the object under key of a NAMS envelope by fields.
func objectOf(key string, fields fieldMap) func(any, map[string]any) any {
	return func(raw any, _ map[string]any) any {
		// A reply that is not an object, or has no object under key, reads as
		// an empty object.
		m, _ := raw.(map[string]any)
		item, _ := m[key].(map[string]any)
		return read(item, fields)
	}
}

func listOf(key string, fields fieldMap) func(any, map[string]any) any {
	return func(raw any, _ map[string]any) any {
		// A reply that is not an object, or has no list under key, reads as
		// an empty list.
		m, _ := raw.(map[string]any)
		items, _ := m[key].([]any)
		return eachObject(items, func(item map[string]any) map[string]any { return read(item, fields) })
	}
}

// merge returns a fieldMap with the entries of all maps.
func merge(fieldMaps ...fieldMap) fieldMap {
	out := fieldMap{}
	for _, fm := range fieldMaps {
		maps.Copy(out, fm)
	}
	return out
}

type restRoute struct {
	method string
	// path below /v1, with the placeholders the spec names.
	path string
	// pathParams names the SDK param that fills each placeholder.
	pathParams fieldMap
	query      fieldMap
	// body is nil for a route that sends no body.
	body fieldMap
	// result builds the value the SDK type decodes; nil keeps the NAMS body
	// as it is.
	result func(raw any, params map[string]any) any
	// minTimeout is the shortest timeout of the request; a longer client
	// timeout wins.
	minTimeout time.Duration
	// binary marks a reply that is a file: the call decodes its bytes into a
	// *[]byte.
	binary bool
	// accountLevel marks a route that names no workspace, so its request
	// carries no X-Workspace-Id.
	accountLevel bool
	// unscoped is the route of a call that sends none of the path params.
	unscoped *restRoute
	// unscopedParams are the params that only the unscoped route takes: a
	// call that sends one takes that route.
	unscopedParams []string
	// followedBy names the method and params of the request that follows
	// this one, from the call's params and this request's result; ok is
	// false for none. The call returns the result of the last request, and
	// fails with the error of the first that fails.
	followedBy func(params, result map[string]any) (method string, next map[string]any, ok bool)
	// notFoundIsNil answers a 404 with no result: NAMS's not found is the
	// method's nil.
	notFoundIsNil bool
	// required names the params that NAMS requires and the SDK method takes
	// as optional: a call without one, or with it empty, is refused before
	// any request.
	required []string
	// invalid names what NAMS requires of params beyond required, or returns
	// "" when they have it; a call that it names is refused before any
	// request.
	invalid func(params map[string]any) string
}

// missingParam returns the first required param that params leave absent or
// empty, and false when there is none.
func (r *restRoute) missingParam(params map[string]any) (string, bool) {
	for _, param := range r.required {
		if v, ok := params[param]; !ok || v == nil || v == "" {
			return param, true
		}
	}
	return "", false
}

// scoped returns the route that serves params: the unscoped route when they
// fill no path param.
func (r *restRoute) scoped(params map[string]any) *restRoute {
	if r.unscoped == nil {
		return r
	}
	for _, param := range r.unscopedParams {
		if v, ok := params[param]; ok && v != nil && v != "" {
			return r.unscoped
		}
	}
	for param := range r.pathParams {
		if v, ok := params[param]; ok && v != nil && v != "" {
			return r
		}
	}
	return r.unscoped
}

var (
	noopRoute        = &restRoute{}
	unsupportedRoute = &restRoute{method: "UNSUPPORTED"}
)

// Results.
var (
	messageFields = fieldMap{
		"id":              "id",
		"conversation_id": "conversationId",
		"role":            "role",
		"content":         "content",
		"metadata":        "metadata",
		"timestamp":       "createdAt",
	}
	conversationFields = fieldMap{
		"id":           "id",
		"user_id":      "userId",
		"workspace_id": "workspaceId",
		"title":        "title",
		"metadata":     "metadata",
		"created_at":   "createdAt",
		"updated_at":   "updatedAt",
	}
	sessionFields = fieldMap{
		"session_id":    "id",
		"message_count": "messageCount",
		"created_at":    "createdAt",
		"updated_at":    "updatedAt",
	}
	// NAMS sends no window; it names the source messages instead.
	observationFields = fieldMap{
		"id":              "id",
		"conversation_id": "conversationId",
		"content":         "content",
		"source_msg_ids":  "sourceMsgIds",
		"created_at":      "createdAt",
	}
	reflectionFields = fieldMap{
		"id":               "id",
		"conversation_id":  "conversationId",
		"content":          "content",
		"source_obs_ids":   "sourceObsIds",
		"superseded_by_id": "supersededById",
		"created_at":       "createdAt",
	}
	messageExtractionFields = fieldMap{
		"id":          "id",
		"role":        "role",
		"status":      "status",
		"last_run_at": "lastRunAt",
		"attempts":    "attempts",
		"error":       "error",
	}
	purgeCountsFields = fieldMap{
		"entities":      "entities",
		"relationships": "relationships",
		"aliases":       "aliases",
	}
	relationshipRefFields = fieldMap{
		"id":          "id",
		"type":        "relationshipType",
		"direction":   "direction",
		"target_id":   "targetId",
		"target_name": "targetName",
	}
	entityFields = fieldMap{
		"id":            "id",
		"name":          "name",
		"type":          "type",
		"description":   "description",
		"confidence":    "confidence",
		"source_stage":  "sourceStage",
		"user_id":       "userId",
		"created_at":    "createdAt",
		"updated_at":    "updatedAt",
		"relationships": nest{"relationships", relationshipRefFields},
	}
	relatedEntityFields = fieldMap{
		"id":           "id",
		"name":         "name",
		"type":         "type",
		"description":  "description",
		"confidence":   "confidence",
		"source_stage": "sourceStage",
		"user_id":      "userId",
		"created_at":   "createdAt",
		"updated_at":   "updatedAt",
		"hops":         "hops",
	}
	userMemoryCountsFields = fieldMap{
		"conversations":    "conversations",
		"messages":         "messages",
		"entities":         "entities",
		"relationships":    "relationships",
		"aliases":          "aliases",
		"observations":     "observations",
		"reflections":      "reflections",
		"reasoning_traces": "reasoningTraces",
		"agent_steps":      "agentSteps",
		"tool_calls":       "toolCalls",
	}
	mentionFields = fieldMap{
		"conversation_id": "conversationId",
		"message_id":      "messageId",
		"content":         "content",
		"timestamp":       "createdAt",
	}
	relationshipFields = fieldMap{
		"id":                "id",
		"source_id":         "sourceId",
		"target_id":         "targetId",
		"relationship_type": "relationshipType",
		"predicate":         "predicate",
		"confidence":        "confidence",
		"created":           "created",
	}
	graphEdgeFields = fieldMap{"id": "id", "source": "sourceId", "target": "targetId", "type": "type"}
	newEntityFields = fieldMap{
		"name":        "name",
		"type":        "type",
		"description": "description",
		"properties":  "properties",
		"user_id":     "userId",
	}
	newRelationshipFields = fieldMap{
		"source_id":         "sourceId",
		"target_id":         "targetId",
		"relationship_type": "relationshipType",
		"confidence":        "confidence",
		"properties":        "properties",
		"user_id":           "userId",
	}
	expandedEdgeFields = fieldMap{
		"id":                   "id",
		"source_id":            "sourceId",
		"target_id":            "targetId",
		"type":                 "type",
		"legacy_type":          "legacyType",
		"confidence":           "confidence",
		"method":               "method",
		"predicate":            "predicate",
		"source_message_count": "sourceMessageCount",
	}
	stepFields = fieldMap{
		"id":              "id",
		"conversation_id": "conversationId",
		"reasoning":       "reasoning",
		"action_taken":    "actionTaken",
		"result":          "result",
		"created_at":      "createdAt",
	}
	// conversationStepFields reads a step with the trace NAMS recorded it
	// under, and its place there, when it has one.
	conversationStepFields = merge(stepFields, fieldMap{"trace_id": "traceId", "step_number": "stepNumber"})
	toolCallFields         = fieldMap{
		"id":          "id",
		"tool_name":   "toolName",
		"input":       "input",
		"output":      "output",
		"status":      "status",
		"duration_ms": "durationMs",
		"error":       "error",
		"created_at":  "createdAt",
	}
	toolStatsFields = fieldMap{
		"name":             "name",
		"total_calls":      "totalCalls",
		"successful_calls": "successfulCalls",
		"failed_calls":     "failedCalls",
		"success_rate":     "successRate",
		"avg_duration_ms":  "avgDurationMs",
		"last_used_at":     "lastUsedAt",
	}
	apiKeyFields = fieldMap{
		"id":           "id",
		"label":        "label",
		"category":     "category",
		"scopes":       "scopes",
		"workspace_id": "workspaceId",
		"created_at":   "createdAt",
		"expires_at":   "expiresAt",
		"revoked_at":   "revokedAt",
		"key":          "key",
	}
	namedEntityFields = fieldMap{"id": "id", "name": "name", "type": "type"}
	// traceFields reads a trace as the bridge names its fields: NAMS's
	// conversation is the bridge's session.
	traceFields = fieldMap{
		"id":           "id",
		"session_id":   "conversationId",
		"user_id":      "userId",
		"task":         "task",
		"outcome":      "outcome",
		"success":      "success",
		"error_kind":   "errorKind",
		"metrics":      "metrics",
		"metadata":     "metadata",
		"score":        "score",
		"started_at":   "startedAt",
		"completed_at": "completedAt",
		"updated_at":   "updatedAt",
	}
	// traceStepFields reads a trace's step as the bridge names its fields.
	traceStepFields = fieldMap{
		"id":          "id",
		"trace_id":    "traceId",
		"session_id":  "conversationId",
		"step_number": "stepNumber",
		"thought":     "reasoning",
		"action":      "actionTaken",
		"observation": "result",
		"metadata":    "metadata",
		"created_at":  "createdAt",
		"tool_calls":  nest{"toolCalls", toolCallFields},
	}
	traceWithStepsFields = merge(traceFields, fieldMap{"steps": nest{"steps", traceStepFields}})
	// stepMatchFields reads what a step search adds to the step it found: its
	// score, and its trace's task and outcome.
	stepMatchFields = fieldMap{"score": "score", "task": "task", "outcome": "outcome", "success": "success"}
)

// Ontologies: NAMS names these fields in snake_case, as the SDK types do. A
// request sends an OntologyDocument and a MigrationSpec by their json tags.
var (
	ontologyPropertyFields = fieldMap{
		"name": "name", "type": "type", "required": "required", "unique": "unique",
		"enum": "enum", "pii": "pii", "default": "default",
	}
	ontologyEntityTypeFields = fieldMap{
		"label":         "label",
		"pole_type":     "pole_type",
		"subtype":       "subtype",
		"description":   "description",
		"color":         "color",
		"icon":          "icon",
		"pii_sensitive": "pii_sensitive",
		"properties":    nest{"properties", ontologyPropertyFields},
	}
	ontologyRelationshipFields = fieldMap{
		"type":        "type",
		"source":      "source",
		"target":      "target",
		"description": "description",
		"cardinality": "cardinality",
		"properties":  nest{"properties", ontologyPropertyFields},
	}
	ontologyDocumentFields = fieldMap{
		"domain": nest{"domain", fieldMap{
			"id": "id", "name": "name", "description": "description", "tagline": "tagline", "emoji": "emoji",
		}},
		"entity_types":       nest{"entity_types", ontologyEntityTypeFields},
		"relationships":      nest{"relationships", ontologyRelationshipFields},
		"extraction_aliases": "extraction_aliases",
	}
	ontologyVersionFields = fieldMap{
		"id":              "id",
		"ontology_id":     "ontology_id",
		"revision":        "revision",
		"message":         "message",
		"schema_hash":     "schema_hash",
		"validation_mode": "validation_mode",
		"created_by":      "created_by",
		"created_at":      "created_at",
	}
	ontologyRevisionBody = fieldMap{"ontology": "ontology", "validation_mode": "validation_mode", "message": "message"}
	fromToFields         = fieldMap{"from": "from", "to": "to"}
	migrationSpecFields  = fieldMap{
		"from_version_id": "from_version_id",
		"to_version_id":   "to_version_id",
		"type_mappings":   nest{"type_mappings", merge(fromToFields, fieldMap{"match_by": "match_by", "to_pole": "to_pole"})},
		"batch_size":      "batch_size",
		"dry_run":         "dry_run",
		"dedup_by_name":   "dedup_by_name",
	}
	pendingTypeFields = fieldMap{
		"id":                   "id",
		"label":                "label",
		"status":               "status",
		"count":                "count",
		"version_id":           "version_id",
		"first_seen_entity_id": "first_seen_entity_id",
		"first_seen_at":        "first_seen_at",
	}
	migrationJobFields = fieldMap{
		"id":            "id",
		"ontology_id":   "ontology_id",
		"workspace_id":  "workspace_id",
		"spec":          nest{"spec", migrationSpecFields},
		"status":        "status",
		"total":         "total",
		"processed":     "processed",
		"errored":       "errored",
		"error_message": "error_message",
		"created_by":    "created_by",
		"created_at":    "created_at",
		"updated_at":    "updated_at",
		"started_at":    "started_at",
		"completed_at":  "completed_at",
	}
)

// ontologyVersion reads a version, with the document that NAMS sends as JSON
// text in schema_json.
func ontologyVersion(raw any, _ map[string]any) any {
	m, ok := raw.(map[string]any)
	if !ok {
		return raw
	}
	version := read(m, ontologyVersionFields)
	// A schema_json that is not a JSON object leaves the version without a
	// document.
	text, _ := m["schema_json"].(string)
	var document map[string]any
	if json.Unmarshal([]byte(text), &document) == nil && document != nil {
		version["document"] = read(document, ontologyDocumentFields)
	}
	return version
}

// ontologyVersionWithDocument reads a version, with the document that NAMS
// sends parsed beside it.
func ontologyVersionWithDocument(raw any, p map[string]any) any {
	// A reply that is not an object has no version and no document.
	m, _ := raw.(map[string]any)
	version, _ := ontologyVersion(m["version"], p).(map[string]any)
	if version == nil {
		version = map[string]any{}
	}
	if document, ok := m["ontology"].(map[string]any); ok {
		version["document"] = read(document, ontologyDocumentFields)
	}
	return version
}

func ontologyDetail(raw any, p map[string]any) any {
	// A reply that is not an object has no record and no versions.
	m, _ := raw.(map[string]any)
	record, _ := m["record"].(map[string]any)
	items, _ := m["versions"].([]any)
	versions := make([]any, 0, len(items))
	for _, item := range items {
		versions = append(versions, ontologyVersion(item, p))
	}
	return map[string]any{
		"record": read(record, fieldMap{
			"id": "id", "name": "name", "description": "description", "workspace_id": "workspace_id",
			"is_system": "is_system", "source_sha": "source_sha", "created_by": "created_by",
			"created_at": "created_at", "deleted_at": "deleted_at",
		}),
		"versions": versions,
	}
}

// activeOntology reads the active document and the binding of its version.
func activeOntology(raw any, _ map[string]any) any {
	// A reply that is not an object has no document and no version.
	m, _ := raw.(map[string]any)
	document, _ := m["ontology"].(map[string]any)
	version, _ := m["version"].(map[string]any)
	active := read(version, fieldMap{
		"version_id":      "id",
		"ontology_id":     "ontology_id",
		"revision":        "revision",
		"validation_mode": "validation_mode",
		"schema_hash":     "schema_hash",
	})
	if document != nil {
		active["document"] = read(document, ontologyDocumentFields)
	}
	return active
}

// apiKey reads a NAMS API key, whose scopes NAMS sends as one comma-separated
// string.
func apiKey(raw any, _ map[string]any) any {
	m, ok := raw.(map[string]any)
	if !ok {
		return raw
	}
	key := read(m, apiKeyFields)
	if scopes, ok := key["scopes"].(string); ok {
		list := []any{}
		for _, scope := range strings.Split(scopes, ",") {
			if scope = strings.TrimSpace(scope); scope != "" {
				list = append(list, scope)
			}
		}
		key["scopes"] = list
	}
	return key
}

// apiKeyList reads the keys of a NAMS key list.
func apiKeyList(raw any, params map[string]any) any {
	m, _ := raw.(map[string]any)
	items, _ := m["keys"].([]any)
	keys := make([]any, 0, len(items))
	for _, item := range items {
		keys = append(keys, apiKey(item, params))
	}
	return keys
}

// stepMatches reads each step of a step search with what the search adds
// beside it.
func stepMatches(raw any, _ map[string]any) any {
	m, _ := raw.(map[string]any)
	items, _ := m["steps"].([]any)
	return eachObject(items, func(item map[string]any) map[string]any {
		match := read(item, stepMatchFields)
		match["step"] = read(item, traceStepFields)
		return match
	})
}

// filled reports whether NAMS may have cut a list off: it returns at most
// limit items, or namsDefault when no limit is sent, so a full list may have
// more.
func filled(items []any, p map[string]any, namsDefault int) bool {
	limit, ok := p["limit"].(int)
	if !ok {
		limit = namsDefault
	}
	return len(items) >= limit
}

// conversationMessages reads a page of messages into a conversation. The
// service lists newest first; the bridge contract is insertion order.
func conversationMessages(raw any, p map[string]any) any {
	// listOf always returns a list.
	messages, _ := listOf("messages", messageFields)(raw, p).([]any)
	slices.Reverse(messages)
	return map[string]any{
		"id":         p["session_id"],
		"session_id": p["session_id"],
		"messages":   messages,
		"truncated":  filled(messages, p, 50),
	}
}

func conversationPage(raw any, p map[string]any) any {
	// A reply that is not an object has no cursor.
	m, _ := raw.(map[string]any)
	return map[string]any{
		"conversations": listOf("conversations", conversationFields)(raw, p),
		"next_cursor":   m["next_cursor"],
	}
}

func entityPage(raw any, p map[string]any) any {
	// A reply that is not an object has no cursor.
	m, _ := raw.(map[string]any)
	return map[string]any{
		"entities":    listOf("entities", entityFields)(raw, p),
		"next_cursor": m["next_cursor"],
	}
}

var (
	reviewPairFields = fieldMap{
		"pair_id":         "pairId",
		"source_id":       "sourceId",
		"source_name":     "sourceName",
		"source_type":     "sourceType",
		"target_id":       "targetId",
		"target_name":     "targetName",
		"target_type":     "targetType",
		"confidence":      "confidence",
		"method":          "method",
		"evidence":        "evidence",
		"created_at":      "createdAt",
		"status":          "status",
		"reviewed_at":     "reviewedAt",
		"reviewed_by":     "reviewedBy",
		"merged_into":     "mergedInto",
		"related_pairs":   "relatedPairs",
		"merge_rel_count": "mergeRelCount",
	}
	reviewStatsFields = fieldMap{
		"counts": nest{"counts", fieldMap{
			"pending":               "pending",
			"confirmed":             "confirmed",
			"rejected":              "rejected",
			"skipped":               "skipped",
			"pending_type_conflict": "pendingTypeConflict",
			"pending_similarity":    "pendingSimilarity",
		}},
		"top_type_conflicts":      nest{"topTypeConflicts", fieldMap{"source_type": "sourceType", "target_type": "targetType", "count": "count"}},
		"confidence_distribution": nest{"confidenceDistribution", fieldMap{"threshold": "threshold", "at_or_above": "atOrAbove"}},
	}
)

func reviewPage(raw any, p map[string]any) any {
	// listOf always returns a list.
	pairs, _ := listOf("pairs", reviewPairFields)(raw, p).([]any)
	return map[string]any{"pairs": pairs, "truncated": filled(pairs, p, 50)}
}

// bestMatch reads the first of NAMS's matches, which come best first, or nil
// when there is none.
func bestMatch(raw any, p map[string]any) any {
	// listOf always returns a list.
	matches, _ := listOf("entities", entityFields)(raw, p).([]any)
	if len(matches) == 0 {
		return nil
	}
	return matches[0]
}

// expandedGraph reads a node's neighbourhood, and whether NAMS returned
// fewer new neighbours than it found.
func expandedGraph(raw any, p map[string]any) any {
	// A reply without the truncation, or a count that is not a number, reads
	// as no neighbours.
	m, _ := raw.(map[string]any)
	truncation, _ := m["truncated"].(map[string]any)
	counts := read(truncation, fieldMap{"shown": "shown", "total": "total"})
	shown, _ := counts["shown"].(float64)
	total, _ := counts["total"].(float64)
	return map[string]any{
		"nodes":     listOf("nodes", fieldMap{"id": "id", "labels": "labels", "properties": "properties"})(raw, p),
		"edges":     listOf("edges", expandedEdgeFields)(raw, p),
		"truncated": total > shown,
		"total":     total,
		"shown":     shown,
	}
}

// messagesAtOrAboveThreshold reads the search results and keeps those scored
// at or above the threshold param. NAMS takes no threshold, and a result
// without a score, such as a text match, is kept.
func messagesAtOrAboveThreshold(raw any, p map[string]any) any {
	// A reply that is not an object has no messages, and an item that is not
	// an object has no score.
	m, _ := raw.(map[string]any)
	items, _ := m["messages"].([]any)
	if threshold, ok := p["threshold"].(float64); ok {
		items = slices.DeleteFunc(items, func(item any) bool {
			msg, _ := item.(map[string]any)
			score, scored := msg["score"].(float64)
			return scored && score < threshold
		})
	}
	return listOf("messages", messageFields)(map[string]any{"messages": items}, p)
}

var restRoutes = map[string]*restRoute{
	"setup":    noopRoute,
	"teardown": noopRoute,
	// NAMS starts delete batches for 30 s and answers within its 55 s deadline.
	"clear_all_data": {method: http.MethodDelete, path: "/memory/all",
		result: object(fieldMap{"status": "status"}), minTimeout: time.Minute},
	"delete_user_memory": {method: http.MethodDelete, path: "/memory",
		query: fieldMap{"user_id": "userId"},
		result: object(fieldMap{
			"user_id": "userId",
			"status":  "status",
			"deleted": nest{"deleted", userMemoryCountsFields},
		}),
		minTimeout: time.Minute},

	// Short-term: the bridge's session id is the conversation id.
	"add_message": {method: http.MethodPost, path: "/conversations/{id}/messages",
		pathParams: fieldMap{"session_id": "id"},
		body:       fieldMap{"role": "role", "content": "content", "metadata": "metadata"},
		result:     object(messageFields)},
	"get_conversation": {method: http.MethodGet, path: "/conversations/{id}/messages",
		pathParams: fieldMap{"session_id": "id"},
		query:      fieldMap{"limit": "limit"},
		result:     conversationMessages},
	"list_sessions": {method: http.MethodGet, path: "/conversations",
		query:  fieldMap{"limit": "limit"},
		result: listOf("conversations", sessionFields)},
	"search_messages": {method: http.MethodPost, path: "/conversations/{id}/search",
		pathParams:     fieldMap{"session_id": "id"},
		body:           fieldMap{"query": "query", "limit": "limit"},
		result:         messagesAtOrAboveThreshold,
		unscopedParams: []string{"user_id"},
		unscoped: &restRoute{method: http.MethodPost, path: "/messages/search",
			body: fieldMap{
				"query": "query", "limit": "limit",
				"session_id": "conversationId", "user_id": "userId",
			},
			result: messagesAtOrAboveThreshold}},
	"clear_session": {method: http.MethodDelete, path: "/conversations/{id}",
		pathParams: fieldMap{"session_id": "id"}},
	"delete_message": unsupportedRoute,

	// Long-term
	"add_entity": {method: http.MethodPost, path: "/entities",
		body: newEntityFields,
		// A merged answer is id, resolution, merged_into and confidence.
		result: object(merge(entityFields, fieldMap{"resolution": "resolution", "merged_into": "merged_into"}))},
	"bulk_add_entities": {method: http.MethodPost, path: "/entities/bulk",
		body: fieldMap{"entities": nest{"entities", newEntityFields}},
		result: object(fieldMap{
			"created":        "created",
			"merged":         "merged",
			"review_pending": "review_pending",
			"failed":         "failed",
			"results": nest{"results", fieldMap{
				"index":        "index",
				"name":         "name",
				"type":         "type",
				"id":           "id",
				"resolution":   "resolution",
				"merged_into":  "merged_into",
				"duplicate_of": "duplicate_of",
				"user_id":      "userId",
				"error":        "error",
			}},
		})},
	"search_entities": {method: http.MethodPost, path: "/entities/search",
		body:   fieldMap{"query": "query", "type": "type", "limit": "limit", "user_id": "userId"},
		result: listOf("entities", entityFields)},
	"get_entity_by_name": {method: http.MethodGet, path: "/entities/by-name",
		query:  fieldMap{"name": "name", "type": "type", "user_id": "userId"},
		result: bestMatch},
	"add_relationship": {method: http.MethodPost, path: "/relationships",
		body: fieldMap{
			"source_id":         "sourceId",
			"target_id":         "targetId",
			"relationship_type": "relationshipType",
			"confidence":        "confidence",
			"properties":        "properties",
			"user_id":           "userId",
		},
		result: object(relationshipFields)},
	"bulk_add_relationships": {method: http.MethodPost, path: "/relationships/bulk",
		body: fieldMap{"relationships": nest{"relationships", newRelationshipFields}},
		result: object(fieldMap{
			"created":    "created",
			"reasserted": "reasserted",
			"failed":     "failed",
			"results":    nest{"results", merge(relationshipFields, fieldMap{"index": "index", "error": "error"})},
		})},
	"count_entities": {method: http.MethodGet, path: "/entities/count",
		query:  fieldMap{"user_id": "userId"},
		result: object(fieldMap{"count": "count"})},
	"expand_graph": {method: http.MethodPost, path: "/graph/expand",
		body:    fieldMap{"node_id": "nodeId", "loaded_ids": "loadedIds", "depth": "depth", "user_id": "userId"},
		result:  expandedGraph,
		invalid: servedDepth},
	"add_preference":     unsupportedRoute,
	"add_fact":           unsupportedRoute,
	"search_preferences": unsupportedRoute,
	"get_related_entities": {method: http.MethodGet, path: "/entities/{id}/related",
		pathParams: fieldMap{"entity_id": "id"},
		query:      fieldMap{"depth": "depth", "relationship_type": "relationshipType", "limit": "limit", "user_id": "userId"},
		result:     object(fieldMap{"entities": nest{"entities", relatedEntityFields}, "truncated": "truncated"}),
		invalid:    servedDepth},

	// Reasoning
	"start_trace": {method: http.MethodPost, path: "/reasoning/traces",
		body: fieldMap{
			"session_id":              "conversationId",
			"task":                    "task",
			"metadata":                "metadata",
			"triggered_by_message_id": "triggeredByMessageId",
		},
		result: object(traceFields)},
	"add_step": {method: http.MethodPost, path: "/reasoning/steps",
		body: fieldMap{
			"trace_id":    "traceId",
			"thought":     "reasoning",
			"action":      "actionTaken",
			"observation": "result",
		},
		required: []string{"thought", "action"},
		result:   object(traceStepFields)},
	"record_tool_call": {method: http.MethodPost, path: "/reasoning/tool-calls",
		body: fieldMap{
			"step_id":            "stepId",
			"tool_name":          "toolName",
			"arguments":          jsonText("input"),
			"result":             jsonText("output"),
			"status":             "status",
			"duration_ms":        "durationMs",
			"error":              "error",
			"message_id":         "messageId",
			"touched_entity_ids": "touchedEntityIds",
		},
		result: object(toolCallFields)},
	"complete_trace": {method: http.MethodPost, path: "/reasoning/traces/{traceId}/complete",
		pathParams: fieldMap{"trace_id": "traceId"},
		body: fieldMap{
			"outcome":            "outcome",
			"success":            "success",
			"error_kind":         "errorKind",
			"metrics":            "metrics",
			"related_entity_ids": "relatedEntityIds",
		},
		result: object(traceFields)},
	"get_trace_with_steps": {method: http.MethodGet, path: "/reasoning/traces/{traceId}",
		pathParams:    fieldMap{"trace_id": "traceId"},
		result:        object(traceWithStepsFields),
		notFoundIsNil: true},
	"list_traces": {method: http.MethodGet, path: "/reasoning/traces",
		query:  fieldMap{"session_id": "conversationId", "limit": "limit", "offset": "offset", "user_id": "userId"},
		result: object(fieldMap{"traces": nest{"traces", traceWithStepsFields}, "has_more": "hasMore"})},
	"get_tool_stats": {method: http.MethodGet, path: "/reasoning/tools/stats",
		query:  fieldMap{"tool_name": "toolName"},
		result: listOf("tools", toolStatsFields)},
	"get_similar_traces": {method: http.MethodPost, path: "/reasoning/traces/similar",
		body: fieldMap{
			"task":         "query",
			"limit":        "limit",
			"success_only": "successOnly",
			"min_score":    "minScore",
			"session_id":   "conversationId",
			"user_id":      "userId",
		},
		result: listOf("traces", traceWithStepsFields)},
	"search_steps": {method: http.MethodPost, path: "/reasoning/steps/search",
		body:   fieldMap{"query": "query", "limit": "limit", "success_only": "successOnly", "min_score": "minScore", "user_id": "userId"},
		result: stepMatches},
	"link_trace_to_message": {method: http.MethodPut, path: "/reasoning/traces/{traceId}/message",
		pathParams: fieldMap{"trace_id": "traceId"},
		body:       fieldMap{"message_id": "messageId"}},

	// ---- Hosted-native routes -------------------------------------------
	"create_conversation": {method: http.MethodPost, path: "/conversations",
		body:   fieldMap{"user_id": "userId", "metadata": "metadata"},
		result: object(conversationFields)},
	"list_conversations": {method: http.MethodGet, path: "/conversations",
		query:  fieldMap{"limit": "limit", "cursor": "cursor", "user_id": "userId"},
		result: conversationPage},
	"get_conversation_metadata": {method: http.MethodGet, path: "/conversations/{id}",
		pathParams: fieldMap{"conversation_id": "id"},
		result:     object(conversationFields)},
	"delete_conversation": {method: http.MethodDelete, path: "/conversations/{id}",
		pathParams: fieldMap{"conversation_id": "id"},
		query:      fieldMap{"purge": "purge"},
		result:     object(fieldMap{"purged": nest{"purged", purgeCountsFields}})},
	"get_extraction_status": {method: http.MethodGet, path: "/conversations/{id}/extraction-status",
		pathParams: fieldMap{"conversation_id": "id"},
		result: object(fieldMap{
			"messages": nest{"messages", messageExtractionFields},
			"summary":  "summary",
		})},
	"get_context": {method: http.MethodGet, path: "/conversations/{id}/context",
		pathParams: fieldMap{"conversation_id": "id"},
		result: object(fieldMap{
			"reflections":     nest{"reflections", reflectionFields},
			"observations":    nest{"observations", observationFields},
			"recent_messages": nest{"recentMessages", messageFields},
		})},
	"bulk_add_messages": {method: http.MethodPost, path: "/conversations/{id}/messages/bulk",
		pathParams: fieldMap{"conversation_id": "id"},
		// Each BulkMessageInput names its NAMS fields in its json tags.
		body:   fieldMap{"messages": "messages"},
		result: listOf("messages", messageFields)},
	"get_observations": {method: http.MethodGet, path: "/conversations/{id}/observations",
		pathParams: fieldMap{"conversation_id": "id"},
		query:      fieldMap{"limit": "limit"},
		result:     listOf("observations", observationFields)},
	"get_reflections": {method: http.MethodGet, path: "/conversations/{id}/reflections",
		pathParams: fieldMap{"conversation_id": "id"},
		result:     listOf("reflections", reflectionFields)},
	"list_entities": {method: http.MethodGet, path: "/entities",
		query: fieldMap{
			"type": "type", "limit": "limit", "user_id": "userId",
			"sort": "sort", "order": "order", "cursor": "cursor", "from": "from", "to": "to",
		},
		result: entityPage},
	"get_entity": {method: http.MethodGet, path: "/entities/{id}",
		pathParams: fieldMap{"entity_id": "id"},
		query:      fieldMap{"user_id": "userId"},
		result:     object(entityFields)},
	"update_entity": {method: http.MethodPut, path: "/entities/{id}",
		pathParams: fieldMap{"entity_id": "id"},
		body:       fieldMap{"name": "name", "description": "description"},
		result:     objectOf("entity", entityFields)},
	"delete_entity": {method: http.MethodDelete, path: "/entities/{id}",
		pathParams: fieldMap{"entity_id": "id"}},
	"set_entity_feedback": {method: http.MethodPut, path: "/entities/{id}/feedback",
		pathParams: fieldMap{"entity_id": "id"},
		body:       fieldMap{"user_score": "userScore", "confirmed": "confirmed"},
		result:     object(fieldMap{"id": "id", "updated": "updated"})},
	"get_entity_history": {method: http.MethodGet, path: "/entities/{id}/history",
		pathParams: fieldMap{"entity_id": "id"},
		query:      fieldMap{"user_id": "userId"},
		result:     object(fieldMap{"entity_id": "entityId", "mentions": nest{"mentions", mentionFields}})},
	"merge_duplicate_entities": {method: http.MethodPost, path: "/entities/{id}/merge",
		pathParams: fieldMap{"source_id": "id"},
		body:       fieldMap{"target_id": "targetId"},
		result:     objectOf("entity", entityFields),
		followedBy: nameTheEntityThatRemains},
	"merge_entities": {method: http.MethodPost, path: "/entities/{id}/merge",
		pathParams: fieldMap{"source_id": "id"},
		body:       fieldMap{"target_id": "targetId"},
		result:     object(fieldMap{"source_id": "sourceId", "target_id": "targetId", "status": "status"})},
	"get_entity_graph": {method: http.MethodGet, path: "/entities/graph",
		query: fieldMap{"limit": "limit", "user_id": "userId", "type": "type", "from": "from", "to": "to"},
		result: object(fieldMap{
			"nodes":     nest{"nodes", namedEntityFields},
			"edges":     nest{"edges", graphEdgeFields},
			"truncated": "truncated",
		})},
	"explain_step": {method: http.MethodGet, path: "/reasoning/explain/{stepId}",
		pathParams: fieldMap{"step_id": "stepId"},
		result: object(merge(stepFields, fieldMap{
			"tool_calls":          nest{"toolCalls", toolCallFields},
			"influenced_entities": nest{"influencedEntities", namedEntityFields},
		}))},
	"get_trace_by_conversation": {method: http.MethodGet, path: "/reasoning/trace/{conversationId}",
		pathParams: fieldMap{"conversation_id": "conversationId"},
		result: object(fieldMap{
			"conversation_id": "conversationId",
			"steps":           nest{"steps", conversationStepFields},
			"tool_calls":      nest{"toolCalls", toolCallFields},
		})},
	"get_entity_provenance": {method: http.MethodGet, path: "/reasoning/provenance/{entityId}",
		pathParams: fieldMap{"entity_id": "entityId"},
		result:     object(fieldMap{"entity_id": "entityId", "steps": nest{"steps", stepFields}})},
	"record_step": {method: http.MethodPost, path: "/reasoning/steps",
		body: fieldMap{
			"conversation_id": "conversationId",
			"trace_id":        "traceId",
			"reasoning":       "reasoning",
			"action_taken":    "actionTaken",
			"result":          "result",
			"metadata":        "metadata",
		},
		result: object(conversationStepFields)},
	"list_steps": {method: http.MethodGet, path: "/reasoning/steps",
		query:  fieldMap{"conversation_id": "conversation_id"},
		result: listOf("steps", conversationStepFields)},
	"cypher_query": {method: http.MethodPost, path: "/query",
		body: fieldMap{"cypher": "cypher", "params": "params", "offset": "offset"},
		result: object(fieldMap{
			"columns":     "columns",
			"rows":        "rows",
			"stats":       "stats",
			"offset":      "offset",
			"has_more":    "hasMore",
			"next_offset": "nextOffset",
		})},

	// Auth
	"list_api_keys": {method: http.MethodGet, path: "/auth/api-keys", accountLevel: true,
		result: apiKeyList},
	"create_api_key": {method: http.MethodPost, path: "/auth/api-keys", accountLevel: true,
		body: fieldMap{
			"label": "label", "category": "category",
			"workspace_id": "workspaceId", "allow_provision": "allowProvision",
			"expires_in_minutes": "expiresInMinutes",
		},
		invalid: servedMinutes("expires_in_minutes"),
		result:  apiKey},
	"revoke_api_key": {method: http.MethodDelete, path: "/auth/api-keys/{id}", accountLevel: true,
		pathParams: fieldMap{"key_id": "id"}},
	"rotate_api_key": {method: http.MethodPost, path: "/auth/api-keys/{id}/rotate", accountLevel: true,
		pathParams: fieldMap{"key_id": "id"},
		result:     apiKey},
	"reveal_api_key": {method: http.MethodGet, path: "/auth/api-keys/{id}/reveal", accountLevel: true,
		pathParams: fieldMap{"key_id": "id"},
		result:     apiKey},
	"refresh_access_token": {method: http.MethodPost, path: "/auth/refresh", accountLevel: true,
		body: fieldMap{"refresh_token": "refresh_token"},
		result: object(fieldMap{
			"access_token":  "token",
			"refresh_token": "refresh_token",
		})},

	// Ontologies
	"list_ontologies": {method: http.MethodGet, path: "/ontologies",
		result: listOf("ontologies", fieldMap{
			"id": "id", "name": "name", "display_name": "display_name", "description": "description",
			"emoji": "emoji", "tagline": "tagline", "is_system": "is_system",
			"current_revision": "current_revision", "is_active": "is_active",
		})},
	"get_ontology": {method: http.MethodGet, path: "/ontologies/{id}",
		pathParams: fieldMap{"ontology_id": "id"},
		result:     ontologyDetail},
	"get_ontology_version": {method: http.MethodGet, path: "/ontologies/{id}/versions/{revision}",
		pathParams: fieldMap{"ontology_id": "id", "revision": "revision"},
		result:     ontologyVersionWithDocument},
	"get_active_ontology": {method: http.MethodGet, path: "/ontologies/active",
		result: activeOntology},
	"clone_ontology": {method: http.MethodPost, path: "/ontologies/{id}/clone",
		pathParams: fieldMap{"template_name": "id"},
		result:     ontologyVersion},
	"create_ontology": {method: http.MethodPost, path: "/ontologies",
		body:   ontologyRevisionBody,
		result: ontologyVersion},
	"update_ontology": {method: http.MethodPut, path: "/ontologies/{id}",
		pathParams: fieldMap{"ontology_id": "id"},
		body:       ontologyRevisionBody,
		result:     ontologyVersion},
	"activate_ontology": {method: http.MethodPost, path: "/ontologies/active",
		body:   fieldMap{"version_id": "version_id"},
		result: ontologyVersion},
	"delete_ontology": {method: http.MethodDelete, path: "/ontologies/{id}",
		pathParams: fieldMap{"ontology_id": "id"}},
	"import_ontology": {method: http.MethodPost, path: "/ontologies/import",
		body: fieldMap{"content": "content", "url": "url", "format": "format"},
		result: object(fieldMap{
			"document":        nest{"ontology", ontologyDocumentFields},
			"warnings":        nest{"warnings", fieldMap{"code": "code", "message": "message", "path": "path"}},
			"detected_format": "detected_format",
			"suggested_name":  "suggested_name",
		})},
	"diff_ontology": {method: http.MethodGet, path: "/ontologies/{id}/diff",
		pathParams: fieldMap{"ontology_id": "id"},
		query:      fieldMap{"from_revision": "from", "to_revision": "to"},
		result: object(fieldMap{
			"from_revision": "from_revision",
			"to_revision":   "to_revision",
			"entity_types": nest{"entity_types", fieldMap{
				"added":    nest{"added", ontologyEntityTypeFields},
				"removed":  nest{"removed", ontologyEntityTypeFields},
				"modified": nest{"modified", fieldMap{"label": "label", "fields": "fields"}},
				"renamed":  nest{"renamed", fromToFields},
			}},
			"relationships": nest{"relationships", fieldMap{
				"added":   nest{"added", ontologyRelationshipFields},
				"removed": nest{"removed", ontologyRelationshipFields},
			}},
			"mode_change": nest{"mode_change", fromToFields},
		})},
	"migrate_ontology": {method: http.MethodPost, path: "/ontologies/{id}/migrate",
		pathParams: fieldMap{"ontology_id": "id"},
		body:       fieldMap{"spec": "spec"},
		result:     object(migrationJobFields)},
	"get_ontology_migration": {method: http.MethodGet, path: "/ontologies/migrations/{job_id}",
		pathParams: fieldMap{"job_id": "job_id"},
		result:     object(migrationJobFields)},
	"list_pending_types": {method: http.MethodGet, path: "/ontologies/{id}/pending-types",
		pathParams: fieldMap{"ontology_id": "id"},
		result:     listOf("pending_types", pendingTypeFields),
		unscoped: &restRoute{method: http.MethodGet, path: "/ontologies/pending-types",
			result: listOf("pending_types", pendingTypeFields)}},
	"map_pending_type": {method: http.MethodPost, path: "/ontologies/{id}/pending-types/{ptId}/map",
		pathParams: fieldMap{"ontology_id": "id", "pending_type_id": "ptId"},
		body:       fieldMap{"target": "target"},
		result:     ontologyVersion},

	// Skills: the pinned spec declares no response fields, so a route keeps
	// the NAMS body as it is.
	"get_skill_capabilities": {method: http.MethodGet, path: "/skills/capabilities", result: object(skillCapabilitiesFields)},
	"generate_skill": {method: http.MethodPost, path: "/skills/generate",
		body: fieldMap{
			"scope":            nest{"scope", skillScopeFields},
			"name_hint":        "nameHint",
			"skill_id":         "skillId",
			"procedure_format": "procedureFormat",
		},
		result: object(merge(skillRunStartedFields, fieldMap{"deduplicated": "deduplicated"}))},
	"get_skill_run": {method: http.MethodGet, path: "/skills/runs/{id}",
		pathParams: fieldMap{"run_id": "id"}, result: object(skillRunFields)},
	"list_skills": {method: http.MethodGet, path: "/skills", result: listOf("skills", skillSummaryFields)},
	"get_skill": {method: http.MethodGet, path: "/skills/{id}",
		pathParams: fieldMap{"skill_id": "id"}, result: object(skillDetailFields)},
	"review_skill": {method: http.MethodPost, path: "/skills/{id}/review",
		pathParams: fieldMap{"skill_id": "id"},
		body:       fieldMap{"decision": "decision", "feedback": "feedback"},
		result:     object(fieldMap{"review_status": "reviewStatus", "skill_id": "skillId"})},
	"publish_skill": {method: http.MethodPost, path: "/skills/{id}/publish",
		pathParams: fieldMap{"skill_id": "id"},
		result:     object(fieldMap{"status": "status", "skill_id": "skillId", "attested": "attested"})},
	"delete_skill": {method: http.MethodDelete, path: "/skills/{id}",
		pathParams: fieldMap{"skill_id": "id"},
		result:     object(fieldMap{"status": "status", "skill_id": "skillId"})},
	"list_published_skills": {method: http.MethodGet, path: "/skills/published", result: object(publishedSkillsFields)},
	"download_skill": {method: http.MethodGet, path: "/skills/{id}/download",
		pathParams: fieldMap{"skill_id": "id"},
		query:      fieldMap{"version": "version"},
		binary:     true},
	"verify_skill": {method: http.MethodGet, path: "/skills/{id}/verify",
		pathParams: fieldMap{"skill_id": "id"},
		query:      fieldMap{"version": "version"},
		result:     object(skillVerificationFields)},
	"explain_skill_provenance": {method: http.MethodGet, path: "/skills/{id}/explain-provenance",
		pathParams: fieldMap{"skill_id": "id"},
		query:      fieldMap{"version": "version"},
		result:     object(skillProvenanceFields)},
	"get_skill_drift": {method: http.MethodGet, path: "/skills/{id}/drift",
		pathParams: fieldMap{"skill_id": "id"},
		query:      fieldMap{"version": "version"},
		result:     object(skillDriftReportFields)},
	"get_skill_governance": {method: http.MethodGet, path: "/skills/governance", result: object(skillGovernanceFields)},
	"preview_skill_edit": {method: http.MethodPost, path: "/skills/{id}/edit",
		pathParams: fieldMap{"skill_id": "id"},
		body:       skillEditFields,
		result:     object(skillEditPreviewFields)},
	"commit_skill_edit": {method: http.MethodPost, path: "/skills/{id}/edit/commit",
		pathParams: fieldMap{"skill_id": "id"},
		body:       skillEditFields,
		result:     object(skillRunStartedFields)},
	"extract_skill_subprocedure": {method: http.MethodPost, path: "/skills/{id}/extract-subprocedure",
		pathParams: fieldMap{"skill_id": "id"},
		body:       fieldMap{"step_ids": "stepIds", "name": "name"},
		result:     object(merge(skillRunStartedFields, fieldMap{"compose_step_ids": "composeStepIds"}))},

	// Workspace. The routes under /users/me, and creating a workspace, act on
	// the caller rather than a workspace.
	"create_workspace": {method: http.MethodPost, path: "/workspaces", accountLevel: true,
		body:    fieldMap{"name": "name", "delete_after_minutes": "deleteAfterMinutes"},
		invalid: servedMinutes("delete_after_minutes"),
		result:  object(workspaceFields)},
	"list_workspaces": {method: http.MethodGet, path: "/users/me/workspaces", accountLevel: true,
		result: listOf("workspaces", workspaceFields)},
	"get_workspace":    {method: http.MethodGet, path: "/workspace", result: object(workspaceFields)},
	"rename_workspace": {method: http.MethodPut, path: "/workspace", body: fieldMap{"name": "name"}},
	"delete_workspace": {method: http.MethodDelete, path: "/workspace"},
	"provision_workspace": {method: http.MethodPost, path: "/workspace/provision",
		body: fieldMap{"restore_from_archive": "restoreFromArchive"}, result: object(provisionFields), minTimeout: time.Minute},
	"reprovision_workspace": {method: http.MethodPost, path: "/workspace/reprovision",
		body: fieldMap{"restore_from_archive": "restoreFromArchive"}, result: object(provisionFields), minTimeout: time.Minute},
	"list_workspace_archives": {method: http.MethodGet, path: "/workspace/archives",
		result: listOf("archives", archiveFields)},
	"list_workspace_members": {method: http.MethodGet, path: "/workspace/members",
		result: listOf("members", memberFields)},
	"invite_workspace_member": {method: http.MethodPost, path: "/workspace/members",
		body:    fieldMap{"email": "email", "user_id": "user_id", "role": "role"},
		invalid: oneInvitee,
		result: object(fieldMap{
			"status":       "status",
			"invitation":   nest{"invitation", invitationFields},
			"invite_token": "invite_token",
			"invite_url":   "invite_url",
		})},
	"remove_workspace_member": {method: http.MethodDelete, path: "/workspace/members/{userId}",
		pathParams: fieldMap{"user_id": "userId"}},
	"list_workspace_invitations": {method: http.MethodGet, path: "/workspace/invitations",
		result: listOf("invitations", invitationFields)},
	"revoke_workspace_invitation": {method: http.MethodDelete, path: "/workspace/invitations/{invitationId}",
		pathParams: fieldMap{"invitation_id": "invitationId"}},
	"list_my_invitations": {method: http.MethodGet, path: "/users/me/invitations", accountLevel: true,
		result: listOf("invitations", invitationFields)},
	"accept_invitation": {method: http.MethodPost, path: "/users/me/invitations/{invitationId}/accept", accountLevel: true,
		pathParams: fieldMap{"invitation_id": "invitationId"}, result: objectOf("invitation", invitationFields)},
	"decline_invitation": {method: http.MethodPost, path: "/users/me/invitations/{invitationId}/decline", accountLevel: true,
		pathParams: fieldMap{"invitation_id": "invitationId"}},
	"leave_workspace": {method: http.MethodDelete, path: "/users/me/workspaces/{workspaceId}", accountLevel: true,
		pathParams: fieldMap{"workspace_id": "workspaceId"}},
	"get_workspace_database": {method: http.MethodGet, path: "/workspace/database", result: object(databaseConfigFields)},
	"switch_workspace_database": {method: http.MethodPut, path: "/workspace/database",
		body:       fieldMap{"mode": "mode", "connection": nest{"connection", connectionInputFields}},
		invalid:    externalConnection,
		result:     object(fieldMap{"mode": "mode", "status": "status", "reused": "reused", "retry": "retry", "message": "message"}),
		minTimeout: time.Minute},
	"test_workspace_database_connection": {method: http.MethodPost, path: "/workspace/database/test",
		body: connectionInputFields, result: object(fieldMap{"success": "success", "error": "error"})},
	"reveal_workspace_database_credentials": {method: http.MethodGet, path: "/workspace/database/credentials",
		result: object(databaseConfigFields)},
	"get_resolution_config": {method: http.MethodGet, path: "/workspace/resolution", result: object(resolutionConfigFields)},
	"set_resolution_config": {method: http.MethodPut, path: "/workspace/resolution",
		body: resolutionConfigFields, result: object(resolutionConfigFields)},
	"get_relations_config": {method: http.MethodGet, path: "/workspace/relations", result: object(relationsConfigFields)},
	"set_relations_config": {method: http.MethodPut, path: "/workspace/relations",
		body: relationsConfigInputFields, result: object(relationsConfigFields)},
	"list_reviews": {method: http.MethodGet, path: "/reviews",
		query:  fieldMap{"status": "status", "band": "band", "limit": "limit", "offset": "offset"},
		result: reviewPage},
	"get_review_stats": {method: http.MethodGet, path: "/reviews/stats", result: object(reviewStatsFields)},
	"decide_review": {method: http.MethodPost, path: "/reviews/{pairId}/decision",
		pathParams: fieldMap{"pair_id": "pairId"},
		body: fieldMap{
			"source_id":     "sourceId",
			"target_id":     "targetId",
			"action":        "action",
			"merge_into":    "mergeInto",
			"resolved_type": "resolvedType",
			"skip_reason":   "skipReason",
		},
		result: object(fieldMap{
			"status":        "status",
			"source_id":     "sourceId",
			"target_id":     "targetId",
			"merged_into":   "mergedInto",
			"resolved_type": "resolvedType",
			"reviewed_by":   "reviewedBy",
		})},
	"reopen_review": {method: http.MethodPost, path: "/reviews/{pairId}/reopen",
		pathParams: fieldMap{"pair_id": "pairId"},
		body:       fieldMap{"source_id": "sourceId", "target_id": "targetId"},
		result: object(fieldMap{
			"status": "status", "source_id": "sourceId", "target_id": "targetId", "reversed_merge": "reversedMerge",
		})},
}

var (
	workspaceFields = fieldMap{
		"id":                         "id",
		"name":                       "name",
		"status":                     "status",
		"status_message":             "statusMessage",
		"role":                       "role",
		"db_mode":                    "dbMode",
		"plan":                       "plan",
		"created_at":                 "createdAt",
		"delete_at":                  "deleteAt",
		"managed_db_inactivity_days": "managedDbInactivityDays",
	}
	provisionFields = fieldMap{"status": "status", "adopted": "adopted", "retry": "retry", "message": "message"}
	archiveFields   = fieldMap{
		"id":            "id",
		"created_at":    "createdAt",
		"expires_at":    "expiresAt",
		"nodes":         "nodes",
		"relationships": "relationships",
	}
	memberFields     = fieldMap{"id": "id", "email": "email", "name": "name", "role": "role", "joined_at": "joinedAt"}
	invitationFields = fieldMap{
		"id":              "id",
		"workspace_id":    "workspaceId",
		"workspace_name":  "workspaceName",
		"email":           "email",
		"invitee_user_id": "inviteeUserId",
		"role":            "role",
		"status":          "status",
		"invited_by":      "invitedBy",
		"invited_by_name": "invitedByName",
		"created_at":      "createdAt",
		"expires_at":      "expiresAt",
	}
	connectionFields = fieldMap{
		"uri":      "uri",
		"database": "database",
		"username": "username",
		"password": "password",
	}
	databaseConfigFields = fieldMap{
		"mode":        "mode",
		"connection":  nest{"connection", connectionFields},
		"connections": nest{"connections", fieldMap{"rw": nest{"rw", connectionFields}}},
	}
	connectionInputFields  = fieldMap{"uri": "uri", "username": "username", "password": "password", "database": "database"}
	resolutionConfigFields = fieldMap{
		"enabled":              "enabled",
		"auto_merge_threshold": "auto_merge_threshold",
		"review_threshold":     "review_threshold",
		"embedding_weight":     "embedding_weight",
		"fuzzy_weight":         "fuzzy_weight",
		"fuzzy_min_score":      "fuzzy_min_score",
		"semantic_min_score":   "semantic_min_score",
		"top_k":                "top_k",
		"type_strict":          "type_strict",
		"coref_merge":          "coref_merge",
		"vector_overfetch":     "vector_overfetch",
	}
	relationsConfigInputFields = fieldMap{
		"enabled":             "enabled",
		"allowed_types":       "allowed_types",
		"fallback_type":       "fallback_type",
		"min_confidence":      "min_confidence",
		"custom_descriptions": "custom_descriptions",
	}
	relationsConfigFields = merge(relationsConfigInputFields, fieldMap{
		"ontology_types":          "ontology_types",
		"effective_allowed_types": "effective_allowed_types",
	})
)

// oneInvitee requires exactly one of an email and a user id, as NAMS does.
func oneInvitee(params map[string]any) string {
	given := 0
	for _, param := range []string{"email", "user_id"} {
		if v, ok := params[param]; ok && v != nil && v != "" {
			given++
		}
	}
	if given != 1 {
		return `exactly one of "email" and "user_id"`
	}
	return ""
}

// servedDepth requires a depth that NAMS walks.
func servedDepth(params map[string]any) string {
	if depth, ok := params["depth"].(int); ok && (depth < 1 || depth > 3) {
		return `"depth" from 1 to 3`
	}
	return ""
}

// servedMinutes requires that name, when params set it, is a lifetime that NAMS
// gives an API key or a workspace.
func servedMinutes(name string) func(params map[string]any) string {
	return func(params map[string]any) string {
		if minutes, ok := params[name].(int); ok && (minutes < 5 || minutes > 1440) {
			return strconv.Quote(name) + " from 5 to 1440"
		}
		return ""
	}
}

// externalConnection requires the connection of an external database, as
// NAMS does.
func externalConnection(params map[string]any) string {
	if v, ok := params["connection"]; params["mode"] == DatabaseModeExternal && (!ok || v == nil) {
		return `"connection" for an external database`
	}
	return ""
}

var skillScopeFields = fieldMap{
	"type":             "type",
	"user_id":          "userId",
	"conversation_ids": "conversationIds",
	"trace_ids":        "traceIds",
	"entity_id":        "entityId",
	"ontology_class":   "ontologyClass",
	"from":             "from",
	"to":               "to",
	"focus_entity_ids": "focusEntityIds",
}

var (
	skillCapabilitiesFields = fieldMap{
		"distillation":           "distillation",
		"composition":            "composition",
		"autosuggest":            "autosuggest",
		"attestation_configured": "attestationConfigured",
		"grounding_threshold":    "groundingThreshold",
		"coverage_threshold":     "coverageThreshold",
	}
	skillRunStartedFields = fieldMap{"run_id": "runId", "status": "status"}
	skillRunFields        = fieldMap{
		"id":               "id",
		"status":           "status",
		"progress":         "progress",
		"error":            "error",
		"skill_id":         "skillId",
		"skill_version_id": "skillVersionId",
		"grounding_score":  "groundingScore",
		"coverage_score":   "coverageScore",
		"fail_code":        "failCode",
		"suggest_split": nest{"suggestSplit", fieldMap{
			"label": "label", "conversation_ids": "conversationIds", "focus_entity_ids": "focusEntityIds",
		}},
		"suggest_split_json": "suggestSplitJson",
		"scope_json":         "scopeJson",
		"created_at":         "createdAt",
		"completed_at":       "completedAt",
		"kind":               "kind",
		"batch_id":           "batchId",
	}
	skillSummaryFields = fieldMap{
		"id":                 "id",
		"name":               "name",
		"description":        "description",
		"status":             "status",
		"latest_version_id":  "latestVersionId",
		"updated_at":         "updatedAt",
		"latest_version":     "latestVersion",
		"grounding_score":    "groundingScore",
		"review_status":      "reviewStatus",
		"attested":           "attested",
		"drift_status":       "driftStatus",
		"drift_stale_claims": "driftStaleClaims",
		"drift_checked_at":   "driftCheckedAt",
	}
	skillFields = fieldMap{
		"id":                         "id",
		"name":                       "name",
		"description":                "description",
		"status":                     "status",
		"latest_version_id":          "latestVersionId",
		"published_version_id":       "publishedVersionId",
		"served_version_id":          "servedVersionId",
		"skill_md":                   "skillMd",
		"procedure_format":           "procedureFormat",
		"requested_procedure_format": "requestedProcedureFormat",
		"procedure_degrade_reason":   "procedureDegradeReason",
		"coherence_score":            "coherenceScore",
		"coherence_communities":      "coherenceCommunities",
		"coherence_cluster_conv_ids": "coherenceClusterConvIds",
		"attested":                   "attested",
		"leading_word":               "leadingWord",
		"quality_report":             nest{"qualityReport", fieldMap{"severity": "severity", "code": "code", "message": "message"}},
		"drift_status":               "driftStatus",
		"drift_stale_claims":         "driftStaleClaims",
		"drift_checked_at":           "driftCheckedAt",
		"created_at":                 "createdAt",
		"updated_at":                 "updatedAt",
	}
	skillVersionFields = fieldMap{
		"id":               "id",
		"version":          "version",
		"grounding_score":  "groundingScore",
		"coverage_score":   "coverageScore",
		"review_status":    "reviewStatus",
		"review_feedback":  "reviewFeedback",
		"spec_lint_status": "specLintStatus",
		"pii_scan_status":  "piiScanStatus",
		"pii_findings":     "piiFindings",
		"digest":           "digest",
		"attested":         "attested",
		"distilled_at":     "distilledAt",
		"published_at":     "publishedAt",
	}
	skillStepFields = fieldMap{
		"id":                   "id",
		"name":                 "name",
		"description":          "description",
		"kind":                 "kind",
		"tool":                 "tool",
		"inputs":               "inputs",
		"outputs":              "outputs",
		"expect_status":        "expectStatus",
		"completion_criterion": "completionCriterion",
		"position":             "position",
		"depends_on":           "dependsOn",
		"branch_type":          "branchType",
		"condition":            "condition",
		"grounded":             nest{"grounded", fieldMap{"id": "id", "kind": "kind"}},
	}
	skillDetailFields = fieldMap{
		"skill":    nest{"skill", skillFields},
		"versions": nest{"versions", skillVersionFields},
		"steps":    nest{"steps", skillStepFields},
	}
	publishedSkillsFields = fieldMap{
		"schema":       "$schema",
		"workspace_id": "workspaceId",
		"skills": nest{"skills", fieldMap{
			"name":             "name",
			"type":             "type",
			"description":      "description",
			"version":          "version",
			"digest":           "digest",
			"procedure_format": "procedureFormat",
			"attested":         "attested",
			"download_url":     "downloadUrl",
			"explain_url":      "explainUrl",
		}},
	}
	skillVerificationFields = fieldMap{
		"verified":     "verified",
		"reason":       "reason",
		"version_id":   "versionId",
		"digest":       "digest",
		"workspace_id": "workspaceId",
	}
	skillProvenanceSourceFields = fieldMap{"id": "id", "kind": "kind", "summary": "summary"}
	skillProvenanceFields       = fieldMap{
		"skill_id": "skillId",
		"claims": nest{"claims", fieldMap{
			"claim_id":    "claimId",
			"component":   "component",
			"text":        "text",
			"grounded_in": nest{"groundedIn", skillProvenanceSourceFields},
		}},
		"steps": nest{"steps", fieldMap{
			"step_id":              "stepId",
			"name":                 "name",
			"kind":                 "kind",
			"tool":                 "tool",
			"completion_criterion": "completionCriterion",
			"grounded_in":          nest{"groundedIn", skillProvenanceSourceFields},
		}},
	}
	skillStaleEntryFields = fieldMap{
		"claim_id":        "claimId",
		"step_id":         "stepId",
		"missing_sources": "missingSources",
		"changed_sources": "changedSources",
	}
	skillDriftReportFields = fieldMap{
		"skill_version_id": "skillVersionId",
		"status":           "status",
		"total_claims":     "totalClaims",
		"stale_claims":     nest{"staleClaims", skillStaleEntryFields},
		"total_steps":      "totalSteps",
		"stale_steps":      nest{"staleSteps", skillStaleEntryFields},
		"contradicted_steps": nest{"contradictedSteps", fieldMap{
			"step_id": "stepId", "expect_status": "expectStatus", "live_status": "liveStatus",
		}},
	}
	skillOverlapGroupFields = fieldMap{
		"skill_ids":           "skillIds",
		"skill_names":         "skillNames",
		"shared_source_count": "sharedSourceCount",
		"sample_sources":      nest{"sampleSources", fieldMap{"source_id": "sourceId", "source_label": "sourceLabel"}},
		"overlap_ratio":       "overlapRatio",
	}
	skillGovernanceFields = fieldMap{
		"ungrounded_steps": nest{"ungroundedSteps", fieldMap{
			"skill_id": "skillId", "skill_name": "skillName", "step_id": "stepId", "step_name": "stepName",
		}},
		"missing_validation": nest{"missingValidation", fieldMap{"skill_id": "skillId", "skill_name": "skillName"}},
		"reuse_candidates":   nest{"reuseCandidates", skillOverlapGroupFields},
		"duplicate_skills":   nest{"duplicateSkills", skillOverlapGroupFields},
		"drifted": nest{"drifted", fieldMap{
			"skill_id": "skillId", "skill_name": "skillName", "stale_claims": "staleClaims",
		}},
	}
	skillEditFields = fieldMap{
		"ops": nest{"ops", fieldMap{
			"op": "op", "step_id": "stepId", "position": "position", "kind": "kind", "criterion": "criterion",
		}},
		"version": "version",
	}
	skillEditPreviewFields = fieldMap{
		"valid":  "valid",
		"errors": "errors",
		"steps": nest{"steps", fieldMap{
			"id":                   "id",
			"kind":                 "kind",
			"position":             "position",
			"depends_on":           "dependsOn",
			"branch_type":          "branchType",
			"completion_criterion": "completionCriterion",
		}},
	}
)

// nameTheEntityThatRemains follows a merge with the PUT that sets the
// canonical name: NAMS has no name in a merge. The entity it returns is the
// one that remains, which may not be the target, so the PUT names that one.
func nameTheEntityThatRemains(params, entity map[string]any) (string, map[string]any, bool) {
	name, ok := params["canonical_name"]
	if !ok {
		return "", nil, false
	}
	return "update_entity", map[string]any{"entity_id": entity["id"], "name": name}, true
}
