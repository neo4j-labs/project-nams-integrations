#' @title Parse helpers for wire-format JSON responses
#' @description Read one response body, from NAMS or a bridge, into the list
#'   that the client's methods return, with snake_case field names in the
#'   order that the body sent them.
#' @param data A response body parsed by `jsonlite::fromJSON()` with
#'   `simplifyVector = FALSE`.
#' @return A named list. A page holds its items in a list, beside the
#'   page's cursor.
#' @name parse_helpers
NULL

# NAMS sends strings only, but the TCK reference bridge adds a search's
# similarity as a number: a value that is not a string is read as its JSON text.
parse_metadata <- function(metadata) {
  if (is.null(metadata)) return(NULL)
  lapply(metadata, function(value) {
    if (is.character(value) && length(value) == 1L) return(value)
    as.character(jsonlite::toJSON(value, auto_unbox = TRUE, digits = NA, null = "null"))
  })
}

#' @rdname parse_helpers
#' @export
parse_message <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    id = data$id,
    role = data$role,
    content = data$content,
    timestamp = data$timestamp %||% data$created_at,
    embedding = data$embedding,
    metadata = if (is.null(data$metadata)) list() else parse_metadata(data$metadata),
    conversation_id = data$conversation_id
  )
}

#' @rdname parse_helpers
#' @export
parse_conversation <- function(data) {
  if (is.null(data)) return(NULL)
  msgs <- if (is.null(data$messages)) list() else lapply(data$messages, parse_message)
  list(
    id = data$id,
    session_id = data$session_id %||% data$id,
    messages = msgs,
    title = data$title,
    created_at = data$created_at,
    updated_at = data$updated_at,
    workspace_id = data$workspace_id,
    user_id = data$user_id,
    metadata = parse_metadata(data$metadata),
    truncated = data$truncated
  )
}

# REST answers with a page; the bridge with the conversations alone.
#' @rdname parse_helpers
#' @export
parse_conversation_page <- function(data) {
  if (is.null(data)) return(list(conversations = list(), next_cursor = NULL))
  if (!rest_is_object(data)) return(list(conversations = lapply(data, parse_conversation), next_cursor = NULL))
  cursor <- data$next_cursor
  list(conversations = lapply(data$conversations %||% list(), parse_conversation),
       next_cursor = if (is.null(cursor) || !nzchar(cursor)) NULL else cursor)
}

# REST answers with the page and its cursor; the bridge with the entities
# alone.
#' @rdname parse_helpers
#' @export
parse_entity_page <- function(data) {
  if (is.null(data)) return(list(entities = list(), next_cursor = NULL))
  if (!rest_is_object(data)) return(list(entities = lapply(data, parse_entity), next_cursor = NULL))
  cursor <- data$next_cursor
  list(entities = lapply(data$entities %||% list(), parse_entity),
       next_cursor = if (is.null(cursor) || !nzchar(cursor)) NULL else cursor)
}

#' @rdname parse_helpers
#' @export
parse_related_entity_list <- function(data) {
  related <- function(item) c(parse_entity(item), list(hops = item$hops))
  if (is.null(data)) return(list(entities = list(), truncated = NULL))
  if (!rest_is_object(data)) return(list(entities = lapply(data, related), truncated = NULL))
  list(entities = lapply(data$entities %||% list(), related), truncated = data$truncated)
}

#' @rdname parse_helpers
#' @export
parse_session_info <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    session_id = data$session_id,
    message_count = as.integer(data$message_count %||% 0L),
    created_at = data$created_at,
    updated_at = data$updated_at
  )
}

#' @rdname parse_helpers
#' @export
parse_observation <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    id = data$id,
    conversation_id = data$conversation_id,
    content = data$content,
    window_start = data$window_start,
    window_end = data$window_end,
    source_msg_ids = data$source_msg_ids,
    created_at = data$created_at
  )
}

#' @rdname parse_helpers
#' @export
parse_reflection <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    id = data$id,
    conversation_id = data$conversation_id,
    content = data$content,
    source_obs_ids = data$source_obs_ids,
    superseded_by_id = data$superseded_by_id,
    created_at = data$created_at
  )
}

#' @rdname parse_helpers
#' @export
parse_context <- function(data) {
  if (is.null(data)) return(list(reflections = list(), observations = list(), recent_messages = list()))
  list(
    reflections = if (is.null(data$reflections)) list() else lapply(data$reflections, parse_reflection),
    observations = if (is.null(data$observations)) list() else lapply(data$observations, parse_observation),
    recent_messages = if (is.null(data$recent_messages)) list() else lapply(data$recent_messages, parse_message)
  )
}

#' @rdname parse_helpers
#' @export
parse_entity <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    id = data$id,
    name = data$name,
    type = data$type,
    subtype = data$subtype,
    description = data$description,
    embedding = data$embedding,
    canonical_name = data$canonical_name,
    created_at = data$created_at,
    updated_at = data$updated_at,
    confidence = data$confidence,
    source_stage = data$source_stage,
    relationships = data$relationships,
    user_id = if (identical(data$user_id, "")) NULL else data$user_id
  )
}

#' @rdname parse_helpers
#' @export
parse_entity_history <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    entity_id = data$entity_id,
    mentions = if (is.null(data$mentions)) list() else data$mentions
  )
}

#' @rdname parse_helpers
#' @export
parse_preference <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    id = data$id,
    category = data$category,
    preference = data$preference,
    context = data$context,
    embedding = data$embedding
  )
}

#' @rdname parse_helpers
#' @export
parse_fact <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    id = data$id,
    subject = data$subject,
    predicate = data$predicate,
    object = data$object,
    embedding = data$embedding
  )
}

#' @rdname parse_helpers
#' @export
parse_relationship <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    id = data$id,
    source_id = data$source_id,
    target_id = data$target_id,
    relationship_type = data$relationship_type,
    properties = if (is.null(data$properties)) list() else data$properties,
    # The type as the caller wrote it, when NAMS stored the relationship under
    # its fallback type.
    predicate = if (identical(data$predicate, "")) NULL else data$predicate,
    confidence = data$confidence,
    # FALSE when NAMS re-asserted a relationship that already existed.
    created = data$created
  )
}

#' @rdname parse_helpers
#' @export
parse_trace <- function(data) {
  if (is.null(data)) return(NULL)
  steps <- if (is.null(data$steps)) list() else lapply(data$steps, parse_step)
  list(
    id = data$id,
    session_id = data$session_id,
    task = data$task,
    steps = steps,
    outcome = data$outcome,
    success = data$success,
    started_at = data$started_at,
    completed_at = data$completed_at,
    user_id = data$user_id,
    error_kind = data$error_kind,
    metrics = data$metrics,
    metadata = parse_metadata(data$metadata),
    score = data$score,
    updated_at = data$updated_at
  )
}

# REST answers with a page; the bridge with the traces alone.
#' @rdname parse_helpers
#' @export
parse_trace_page <- function(data) {
  if (is.null(data)) return(list(traces = list(), has_more = NULL))
  if (!rest_is_object(data)) return(list(traces = lapply(data, parse_trace), has_more = NULL))
  list(traces = lapply(data$traces %||% list(), parse_trace), has_more = data$has_more)
}

#' @rdname parse_helpers
#' @export
parse_step <- function(data) {
  if (is.null(data)) return(NULL)
  tool_calls <- if (is.null(data$tool_calls)) list() else lapply(data$tool_calls, parse_tool_call)
  list(
    id = data$id,
    trace_id = data$trace_id,
    step_number = as.integer(data$step_number %||% 0L),
    thought = data$thought,
    action = data$action,
    observation = data$observation,
    tool_calls = tool_calls,
    session_id = data$session_id,
    metadata = parse_metadata(data$metadata),
    created_at = data$created_at
  )
}

#' @rdname parse_helpers
#' @export
parse_agent_step <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    id = data$id,
    conversation_id = data$conversation_id,
    reasoning = data$reasoning,
    action_taken = data$action_taken,
    result = data$result,
    created_at = data$created_at,
    trace_id = data$trace_id,
    step_number = if (!is.null(data$step_number)) as.integer(data$step_number) else NULL
  )
}

# A step that search_steps found, with its score and its trace's task, outcome
# and success; NULL for a text match and for a step recorded without a trace.
#' @rdname parse_helpers
#' @export
parse_step_match <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    step = parse_step(data$step),
    score = data$score,
    task = data$task,
    outcome = data$outcome,
    success = data$success
  )
}

#' @rdname parse_helpers
#' @export
parse_agent_step_explanation <- function(data) {
  if (is.null(data)) return(NULL)
  base <- parse_agent_step(data)
  base$tool_calls <- if (is.null(data$tool_calls)) list() else lapply(data$tool_calls, parse_tool_call)
  base$influenced_entities <- if (is.null(data$influenced_entities)) list() else lapply(data$influenced_entities, parse_entity)
  base
}

#' @rdname parse_helpers
#' @export
parse_tool_call <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    id = data$id,
    tool_name = data$tool_name,
    arguments = if (is.null(data$arguments)) list() else data$arguments,
    result = data$result,
    status = data$status,
    duration_ms = if (!is.null(data$duration_ms)) as.integer(data$duration_ms) else NULL,
    error = data$error,
    input = data$input,
    output = data$output,
    created_at = data$created_at
  )
}

#' @rdname parse_helpers
#' @export
parse_tool_stats <- function(data) {
  if (is.null(data)) return(NULL)
  list(
    name = data$name,
    total_calls = as.integer(data$total_calls %||% 0L),
    successful_calls = as.integer(data$successful_calls %||% 0L),
    failed_calls = as.integer(data$failed_calls %||% 0L),
    success_rate = as.double(data$success_rate %||% 0),
    avg_duration_ms = if (!is.null(data$avg_duration_ms)) as.double(data$avg_duration_ms) else NULL,
    last_used_at = data$last_used_at
  )
}

`%||%` <- function(x, y) if (is.null(x)) y else x
