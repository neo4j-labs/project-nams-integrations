# Entity ids go to NAMS as a JSON array, even when there is one.
id_list <- function(ids) if (is.null(ids)) NULL else as.list(as.character(ids))

# NAMS stores trace metrics as numbers, and JSON has no NaN or Inf: a value
# that is not a single finite number is refused before any request.
number_metrics <- function(method, metrics) {
  if (is.null(metrics)) return(NULL)
  metrics <- as.list(metrics)
  for (key in names(metrics)) {
    value <- metrics[[key]]
    if (!is.numeric(value) || length(value) != 1L || !is.finite(value)) {
      stop(nams_condition(sprintf('%s: metric "%s" must be a finite number', method, key), "nams_validation_error"))
    }
  }
  metrics
}

#' @title Reasoning Memory Client
#' @description Manages reasoning traces, steps, tool calls, and hosted
#'   provenance/explain views.
#' @export
ReasoningMemory <- R6::R6Class("ReasoningMemory",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    # metadata (strings only) and triggered_by_message_id, the message that
    # started the trace, are REST only: the bridge transport stops with a
    # nams_rest_only_error for either before any request.
    start_trace = function(session_id, task, metadata = NULL, triggered_by_message_id = NULL) {
      result <- private$transport$request("start_trace", list(
        session_id = session_id,
        task = task,
        metadata = string_metadata("start_trace", metadata),
        triggered_by_message_id = triggered_by_message_id
      ))
      parse_trace(result)
    },

    # On the REST transport NAMS requires a thought and an action: a step
    # without either, or with either empty, stops with a nams_validation_error
    # before any request.
    add_step = function(trace_id, thought = NULL, action = NULL, observation = NULL) {
      result <- private$transport$request("add_step", list(
        trace_id = as.character(trace_id),
        thought = thought,
        action = action,
        observation = observation
      ))
      parse_step(result)
    },

    # message_id, the message that triggered the call, and
    # touched_entity_ids, the entities it touched, are REST only, as in
    # start_trace.
    record_tool_call = function(step_id, tool_name, arguments,
                                result = NULL, status = "success",
                                duration_ms = NULL, error = NULL,
                                message_id = NULL, touched_entity_ids = NULL) {
      resp <- private$transport$request("record_tool_call", list(
        step_id = as.character(step_id),
        tool_name = tool_name,
        arguments = arguments,
        result = result,
        status = status,
        duration_ms = if (!is.null(duration_ms)) as.integer(duration_ms) else NULL,
        error = error,
        message_id = message_id,
        touched_entity_ids = id_list(touched_entity_ids)
      ))
      parse_tool_call(resp)
    },

    # error_kind, metrics (finite numbers only) and related_entity_ids,
    # recorded from the trace's last step, are REST only, as in start_trace.
    complete_trace = function(trace_id, outcome = NULL, success = NULL,
                              error_kind = NULL, metrics = NULL, related_entity_ids = NULL) {
      result <- private$transport$request("complete_trace", list(
        trace_id = as.character(trace_id),
        outcome = outcome,
        success = success,
        error_kind = error_kind,
        metrics = number_metrics("complete_trace", metrics),
        related_entity_ids = id_list(related_entity_ids)
      ))
      parse_trace(result)
    },

    get_trace_with_steps = function(trace_id) {
      result <- private$transport$request("get_trace_with_steps", list(
        trace_id = as.character(trace_id)
      ))
      if (is.null(result)) return(NULL)
      parse_trace(result)
    },

    # One page of traces, newest first, each with its steps and their tool
    # calls. On REST NAMS sends no tool output, which get_trace_with_steps
    # reads; it returns limit traces (20 by default, 100 at most) from offset
    # (REST only) and has no cursor: read the next page from offset plus the
    # traces read while has_more is TRUE. With user_id (REST only), only the
    # traces of that user's conversations.
    list_traces = function(session_id = NULL, limit = NULL, offset = NULL, user_id = NULL) {
      result <- private$transport$request("list_traces", list(
        session_id = session_id,
        limit = if (!is.null(limit)) as.integer(limit) else NULL,
        offset = if (!is.null(offset)) as.integer(offset) else NULL,
        user_id = user_param("list_traces", user_id)
      ))
      parse_trace_page(result)
    },

    get_tool_stats = function(tool_name = NULL) {
      result <- private$transport$request("get_tool_stats", list(
        tool_name = tool_name
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_tool_stats)
    },

    # min_score drops vector hits below it, 0 to 1, and session_id keeps one
    # session's traces; both are REST only, as in start_trace. With user_id
    # (REST only), only the traces of that user's conversations.
    get_similar_traces = function(task, limit = 5L, success_only = TRUE,
                                  min_score = NULL, session_id = NULL, user_id = NULL) {
      result <- private$transport$request("get_similar_traces", list(
        task = task,
        limit = as.integer(limit),
        success_only = success_only,
        min_score = min_score,
        session_id = session_id,
        user_id = user_param("get_similar_traces", user_id)
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_trace)
    },

    # Steps like the query, each with its score and its trace's task, outcome
    # and success. NAMS ranks the steps by similarity when its embedding
    # service answers, and otherwise matches the text of their thought, action
    # and observation. limit is 1 to 50 (NAMS's default is 10), and user_id
    # keeps only the steps of that user's conversations. REST only: the bridge
    # transport stops with a nams_rest_only_error before any request.
    search_steps = function(query, limit = NULL, success_only = NULL, min_score = NULL, user_id = NULL) {
      params <- list(
        query = query,
        limit = if (!is.null(limit)) as.integer(limit) else NULL,
        success_only = success_only,
        min_score = min_score,
        user_id = user_param("search_steps", user_id)
      )
      result <- private$transport$request("search_steps", params)
      if (is.null(result)) return(list())
      lapply(result, parse_step_match)
    },

    # Records the message that started a trace, for a trace started before
    # the message was known. REST only, as search_steps.
    link_trace_to_message = function(trace_id, message_id) {
      private$transport$request("link_trace_to_message", list(
        trace_id = as.character(trace_id),
        message_id = as.character(message_id)
      ))
      invisible(NULL)
    },

    # ---- Volume 5 / hosted-native ----------------------------------------

    # trace_id records the step as that trace's next step; it and metadata
    # (strings only) are REST only, as in start_trace.
    record_step = function(conversation_id, reasoning, action_taken, result = NULL,
                           trace_id = NULL, metadata = NULL) {
      resp <- private$transport$request("record_step", list(
        conversation_id = as.character(conversation_id),
        trace_id = trace_id,
        reasoning = reasoning,
        action_taken = action_taken,
        result = result,
        metadata = string_metadata("record_step", metadata)
      ))
      parse_agent_step(resp)
    },

    list_steps = function(conversation_id) {
      result <- private$transport$request("list_steps", list(
        conversation_id = as.character(conversation_id)
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_agent_step)
    },

    explain_step = function(step_id) {
      result <- private$transport$request("explain_step", list(
        step_id = as.character(step_id)
      ))
      parse_agent_step_explanation(result)
    },

    get_trace_by_conversation = function(conversation_id) {
      result <- private$transport$request("get_trace_by_conversation", list(
        conversation_id = as.character(conversation_id)
      ))
      list(
        conversation_id = result$conversation_id,
        steps = if (is.null(result$steps)) list() else lapply(result$steps, parse_agent_step),
        tool_calls = if (is.null(result$tool_calls)) list() else lapply(result$tool_calls, parse_tool_call)
      )
    },

    get_entity_provenance = function(entity_id) {
      result <- private$transport$request("get_entity_provenance", list(
        entity_id = as.character(entity_id)
      ))
      # Hosted REST returns the chain under `provenance`; bridge / older
      # responses use `steps`. Accept either.
      raw_steps <- if (!is.null(result$steps)) result$steps else result$provenance
      list(
        entity_id = result$entity_id,
        steps = if (is.null(raw_steps)) list() else lapply(raw_steps, parse_agent_step)
      )
    }
  ),

  private = list(transport = NULL)
)
