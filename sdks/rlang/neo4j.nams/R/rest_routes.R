#' @title REST routes — the field mapping of each REST operation
#'
#' @description
#' The REST route of each bridge method: how its params become the NAMS
#' request, and how the NAMS reply becomes the list that the parse helpers
#' read. Field names are written as the pinned spec spells them, and NAMS
#' mixes camelCase and snake_case (`next_cursor`, `refresh_token`). Values are
#' copied as they are, so user data (metadata, Cypher params and rows) keeps
#' its keys, and tool-call arguments and result go as their JSON text.
#'
#' A field map is a named list that pairs an SDK name with a NAMS name. A
#' request sends each SDK param under its NAMS name, and a result reads each
#' NAMS field into its SDK name. A `rest_nest()` value maps an object, or each
#' object of a list, by its own field map. A `rest_json_text()` value sends a
#' param as its JSON text.
#' @name rest_routes
#' @keywords internal
NULL

rest_nest <- function(name, fields) {
  structure(list(name = name, fields = fields), class = "rest_nest")
}

# A NAMS field that holds JSON as a string: a string param is sent as it is,
# and any other value as its JSON text.
rest_json_text <- function(name) structure(list(name = name), class = "rest_json_text")

rest_nams_name <- function(to) if (inherits(to, c("rest_nest", "rest_json_text"))) to$name else to

rest_encode_json <- function(value) {
  if (is.character(value) && length(value) == 1L) return(value)
  as.character(jsonlite::toJSON(value, auto_unbox = TRUE, digits = NA, null = "null"))
}

rest_is_object <- function(x) is.list(x) && !is.null(names(x)) && all(nzchar(names(x)))

rest_each <- function(value, map_one) {
  if (rest_is_object(value)) return(map_one(value))
  if (is.list(value)) return(lapply(value, function(item) if (rest_is_object(item)) map_one(item) else item))
  value
}

# The NAMS fields for params; an absent or NULL param is left out.
rest_send <- function(params, fields) {
  out <- structure(list(), names = character(0))
  for (sdk in names(fields)) {
    value <- params[[sdk]]
    if (is.null(value)) next
    to <- fields[[sdk]]
    if (inherits(to, "rest_nest")) value <- rest_each(value, function(m) rest_send(m, to$fields))
    if (inherits(to, "rest_json_text")) value <- rest_encode_json(value)
    out[[rest_nams_name(to)]] <- value
  }
  out
}

# The SDK fields read from a NAMS object, in the order NAMS sent them; a field
# NAMS left out is left out.
rest_read <- function(raw, fields) {
  out <- structure(list(), names = character(0))
  if (!rest_is_object(raw)) return(out)
  nams_names <- vapply(fields, rest_nams_name, character(1))
  for (name in names(raw)) {
    for (sdk in names(fields)[nams_names == name]) {
      value <- raw[[name]]
      to <- fields[[sdk]]
      if (inherits(to, "rest_nest")) value <- rest_each(value, function(m) rest_read(m, to$fields))
      out[sdk] <- list(value)
    }
  }
  out
}

# Reads a NAMS object by fields.
rest_object <- function(fields) {
  function(raw, params) if (rest_is_object(raw)) rest_read(raw, fields) else raw
}

# Reads the object under key of a NAMS envelope by fields.
rest_object_of <- function(key, fields) {
  function(raw, params) rest_read(if (rest_is_object(raw)) raw[[key]] else NULL, fields)
}

# Reads the list under key of a NAMS envelope, each item by fields.
rest_list_of <- function(key, fields) {
  function(raw, params) {
    items <- if (rest_is_object(raw)) raw[[key]] else NULL
    if (!is.list(items)) return(list())
    lapply(items, function(item) rest_read(item, fields))
  }
}

# ---- Results -------------------------------------------------------------------

rest_tool_stats <- list(
  name = "name",
  total_calls = "totalCalls",
  successful_calls = "successfulCalls",
  failed_calls = "failedCalls",
  success_rate = "successRate",
  avg_duration_ms = "avgDurationMs",
  last_used_at = "lastUsedAt"
)

rest_api_key_fields <- list(
  id = "id",
  label = "label",
  category = "category",
  scopes = "scopes",
  workspace_id = "workspaceId",
  created_at = "createdAt",
  expires_at = "expiresAt",
  revoked_at = "revokedAt",
  key = "key"
)

# Reads a NAMS API key, whose scopes NAMS sends as one comma-separated string.
rest_api_key <- function(raw, params) {
  if (!rest_is_object(raw)) return(raw)
  key <- rest_read(raw, rest_api_key_fields)
  if (is.character(key$scopes)) {
    scopes <- trimws(strsplit(key$scopes, ",", fixed = TRUE)[[1]])
    key$scopes <- as.list(scopes[nzchar(scopes)])
  }
  key
}

# Reads the keys of a NAMS key list.
rest_api_key_list <- function(raw, params) {
  items <- if (rest_is_object(raw)) raw[["keys"]] else NULL
  if (!is.list(items)) return(list())
  lapply(items, rest_api_key, params = params)
}

# Ontologies: NAMS names these fields in snake_case, as the SDK does.
rest_ontology_property <- list(name = "name", type = "type", required = "required", unique = "unique",
  enum = "enum", pii = "pii", default = "default")

rest_ontology_entity_type <- list(
  label = "label",
  pole_type = "pole_type",
  subtype = "subtype",
  description = "description",
  color = "color",
  icon = "icon",
  pii_sensitive = "pii_sensitive",
  properties = rest_nest("properties", rest_ontology_property)
)

rest_ontology_relationship <- list(
  type = "type",
  source = "source",
  target = "target",
  description = "description",
  cardinality = "cardinality",
  properties = rest_nest("properties", rest_ontology_property)
)

rest_ontology_document <- list(
  domain = rest_nest("domain", list(id = "id", name = "name", description = "description",
    tagline = "tagline", emoji = "emoji")),
  entity_types = rest_nest("entity_types", rest_ontology_entity_type),
  relationships = rest_nest("relationships", rest_ontology_relationship),
  extraction_aliases = "extraction_aliases"
)

rest_ontology_version_fields <- list(
  id = "id",
  ontology_id = "ontology_id",
  revision = "revision",
  message = "message",
  schema_hash = "schema_hash",
  validation_mode = "validation_mode",
  created_by = "created_by",
  created_at = "created_at"
)

rest_ontology_revision_body <- list(
  ontology = rest_nest("ontology", rest_ontology_document),
  validation_mode = "validation_mode",
  message = "message"
)

rest_from_to <- list(from = "from", to = "to")

rest_migration_spec <- list(
  from_version_id = "from_version_id",
  to_version_id = "to_version_id",
  type_mappings = rest_nest("type_mappings", c(rest_from_to, list(match_by = "match_by", to_pole = "to_pole"))),
  batch_size = "batch_size",
  dry_run = "dry_run",
  dedup_by_name = "dedup_by_name"
)

rest_migration_job <- list(
  id = "id",
  ontology_id = "ontology_id",
  workspace_id = "workspace_id",
  spec = rest_nest("spec", rest_migration_spec),
  status = "status",
  total = "total",
  processed = "processed",
  errored = "errored",
  error_message = "error_message",
  created_by = "created_by",
  created_at = "created_at",
  updated_at = "updated_at",
  started_at = "started_at",
  completed_at = "completed_at"
)

rest_pending_type <- list(id = "id", label = "label", status = "status", count = "count", version_id = "version_id",
                          first_seen_entity_id = "first_seen_entity_id", first_seen_at = "first_seen_at")

# Reads a version, with the document that NAMS sends as JSON text in
# schema_json; a schema_json that is not a JSON object leaves it out.
rest_ontology_version <- function(raw, params) {
  if (!rest_is_object(raw)) return(raw)
  version <- rest_read(raw, rest_ontology_version_fields)
  text <- raw$schema_json
  document <- if (is.character(text)) tryCatch(jsonlite::fromJSON(text, simplifyVector = FALSE),
    error = function(e) NULL)
  if (rest_is_object(document)) version$document <- rest_read(document, rest_ontology_document)
  version
}

# Reads a version, with the document that NAMS sends parsed beside it.
rest_ontology_version_with_document <- function(raw, params) {
  answer <- if (rest_is_object(raw)) raw else list()
  version <- rest_ontology_version(answer$version, params)
  if (!rest_is_object(version)) version <- structure(list(), names = character(0))
  if (rest_is_object(answer$ontology)) version$document <- rest_read(answer$ontology, rest_ontology_document)
  version
}

rest_ontology_detail <- function(raw, params) {
  versions <- if (rest_is_object(raw)) raw$versions else NULL
  list(
    record = rest_read(if (rest_is_object(raw)) raw$record else NULL, list(id = "id", name = "name",
      description = "description", is_system = "is_system", workspace_id = "workspace_id",
      source_sha = "source_sha", created_by = "created_by", created_at = "created_at",
      deleted_at = "deleted_at")),
    versions = if (is.list(versions)) lapply(versions, rest_ontology_version, params = params) else list()
  )
}

# Reads the active document and the binding of its version.
rest_active_ontology <- function(raw, params) {
  active <- if (rest_is_object(raw)) raw else list()
  document <- if (rest_is_object(active$ontology)) list(document = rest_read(active$ontology, rest_ontology_document))
  c(document, rest_read(active$version, list(version_id = "id", ontology_id = "ontology_id", revision = "revision",
    schema_hash = "schema_hash", validation_mode = "validation_mode")))
}

rest_message <- list(
  id = "id",
  conversation_id = "conversationId",
  role = "role",
  content = "content",
  metadata = "metadata",
  created_at = "createdAt"
)

rest_conversation <- list(
  id = "id",
  user_id = "userId",
  workspace_id = "workspaceId",
  title = "title",
  metadata = "metadata",
  created_at = "createdAt",
  updated_at = "updatedAt"
)

rest_session <- list(
  session_id = "id",
  message_count = "messageCount",
  created_at = "createdAt",
  updated_at = "updatedAt"
)

# NAMS sends no window; it names the source messages instead.
rest_observation <- list(
  id = "id",
  conversation_id = "conversationId",
  content = "content",
  source_msg_ids = "sourceMsgIds",
  created_at = "createdAt"
)

rest_reflection <- list(
  id = "id",
  conversation_id = "conversationId",
  content = "content",
  source_obs_ids = "sourceObsIds",
  superseded_by_id = "supersededById",
  created_at = "createdAt"
)

rest_message_extraction <- list(
  id = "id",
  role = "role",
  status = "status",
  last_run_at = "lastRunAt",
  attempts = "attempts",
  error = "error"
)

rest_purge_counts <- list(
  entities = "entities",
  relationships = "relationships",
  aliases = "aliases"
)

rest_relationship_ref <- list(
  id = "id",
  type = "relationshipType",
  rel_type = "relType",
  direction = "direction",
  target_id = "targetId",
  target_name = "targetName",
  target_type = "targetType",
  confidence = "confidence",
  predicate = "predicate"
)

rest_entity <- list(
  id = "id",
  name = "name",
  type = "type",
  description = "description",
  confidence = "confidence",
  source_stage = "sourceStage",
  user_id = "userId",
  created_at = "createdAt",
  updated_at = "updatedAt",
  relationships = rest_nest("relationships", rest_relationship_ref)
)

rest_related_entity <- list(
  id = "id",
  name = "name",
  type = "type",
  description = "description",
  confidence = "confidence",
  source_stage = "sourceStage",
  user_id = "userId",
  created_at = "createdAt",
  updated_at = "updatedAt",
  hops = "hops"
)

rest_user_memory_counts <- list(
  conversations = "conversations",
  messages = "messages",
  entities = "entities",
  relationships = "relationships",
  aliases = "aliases",
  observations = "observations",
  reflections = "reflections",
  reasoning_traces = "reasoningTraces",
  agent_steps = "agentSteps",
  tool_calls = "toolCalls"
)

rest_named_entity <- list(id = "id", name = "name", type = "type")

rest_relationship <- list(
  id = "id",
  source_id = "sourceId",
  target_id = "targetId",
  relationship_type = "relationshipType",
  predicate = "predicate",
  confidence = "confidence",
  created = "created"
)

rest_graph_edge <- list(
  id = "id",
  source = "sourceId",
  target = "targetId",
  type = "type",
  predicate = "predicate",
  confidence = "confidence",
  legacy_type = "legacyType",
  method = "method",
  source_message_count = "sourceMessageCount"
)

rest_expanded_edge <- list(
  id = "id",
  source_id = "sourceId",
  target_id = "targetId",
  type = "type",
  legacy_type = "legacyType",
  confidence = "confidence",
  method = "method",
  predicate = "predicate",
  source_message_count = "sourceMessageCount"
)

rest_new_entity <- list(name = "name", type = "type", description = "description", properties = "properties",
                        user_id = "userId")

rest_new_relationship <- list(source_id = "sourceId", target_id = "targetId", relationship_type = "relationshipType",
                              confidence = "confidence", properties = "properties", user_id = "userId")

# Reads a node's neighbourhood, and whether NAMS returned fewer new neighbours
# than it found.
rest_expanded_graph <- function(raw, params) {
  counts <- rest_object_of("truncated", list(shown = "shown", total = "total"))(raw, params)
  total <- counts$total %||% 0L
  shown <- counts$shown %||% 0L
  list(nodes = rest_list_of("nodes", list(id = "id", labels = "labels", properties = "properties"))(raw, params),
       edges = rest_list_of("edges", rest_expanded_edge)(raw, params),
       truncated = total > shown, total = total, shown = shown)
}

rest_step <- list(
  id = "id",
  conversation_id = "conversationId",
  reasoning = "reasoning",
  action_taken = "actionTaken",
  result = "result",
  created_at = "createdAt"
)

# A step with the trace NAMS recorded it under, and its place there, when it
# has one.
rest_conversation_step <- c(rest_step, list(trace_id = "traceId", step_number = "stepNumber"))

rest_tool_call <- list(
  id = "id",
  tool_name = "toolName",
  input = "input",
  output = "output",
  status = "status",
  duration_ms = "durationMs",
  error = "error",
  created_at = "createdAt"
)

# A trace as the bridge names its fields: NAMS's conversation is the bridge's
# session.
rest_trace <- list(
  id = "id",
  session_id = "conversationId",
  user_id = "userId",
  task = "task",
  outcome = "outcome",
  success = "success",
  error_kind = "errorKind",
  metrics = "metrics",
  metadata = "metadata",
  score = "score",
  started_at = "startedAt",
  completed_at = "completedAt",
  updated_at = "updatedAt"
)

# A trace's step as the bridge names its fields.
rest_trace_step <- list(
  id = "id",
  trace_id = "traceId",
  session_id = "conversationId",
  step_number = "stepNumber",
  thought = "reasoning",
  action = "actionTaken",
  observation = "result",
  metadata = "metadata",
  created_at = "createdAt",
  tool_calls = rest_nest("toolCalls", rest_tool_call)
)

rest_trace_with_steps <- c(rest_trace, list(steps = rest_nest("steps", rest_trace_step)))

# What a step search adds to the step it found: its score, and its trace's
# task and outcome.
rest_step_match <- list(score = "score", task = "task", outcome = "outcome", success = "success")

rest_step_matches <- function(raw, params) {
  items <- if (rest_is_object(raw)) raw[["steps"]] else NULL
  if (!is.list(items)) return(list())
  lapply(items, function(item) c(list(step = rest_read(item, rest_trace_step)), rest_read(item, rest_step_match)))
}

rest_message_input <- list(role = "role", content = "content", metadata = "metadata")

# A page of messages as a conversation. The service lists newest first; the
# bridge contract is insertion order.
# Whether NAMS may have cut a list off: it returns at most `limit` items, or
# `nams_default` when no limit is sent, so a full list may have more.
rest_filled <- function(items, params, nams_default) {
  length(items) >= (params$limit %||% nams_default)
}

rest_conversation_messages <- function(raw, params) {
  messages <- rest_list_of("messages", rest_message)(raw, params)
  list(id = params$session_id, session_id = params$session_id, messages = rev(messages),
       truncated = rest_filled(messages, params, 50L))
}

rest_conversation_page <- function(raw, params) {
  list(conversations = rest_list_of("conversations", rest_conversation)(raw, params),
       next_cursor = if (rest_is_object(raw)) raw$next_cursor else NULL)
}

rest_entity_page <- function(raw, params) {
  list(entities = rest_list_of("entities", rest_entity)(raw, params),
       next_cursor = if (rest_is_object(raw)) raw$next_cursor else NULL)
}

rest_review_pair <- list(
  pair_id = "pairId", source_id = "sourceId", source_name = "sourceName", source_type = "sourceType",
  target_id = "targetId", target_name = "targetName", target_type = "targetType", confidence = "confidence",
  method = "method", evidence = "evidence", created_at = "createdAt", status = "status",
  reviewed_at = "reviewedAt", reviewed_by = "reviewedBy", merged_into = "mergedInto",
  related_pairs = "relatedPairs", merge_rel_count = "mergeRelCount")

rest_review_stats <- list(
  counts = rest_nest("counts", list(pending = "pending", confirmed = "confirmed", rejected = "rejected",
                                    skipped = "skipped", pending_type_conflict = "pendingTypeConflict",
                                    pending_similarity = "pendingSimilarity")),
  top_type_conflicts = rest_nest("topTypeConflicts",
                                 list(source_type = "sourceType", target_type = "targetType", count = "count")),
  confidence_distribution = rest_nest("confidenceDistribution",
                                      list(threshold = "threshold", at_or_above = "atOrAbove")))

rest_review_page <- function(raw, params) {
  pairs <- rest_list_of("pairs", rest_review_pair)(raw, params)
  list(pairs = pairs, truncated = rest_filled(pairs, params, 50L))
}

# The first of NAMS's matches, which come best first, or NULL when there is
# none.
rest_best_match <- function(raw, params) {
  matches <- rest_list_of("entities", rest_entity)(raw, params)
  if (length(matches) == 0L) NULL else matches[[1L]]
}

# Reads the search results and keeps those scored at or above the threshold
# param. NAMS takes no threshold, and a result without a score, such as a text
# match, is kept.
rest_messages_at_or_above_threshold <- function(raw, params) {
  threshold <- params$threshold
  if (!is.null(threshold) && rest_is_object(raw) && is.list(raw[["messages"]])) {
    scored_below <- function(m) is.list(m) && is.numeric(m[["score"]]) && m[["score"]] < threshold
    raw[["messages"]] <- Filter(Negate(scored_below), raw[["messages"]])
  }
  rest_list_of("messages", rest_message)(raw, params)
}

# min_timeout is the shortest timeout of the request, in seconds; a longer
# client timeout wins.
# `unscoped` is the route of a call that sends none of the path params.
# unscoped_params are the params that only the unscoped route takes: a call
# that sends one takes that route.
# followed_by returns the method and params of the request that follows this
# one, from the call's params and this request's result, or NULL for none. The
# call returns the result of the last request, and fails with the error of the
# first that fails.
# `required` names the params that NAMS requires and the SDK method takes as
# optional: a call without one, or with it empty, is refused before any request.
# not_found_is_null answers a 404 with NULL: NAMS's not found is the method's
# no result.
# A `binary` route's reply is a file: the call returns its bytes as a raw vector.
# An account-level route names no workspace, so its request carries no
# X-Workspace-Id.
# `invalid` names what NAMS requires of the params beyond `required`, or
# returns NULL when they have it; a call that it names is refused before any
# request.
rest_route <- function(method, path, path_params = NULL, query = NULL, body = NULL, result = NULL,
                       min_timeout = NULL, unscoped = NULL, followed_by = NULL, required = NULL,
                       not_found_is_null = FALSE, binary = FALSE, account_level = FALSE,
                       unscoped_params = NULL, invalid = NULL) {
  list(method = method, path = path, path_params = path_params, query = query, body = body, result = result,
    min_timeout = min_timeout, unscoped = unscoped, followed_by = followed_by, required = required,
    not_found_is_null = not_found_is_null, binary = binary, account_level = account_level,
    unscoped_params = unscoped_params, invalid = invalid)
}

rest_skill_scope <- list(
  type = "type",
  user_id = "userId",
  conversation_ids = "conversationIds",
  trace_ids = "traceIds",
  entity_id = "entityId",
  ontology_class = "ontologyClass",
  from = "from",
  to = "to",
  focus_entity_ids = "focusEntityIds"
)

rest_skill_capabilities <- list(
  distillation = "distillation",
  composition = "composition",
  autosuggest = "autosuggest",
  attestation_configured = "attestationConfigured",
  grounding_threshold = "groundingThreshold",
  coverage_threshold = "coverageThreshold"
)

rest_skill_run_started <- list(run_id = "runId", status = "status")

rest_skill_run <- list(
  id = "id",
  status = "status",
  progress = "progress",
  error = "error",
  skill_id = "skillId",
  skill_version_id = "skillVersionId",
  grounding_score = "groundingScore",
  coverage_score = "coverageScore",
  fail_code = "failCode",
  suggest_split = rest_nest("suggestSplit", list(
    label = "label", conversation_ids = "conversationIds", focus_entity_ids = "focusEntityIds")),
  suggest_split_json = "suggestSplitJson",
  scope_json = "scopeJson",
  created_at = "createdAt",
  completed_at = "completedAt",
  kind = "kind",
  batch_id = "batchId"
)

rest_skill_summary <- list(
  id = "id",
  name = "name",
  description = "description",
  status = "status",
  latest_version_id = "latestVersionId",
  updated_at = "updatedAt",
  latest_version = "latestVersion",
  grounding_score = "groundingScore",
  review_status = "reviewStatus",
  attested = "attested",
  drift_status = "driftStatus",
  drift_stale_claims = "driftStaleClaims",
  drift_checked_at = "driftCheckedAt"
)

rest_skill <- list(
  id = "id",
  name = "name",
  description = "description",
  status = "status",
  latest_version_id = "latestVersionId",
  published_version_id = "publishedVersionId",
  served_version_id = "servedVersionId",
  skill_md = "skillMd",
  procedure_format = "procedureFormat",
  requested_procedure_format = "requestedProcedureFormat",
  procedure_degrade_reason = "procedureDegradeReason",
  coherence_score = "coherenceScore",
  coherence_communities = "coherenceCommunities",
  coherence_cluster_conv_ids = "coherenceClusterConvIds",
  attested = "attested",
  leading_word = "leadingWord",
  quality_report = rest_nest("qualityReport", list(severity = "severity", code = "code", message = "message")),
  drift_status = "driftStatus",
  drift_stale_claims = "driftStaleClaims",
  drift_checked_at = "driftCheckedAt",
  created_at = "createdAt",
  updated_at = "updatedAt"
)

rest_skill_version <- list(
  id = "id",
  version = "version",
  grounding_score = "groundingScore",
  coverage_score = "coverageScore",
  review_status = "reviewStatus",
  review_feedback = "reviewFeedback",
  spec_lint_status = "specLintStatus",
  pii_scan_status = "piiScanStatus",
  pii_findings = "piiFindings",
  digest = "digest",
  attested = "attested",
  distilled_at = "distilledAt",
  published_at = "publishedAt"
)

rest_skill_step <- list(
  id = "id",
  name = "name",
  description = "description",
  kind = "kind",
  tool = "tool",
  inputs = "inputs",
  outputs = "outputs",
  expect_status = "expectStatus",
  completion_criterion = "completionCriterion",
  position = "position",
  depends_on = "dependsOn",
  branch_type = "branchType",
  condition = "condition",
  grounded = rest_nest("grounded", list(id = "id", kind = "kind"))
)

rest_skill_detail <- list(
  skill = rest_nest("skill", rest_skill),
  versions = rest_nest("versions", rest_skill_version),
  steps = rest_nest("steps", rest_skill_step)
)

rest_published_skills <- list(
  schema = "$schema",
  workspace_id = "workspaceId",
  skills = rest_nest("skills", list(
    name = "name",
    type = "type",
    description = "description",
    version = "version",
    digest = "digest",
    procedure_format = "procedureFormat",
    attested = "attested",
    download_url = "downloadUrl",
    explain_url = "explainUrl"
  ))
)

rest_skill_verification <- list(
  verified = "verified",
  reason = "reason",
  version_id = "versionId",
  digest = "digest",
  workspace_id = "workspaceId"
)

rest_skill_provenance_source <- list(id = "id", kind = "kind", summary = "summary")

rest_skill_provenance <- list(
  skill_id = "skillId",
  claims = rest_nest("claims", list(
    claim_id = "claimId",
    component = "component",
    text = "text",
    grounded_in = rest_nest("groundedIn", rest_skill_provenance_source)
  )),
  steps = rest_nest("steps", list(
    step_id = "stepId",
    name = "name",
    kind = "kind",
    tool = "tool",
    completion_criterion = "completionCriterion",
    grounded_in = rest_nest("groundedIn", rest_skill_provenance_source)
  ))
)

rest_skill_stale_entry <- list(
  claim_id = "claimId",
  step_id = "stepId",
  missing_sources = "missingSources",
  changed_sources = "changedSources"
)

rest_skill_drift_report <- list(
  skill_version_id = "skillVersionId",
  status = "status",
  total_claims = "totalClaims",
  stale_claims = rest_nest("staleClaims", rest_skill_stale_entry),
  total_steps = "totalSteps",
  stale_steps = rest_nest("staleSteps", rest_skill_stale_entry),
  contradicted_steps = rest_nest("contradictedSteps", list(
    step_id = "stepId", expect_status = "expectStatus", live_status = "liveStatus"))
)

rest_skill_overlap_group <- list(
  skill_ids = "skillIds",
  skill_names = "skillNames",
  shared_source_count = "sharedSourceCount",
  sample_sources = rest_nest("sampleSources", list(source_id = "sourceId", source_label = "sourceLabel")),
  overlap_ratio = "overlapRatio"
)

rest_skill_governance <- list(
  ungrounded_steps = rest_nest("ungroundedSteps", list(
    skill_id = "skillId", skill_name = "skillName", step_id = "stepId", step_name = "stepName")),
  missing_validation = rest_nest("missingValidation", list(skill_id = "skillId", skill_name = "skillName")),
  reuse_candidates = rest_nest("reuseCandidates", rest_skill_overlap_group),
  duplicate_skills = rest_nest("duplicateSkills", rest_skill_overlap_group),
  drifted = rest_nest("drifted", list(skill_id = "skillId", skill_name = "skillName", stale_claims = "staleClaims"))
)

rest_skill_edit <- list(
  ops = rest_nest("ops", list(
    op = "op", step_id = "stepId", position = "position", kind = "kind", criterion = "criterion")),
  version = "version"
)

rest_skill_edit_preview <- list(
  valid = "valid",
  errors = "errors",
  steps = rest_nest("steps", list(
    id = "id",
    kind = "kind",
    position = "position",
    depends_on = "dependsOn",
    branch_type = "branchType",
    completion_criterion = "completionCriterion"
  ))
)

rest_workspace <- list(
  id = "id",
  name = "name",
  status = "status",
  status_message = "statusMessage",
  role = "role",
  db_mode = "dbMode",
  plan = "plan",
  created_at = "createdAt",
  delete_at = "deleteAt",
  managed_db_inactivity_days = "managedDbInactivityDays"
)

rest_provision <- list(status = "status", adopted = "adopted", retry = "retry", message = "message")

rest_archive <- list(id = "id", created_at = "createdAt", expires_at = "expiresAt", nodes = "nodes",
                     relationships = "relationships")

rest_member <- list(id = "id", email = "email", name = "name", role = "role", joined_at = "joinedAt")

rest_invitation <- list(
  id = "id",
  workspace_id = "workspaceId",
  workspace_name = "workspaceName",
  email = "email",
  invitee_user_id = "inviteeUserId",
  role = "role",
  status = "status",
  invited_by = "invitedBy",
  invited_by_name = "invitedByName",
  created_at = "createdAt",
  expires_at = "expiresAt"
)

rest_connection <- list(uri = "uri", database = "database", username = "username", password = "password")

rest_database_config <- list(
  mode = "mode",
  connection = rest_nest("connection", rest_connection),
  connections = rest_nest("connections", list(rw = rest_nest("rw", rest_connection)))
)

rest_connection_input <- list(uri = "uri", username = "username", password = "password", database = "database")

rest_resolution_config <- list(
  enabled = "enabled",
  auto_merge_threshold = "auto_merge_threshold",
  review_threshold = "review_threshold",
  embedding_weight = "embedding_weight",
  fuzzy_weight = "fuzzy_weight",
  fuzzy_min_score = "fuzzy_min_score",
  semantic_min_score = "semantic_min_score",
  top_k = "top_k",
  type_strict = "type_strict",
  coref_merge = "coref_merge",
  vector_overfetch = "vector_overfetch"
)

rest_relations_config_input <- list(
  enabled = "enabled",
  allowed_types = "allowed_types",
  fallback_type = "fallback_type",
  min_confidence = "min_confidence",
  custom_descriptions = "custom_descriptions"
)

rest_relations_config <- c(rest_relations_config_input, list(
  ontology_types = "ontology_types",
  effective_allowed_types = "effective_allowed_types"
))

rest_absent <- function(v) is.null(v) || (is.character(v) && nchar(v) == 0)

# NAMS invites by exactly one of an email and a user id.
rest_one_invitee <- function(params) {
  given <- sum(!vapply(c("email", "user_id"), function(p) rest_absent(params[[p]]), logical(1)))
  if (given == 1L) NULL else "exactly one of 'email' and 'user_id'"
}

# NAMS walks a depth from 1 to 3.
rest_served_depth <- function(params) {
  if (!is.null(params$depth) && (params$depth < 1L || params$depth > 3L)) "'depth' from 1 to 3" else NULL
}

# NAMS gives an API key or a workspace a lifetime from 5 to 1440 whole minutes.
rest_served_minutes <- function(name) {
  function(params) {
    minutes <- params[[name]]
    served <- is.null(minutes) || (is.numeric(minutes) && isTRUE(minutes %in% 5:1440))
    if (served) NULL else paste0("'", name, "' from 5 to 1440")
  }
}

# NAMS switches to an external database only with its connection.
rest_external_connection <- function(params) {
  if (identical(params$mode, "external") && is.null(params$connection)) "'connection' for an external database" else NULL
}

# The first required param of `route` that `params` leave absent or empty, or NULL.
rest_missing_param <- function(route, params) {
  for (param in route$required) if (rest_absent(params[[param]])) return(param)
  NULL
}

# The route that serves `params`: the unscoped one when they fill no path param.
rest_scoped <- function(route, params) {
  if (is.null(route$unscoped)) return(route)
  if (any(!vapply(route$unscoped_params, function(p) rest_absent(params[[p]]), logical(1)))) {
    return(route$unscoped)
  }
  fills <- any(!vapply(names(route$path_params), function(p) rest_absent(params[[p]]), logical(1)))
  if (fills) route else route$unscoped
}

# NAMS has no name in a merge. The entity it returns is the one that remains,
# which may not be the target: the PUT names that one.
rest_name_the_entity_that_remains <- function(params, entity) {
  if (is.null(params$canonical_name)) return(NULL)
  list(method = "update_entity", params = list(entity_id = entity$id, name = params$canonical_name))
}

rest_routes <- list(
  setup = list(kind = "noop"),
  teardown = list(kind = "noop"),
  # NAMS starts delete batches for 30 s and answers within its 55 s deadline.
  clear_all_data = rest_route("DELETE", "/memory/all", result = rest_object(list(status = "status")),
    min_timeout = 60),
  delete_user_memory = rest_route("DELETE", "/memory",
    query = list(user_id = "userId"),
    result = rest_object(list(
      user_id = "userId",
      status = "status",
      deleted = rest_nest("deleted", rest_user_memory_counts)
    )),
    min_timeout = 60),

  # Short-term: the bridge's session id is the conversation id.
  add_message = rest_route("POST", "/conversations/{id}/messages",
    path_params = list(session_id = "id"),
    body = rest_message_input,
    result = rest_object(rest_message)),
  get_conversation = rest_route("GET", "/conversations/{id}/messages",
    path_params = list(session_id = "id"),
    query = list(limit = "limit"),
    result = rest_conversation_messages),
  list_sessions = rest_route("GET", "/conversations",
    query = list(limit = "limit"),
    result = rest_list_of("conversations", rest_session)),
  search_messages = rest_route("POST", "/conversations/{id}/search",
    path_params = list(session_id = "id"),
    body = list(query = "query", limit = "limit"),
    result = rest_messages_at_or_above_threshold,
    unscoped_params = "user_id",
    unscoped = rest_route("POST", "/messages/search",
      body = list(query = "query", limit = "limit", session_id = "conversationId", user_id = "userId"),
      result = rest_messages_at_or_above_threshold)),
  clear_session = rest_route("DELETE", "/conversations/{id}",
    path_params = list(session_id = "id")),
  delete_message = list(kind = "unsupported"),

  # Long-term
  add_entity = rest_route("POST", "/entities",
    body = rest_new_entity,
    # A merged answer is id, resolution, merged_into and confidence.
    result = rest_object(c(rest_entity, list(resolution = "resolution", merged_into = "merged_into")))),
  bulk_add_entities = rest_route("POST", "/entities/bulk",
    body = list(entities = rest_nest("entities", rest_new_entity)),
    result = rest_object(list(
      created = "created", merged = "merged", review_pending = "review_pending", failed = "failed",
      results = rest_nest("results", list(index = "index", name = "name", type = "type", id = "id",
                                          resolution = "resolution", merged_into = "merged_into",
                                          duplicate_of = "duplicate_of", user_id = "userId", error = "error"))))),
  search_entities = rest_route("POST", "/entities/search",
    body = list(query = "query", limit = "limit", type = "type", user_id = "userId"),
    result = rest_list_of("entities", rest_entity)),
  get_entity_by_name = rest_route("GET", "/entities/by-name",
    query = list(name = "name", type = "type", user_id = "userId"),
    result = rest_best_match),
  add_relationship = rest_route("POST", "/relationships",
    body = list(source_id = "sourceId", target_id = "targetId", relationship_type = "relationshipType",
                confidence = "confidence", properties = "properties", user_id = "userId"),
    result = rest_object(rest_relationship)),
  bulk_add_relationships = rest_route("POST", "/relationships/bulk",
    body = list(relationships = rest_nest("relationships", rest_new_relationship)),
    result = rest_object(list(
      created = "created", reasserted = "reasserted", failed = "failed",
      results = rest_nest("results", c(list(index = "index"), rest_relationship, list(error = "error")))))),
  count_entities = rest_route("GET", "/entities/count",
    query = list(user_id = "userId"),
    result = rest_object(list(count = "count"))),
  expand_graph = rest_route("POST", "/graph/expand",
    body = list(node_id = "nodeId", loaded_ids = "loadedIds", depth = "depth", user_id = "userId"),
    result = rest_expanded_graph,
    invalid = rest_served_depth),
  add_preference = list(kind = "unsupported"),
  add_fact = list(kind = "unsupported"),
  search_preferences = list(kind = "unsupported"),
  get_related_entities = rest_route("GET", "/entities/{id}/related",
    path_params = list(entity_id = "id"),
    query = list(depth = "depth", relationship_type = "relationshipType", limit = "limit", user_id = "userId"),
    result = rest_object(list(entities = rest_nest("entities", rest_related_entity), truncated = "truncated")),
    invalid = rest_served_depth),

  # Reasoning
  start_trace = rest_route("POST", "/reasoning/traces",
    body = list(
      session_id = "conversationId",
      task = "task",
      metadata = "metadata",
      triggered_by_message_id = "triggeredByMessageId"
    ),
    result = rest_object(rest_trace)),
  add_step = rest_route("POST", "/reasoning/steps",
    body = list(trace_id = "traceId", thought = "reasoning", action = "actionTaken", observation = "result"),
    required = c("thought", "action"),
    result = rest_object(rest_trace_step)),
  record_tool_call = rest_route("POST", "/reasoning/tool-calls",
    body = list(
      step_id = "stepId",
      tool_name = "toolName",
      arguments = rest_json_text("input"),
      result = rest_json_text("output"),
      status = "status",
      duration_ms = "durationMs",
      error = "error",
      message_id = "messageId",
      touched_entity_ids = "touchedEntityIds"
    ),
    result = rest_object(rest_tool_call)),
  complete_trace = rest_route("POST", "/reasoning/traces/{traceId}/complete",
    path_params = list(trace_id = "traceId"),
    body = list(
      outcome = "outcome",
      success = "success",
      error_kind = "errorKind",
      metrics = "metrics",
      related_entity_ids = "relatedEntityIds"
    ),
    result = rest_object(rest_trace)),
  get_trace_with_steps = rest_route("GET", "/reasoning/traces/{traceId}",
    path_params = list(trace_id = "traceId"),
    result = rest_object(rest_trace_with_steps),
    not_found_is_null = TRUE),
  list_traces = rest_route("GET", "/reasoning/traces",
    query = list(session_id = "conversationId", limit = "limit", offset = "offset", user_id = "userId"),
    result = rest_object(list(traces = rest_nest("traces", rest_trace_with_steps), has_more = "hasMore"))),
  get_tool_stats = rest_route("GET", "/reasoning/tools/stats",
    query = list(tool_name = "toolName"),
    result = rest_list_of("tools", rest_tool_stats)),
  get_similar_traces = rest_route("POST", "/reasoning/traces/similar",
    body = list(
      task = "query",
      limit = "limit",
      success_only = "successOnly",
      min_score = "minScore",
      session_id = "conversationId",
      user_id = "userId"
    ),
    result = rest_list_of("traces", rest_trace_with_steps)),
  search_steps = rest_route("POST", "/reasoning/steps/search",
    body = list(query = "query", limit = "limit", success_only = "successOnly", min_score = "minScore",
                user_id = "userId"),
    result = rest_step_matches),
  link_trace_to_message = rest_route("PUT", "/reasoning/traces/{traceId}/message",
    path_params = list(trace_id = "traceId"),
    body = list(message_id = "messageId")),

  # ---- Hosted-native ---------------------------------------------------------
  create_conversation = rest_route("POST", "/conversations",
    body = list(user_id = "userId", metadata = "metadata"),
    result = rest_object(rest_conversation)),
  list_conversations = rest_route("GET", "/conversations",
    query = list(limit = "limit", cursor = "cursor", user_id = "userId"),
    result = rest_conversation_page),
  get_conversation_metadata = rest_route("GET", "/conversations/{id}",
    path_params = list(conversation_id = "id"),
    result = rest_object(rest_conversation)),
  delete_conversation = rest_route("DELETE", "/conversations/{id}",
    path_params = list(conversation_id = "id"),
    query = list(purge = "purge"),
    result = rest_object(list(purged = rest_nest("purged", rest_purge_counts)))),
  get_extraction_status = rest_route("GET", "/conversations/{id}/extraction-status",
    path_params = list(conversation_id = "id"),
    result = rest_object(list(
      messages = rest_nest("messages", rest_message_extraction),
      summary = "summary"
    ))),
  get_context = rest_route("GET", "/conversations/{id}/context",
    path_params = list(conversation_id = "id"),
    result = rest_object(list(
      reflections = rest_nest("reflections", rest_reflection),
      observations = rest_nest("observations", rest_observation),
      recent_messages = rest_nest("recentMessages", rest_message)
    ))),
  bulk_add_messages = rest_route("POST", "/conversations/{id}/messages/bulk",
    path_params = list(conversation_id = "id"),
    body = list(messages = rest_nest("messages", rest_message_input)),
    result = rest_list_of("messages", rest_message)),
  get_observations = rest_route("GET", "/conversations/{id}/observations",
    path_params = list(conversation_id = "id"),
    query = list(limit = "limit"),
    result = rest_list_of("observations", rest_observation)),
  get_reflections = rest_route("GET", "/conversations/{id}/reflections",
    path_params = list(conversation_id = "id"),
    result = rest_list_of("reflections", rest_reflection)),
  list_entities = rest_route("GET", "/entities",
    query = list(type = "type", limit = "limit", user_id = "userId", sort = "sort", order = "order",
                 cursor = "cursor", from = "from", to = "to"),
    result = rest_entity_page),
  get_entity = rest_route("GET", "/entities/{id}",
    path_params = list(entity_id = "id"),
    query = list(user_id = "userId"),
    result = rest_object(rest_entity)),
  update_entity = rest_route("PUT", "/entities/{id}",
    path_params = list(entity_id = "id"),
    body = list(name = "name", description = "description"),
    result = rest_object_of("entity", rest_entity)),
  delete_entity = rest_route("DELETE", "/entities/{id}",
    path_params = list(entity_id = "id")),
  set_entity_feedback = rest_route("PUT", "/entities/{id}/feedback",
    path_params = list(entity_id = "id"),
    body = list(user_score = "userScore", confirmed = "confirmed"),
    result = rest_object(list(id = "id", updated = "updated"))),
  get_entity_history = rest_route("GET", "/entities/{id}/history",
    path_params = list(entity_id = "id"),
    query = list(user_id = "userId"),
    result = rest_object(list(
      entity_id = "entityId",
      mentions = rest_nest("mentions", list(
        conversation_id = "conversationId",
        message_id = "messageId",
        content = "content",
        timestamp = "createdAt"
      ))
    ))),
  merge_duplicate_entities = rest_route("POST", "/entities/{id}/merge",
    path_params = list(source_id = "id"),
    body = list(target_id = "targetId"),
    result = rest_object_of("entity", rest_entity),
    followed_by = rest_name_the_entity_that_remains),
  merge_entities = rest_route("POST", "/entities/{id}/merge",
    path_params = list(source_id = "id"),
    body = list(target_id = "targetId"),
    result = rest_object(list(source_id = "sourceId", target_id = "targetId", status = "status"))),
  get_entity_graph = rest_route("GET", "/entities/graph",
    query = list(limit = "limit", user_id = "userId", type = "type", from = "from", to = "to"),
    result = rest_object(list(nodes = rest_nest("nodes", rest_named_entity),
                              edges = rest_nest("edges", rest_graph_edge),
                              truncated = "truncated"))),
  explain_step = rest_route("GET", "/reasoning/explain/{stepId}",
    path_params = list(step_id = "stepId"),
    result = rest_object(c(rest_step, list(
      tool_calls = rest_nest("toolCalls", rest_tool_call),
      influenced_entities = rest_nest("influencedEntities", rest_named_entity)
    )))),
  get_trace_by_conversation = rest_route("GET", "/reasoning/trace/{conversationId}",
    path_params = list(conversation_id = "conversationId"),
    result = rest_object(list(
      conversation_id = "conversationId",
      steps = rest_nest("steps", rest_conversation_step),
      tool_calls = rest_nest("toolCalls", rest_tool_call)
    ))),
  get_entity_provenance = rest_route("GET", "/reasoning/provenance/{entityId}",
    path_params = list(entity_id = "entityId"),
    result = rest_object(list(entity_id = "entityId", steps = rest_nest("steps", rest_step)))),
  record_step = rest_route("POST", "/reasoning/steps",
    body = list(
      conversation_id = "conversationId",
      trace_id = "traceId",
      reasoning = "reasoning",
      action_taken = "actionTaken",
      result = "result",
      metadata = "metadata"
    ),
    result = rest_object(rest_conversation_step)),
  list_steps = rest_route("GET", "/reasoning/steps",
    query = list(conversation_id = "conversation_id"),
    result = rest_list_of("steps", rest_conversation_step)),
  cypher_query = rest_route("POST", "/query",
    body = list(cypher = "cypher", params = "params", offset = "offset"),
    result = rest_object(list(columns = "columns", rows = "rows", stats = "stats", offset = "offset",
                              has_more = "hasMore", next_offset = "nextOffset"))),

  # Auth: each key is returned as NAMS sends it.
  list_api_keys = rest_route("GET", "/auth/api-keys", result = rest_api_key_list,
    account_level = TRUE),
  create_api_key = rest_route("POST", "/auth/api-keys",
    body = list(label = "label", category = "category", workspace_id = "workspaceId",
      allow_provision = "allowProvision", expires_in_minutes = "expiresInMinutes"),
    invalid = rest_served_minutes("expires_in_minutes"),
    result = rest_api_key, account_level = TRUE),
  revoke_api_key = rest_route("DELETE", "/auth/api-keys/{id}",
    path_params = list(key_id = "id"), account_level = TRUE),
  rotate_api_key = rest_route("POST", "/auth/api-keys/{id}/rotate",
    path_params = list(key_id = "id"),
    result = rest_api_key, account_level = TRUE),
  reveal_api_key = rest_route("GET", "/auth/api-keys/{id}/reveal",
    path_params = list(key_id = "id"),
    result = rest_api_key, account_level = TRUE),
  refresh_access_token = rest_route("POST", "/auth/refresh",
    body = list(refresh_token = "refresh_token"),
    result = rest_object(list(access_token = "token", refresh_token = "refresh_token")),
    account_level = TRUE),

  # Skills: the pinned spec declares no response fields, so a route returns
  # the NAMS body as it is.
  get_skill_capabilities = rest_route("GET", "/skills/capabilities",
    result = rest_object(rest_skill_capabilities)),
  generate_skill = rest_route("POST", "/skills/generate",
    body = list(scope = rest_nest("scope", rest_skill_scope), name_hint = "nameHint",
      skill_id = "skillId", procedure_format = "procedureFormat"),
    result = rest_object(c(rest_skill_run_started, list(deduplicated = "deduplicated")))),
  get_skill_run = rest_route("GET", "/skills/runs/{id}", path_params = list(run_id = "id"),
    result = rest_object(rest_skill_run)),
  list_skills = rest_route("GET", "/skills", result = rest_list_of("skills", rest_skill_summary)),
  get_skill = rest_route("GET", "/skills/{id}", path_params = list(skill_id = "id"),
    result = rest_object(rest_skill_detail)),
  review_skill = rest_route("POST", "/skills/{id}/review",
    path_params = list(skill_id = "id"),
    body = list(decision = "decision", feedback = "feedback"),
    result = rest_object(list(review_status = "reviewStatus", skill_id = "skillId"))),
  publish_skill = rest_route("POST", "/skills/{id}/publish", path_params = list(skill_id = "id"),
    result = rest_object(list(status = "status", skill_id = "skillId", attested = "attested"))),
  delete_skill = rest_route("DELETE", "/skills/{id}", path_params = list(skill_id = "id"),
    result = rest_object(list(status = "status", skill_id = "skillId"))),
  list_published_skills = rest_route("GET", "/skills/published", result = rest_object(rest_published_skills)),
  download_skill = rest_route("GET", "/skills/{id}/download",
    path_params = list(skill_id = "id"), query = list(version = "version"), binary = TRUE),
  verify_skill = rest_route("GET", "/skills/{id}/verify",
    path_params = list(skill_id = "id"), query = list(version = "version"),
    result = rest_object(rest_skill_verification)),
  explain_skill_provenance = rest_route("GET", "/skills/{id}/explain-provenance",
    path_params = list(skill_id = "id"), query = list(version = "version"),
    result = rest_object(rest_skill_provenance)),
  get_skill_drift = rest_route("GET", "/skills/{id}/drift",
    path_params = list(skill_id = "id"), query = list(version = "version"),
    result = rest_object(rest_skill_drift_report)),
  get_skill_governance = rest_route("GET", "/skills/governance", result = rest_object(rest_skill_governance)),
  preview_skill_edit = rest_route("POST", "/skills/{id}/edit", path_params = list(skill_id = "id"),
    body = rest_skill_edit, result = rest_object(rest_skill_edit_preview)),
  commit_skill_edit = rest_route("POST", "/skills/{id}/edit/commit", path_params = list(skill_id = "id"),
    body = rest_skill_edit, result = rest_object(rest_skill_run_started)),
  extract_skill_subprocedure = rest_route("POST", "/skills/{id}/extract-subprocedure",
    path_params = list(skill_id = "id"), body = list(step_ids = "stepIds", name = "name"),
    result = rest_object(c(rest_skill_run_started, list(compose_step_ids = "composeStepIds")))),

  # Ontologies
  list_ontologies = rest_route("GET", "/ontologies",
    result = rest_list_of("ontologies", list(id = "id", name = "name", display_name = "display_name",
      description = "description", emoji = "emoji", tagline = "tagline", is_system = "is_system",
      current_revision = "current_revision", is_active = "is_active"))),
  get_ontology_version = rest_route("GET", "/ontologies/{id}/versions/{revision}",
    path_params = list(ontology_id = "id", revision = "revision"),
    result = rest_ontology_version_with_document),
  get_ontology = rest_route("GET", "/ontologies/{id}",
    path_params = list(ontology_id = "id"),
    result = rest_ontology_detail),
  get_active_ontology = rest_route("GET", "/ontologies/active", result = rest_active_ontology),
  clone_ontology = rest_route("POST", "/ontologies/{id}/clone",
    path_params = list(template_name = "id"),
    result = rest_ontology_version),
  create_ontology = rest_route("POST", "/ontologies",
    body = rest_ontology_revision_body,
    result = rest_ontology_version),
  update_ontology = rest_route("PUT", "/ontologies/{id}",
    path_params = list(ontology_id = "id"),
    body = rest_ontology_revision_body,
    result = rest_ontology_version),
  activate_ontology = rest_route("POST", "/ontologies/active",
    body = list(version_id = "version_id"),
    result = rest_ontology_version),
  delete_ontology = rest_route("DELETE", "/ontologies/{id}",
    path_params = list(ontology_id = "id")),
  import_ontology = rest_route("POST", "/ontologies/import",
    body = list(content = "content", url = "url", format = "format"),
    result = rest_object(list(
      document = rest_nest("ontology", rest_ontology_document),
      warnings = rest_nest("warnings", list(code = "code", message = "message", path = "path")),
      detected_format = "detected_format",
      suggested_name = "suggested_name"))),
  diff_ontology = rest_route("GET", "/ontologies/{id}/diff",
    path_params = list(ontology_id = "id"),
    query = list(from_revision = "from", to_revision = "to"),
    result = rest_object(list(
      from_revision = "from_revision",
      to_revision = "to_revision",
      entity_types = rest_nest("entity_types", list(
        added = rest_nest("added", rest_ontology_entity_type),
        removed = rest_nest("removed", rest_ontology_entity_type),
        modified = rest_nest("modified", list(label = "label", fields = "fields")),
        renamed = rest_nest("renamed", rest_from_to))),
      relationships = rest_nest("relationships", list(
        added = rest_nest("added", rest_ontology_relationship),
        removed = rest_nest("removed", rest_ontology_relationship))),
      mode_change = rest_nest("mode_change", rest_from_to)))),
  migrate_ontology = rest_route("POST", "/ontologies/{id}/migrate",
    path_params = list(ontology_id = "id"),
    body = list(spec = rest_nest("spec", rest_migration_spec)),
    result = rest_object(rest_migration_job)),
  get_ontology_migration = rest_route("GET", "/ontologies/migrations/{job_id}",
    path_params = list(job_id = "job_id"),
    result = rest_object(rest_migration_job)),
  list_pending_types = rest_route("GET", "/ontologies/{id}/pending-types",
    path_params = list(ontology_id = "id"),
    result = rest_list_of("pending_types", rest_pending_type),
    unscoped = rest_route("GET", "/ontologies/pending-types",
      result = rest_list_of("pending_types", rest_pending_type))),
  map_pending_type = rest_route("POST", "/ontologies/{id}/pending-types/{ptId}/map",
    path_params = list(ontology_id = "id", pending_type_id = "ptId"),
    body = list(target = "target"),
    result = rest_ontology_version),

  # Workspace. The routes under /users/me, and creating a workspace, act on the
  # caller rather than a workspace.
  create_workspace = rest_route("POST", "/workspaces",
    body = list(name = "name", delete_after_minutes = "deleteAfterMinutes"),
    invalid = rest_served_minutes("delete_after_minutes"),
    result = rest_object(rest_workspace), account_level = TRUE),
  list_workspaces = rest_route("GET", "/users/me/workspaces",
    result = rest_list_of("workspaces", rest_workspace), account_level = TRUE),
  get_workspace = rest_route("GET", "/workspace", result = rest_object(rest_workspace)),
  rename_workspace = rest_route("PUT", "/workspace", body = list(name = "name")),
  delete_workspace = rest_route("DELETE", "/workspace"),
  provision_workspace = rest_route("POST", "/workspace/provision",
    body = list(restore_from_archive = "restoreFromArchive"), result = rest_object(rest_provision),
    min_timeout = 60),
  reprovision_workspace = rest_route("POST", "/workspace/reprovision",
    body = list(restore_from_archive = "restoreFromArchive"), result = rest_object(rest_provision),
    min_timeout = 60),
  list_workspace_archives = rest_route("GET", "/workspace/archives",
    result = rest_list_of("archives", rest_archive)),
  list_workspace_members = rest_route("GET", "/workspace/members",
    result = rest_list_of("members", rest_member)),
  invite_workspace_member = rest_route("POST", "/workspace/members",
    body = list(email = "email", user_id = "user_id", role = "role"),
    invalid = rest_one_invitee,
    result = rest_object(list(status = "status", invitation = rest_nest("invitation", rest_invitation),
      invite_token = "invite_token", invite_url = "invite_url"))),
  remove_workspace_member = rest_route("DELETE", "/workspace/members/{userId}",
    path_params = list(user_id = "userId")),
  list_workspace_invitations = rest_route("GET", "/workspace/invitations",
    result = rest_list_of("invitations", rest_invitation)),
  revoke_workspace_invitation = rest_route("DELETE", "/workspace/invitations/{invitationId}",
    path_params = list(invitation_id = "invitationId")),
  list_my_invitations = rest_route("GET", "/users/me/invitations",
    result = rest_list_of("invitations", rest_invitation), account_level = TRUE),
  accept_invitation = rest_route("POST", "/users/me/invitations/{invitationId}/accept",
    path_params = list(invitation_id = "invitationId"),
    result = rest_object_of("invitation", rest_invitation), account_level = TRUE),
  decline_invitation = rest_route("POST", "/users/me/invitations/{invitationId}/decline",
    path_params = list(invitation_id = "invitationId"), account_level = TRUE),
  leave_workspace = rest_route("DELETE", "/users/me/workspaces/{workspaceId}",
    path_params = list(workspace_id = "workspaceId"), account_level = TRUE),
  get_workspace_database = rest_route("GET", "/workspace/database",
    result = rest_object(rest_database_config)),
  switch_workspace_database = rest_route("PUT", "/workspace/database",
    body = list(mode = "mode", connection = rest_nest("connection", rest_connection_input)),
    invalid = rest_external_connection,
    result = rest_object(list(mode = "mode", status = "status", reused = "reused", retry = "retry",
      message = "message")),
    min_timeout = 60),
  test_workspace_database_connection = rest_route("POST", "/workspace/database/test",
    body = rest_connection_input, result = rest_object(list(success = "success", error = "error"))),
  reveal_workspace_database_credentials = rest_route("GET", "/workspace/database/credentials",
    result = rest_object(rest_database_config)),
  get_resolution_config = rest_route("GET", "/workspace/resolution",
    result = rest_object(rest_resolution_config)),
  set_resolution_config = rest_route("PUT", "/workspace/resolution",
    body = rest_resolution_config, result = rest_object(rest_resolution_config)),
  get_relations_config = rest_route("GET", "/workspace/relations",
    result = rest_object(rest_relations_config)),
  set_relations_config = rest_route("PUT", "/workspace/relations",
    body = rest_relations_config_input, result = rest_object(rest_relations_config)),
  list_reviews = rest_route("GET", "/reviews",
    query = list(status = "status", band = "band", limit = "limit", offset = "offset"),
    result = rest_review_page),
  get_review_stats = rest_route("GET", "/reviews/stats", result = rest_object(rest_review_stats)),
  decide_review = rest_route("POST", "/reviews/{pairId}/decision",
    path_params = list(pair_id = "pairId"),
    body = list(source_id = "sourceId", target_id = "targetId", action = "action", merge_into = "mergeInto",
                resolved_type = "resolvedType", skip_reason = "skipReason"),
    result = rest_object(list(status = "status", source_id = "sourceId", target_id = "targetId",
                              merged_into = "mergedInto", resolved_type = "resolvedType",
                              reviewed_by = "reviewedBy"))),
  reopen_review = rest_route("POST", "/reviews/{pairId}/reopen",
    path_params = list(pair_id = "pairId"),
    body = list(source_id = "sourceId", target_id = "targetId"),
    result = rest_object(list(status = "status", source_id = "sourceId", target_id = "targetId",
                              reversed_merge = "reversedMerge")))
)
