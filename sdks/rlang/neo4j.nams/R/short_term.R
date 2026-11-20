# Metadata holds strings only, as NAMS stores it: a value that is not a single
# string is refused before any request.
string_metadata <- function(method, metadata) {
  for (key in names(metadata)) {
    value <- metadata[[key]]
    if (!is.character(value) || length(value) != 1L || is.na(value)) {
      stop(nams_condition(sprintf('%s: metadata "%s" must be a string', method, key), "nams_validation_error"))
    }
  }
  metadata
}

#' @title Short-Term Memory Client
#' @description Manages conversation history: messages, sessions, search.
#' @export
ShortTermMemory <- R6::R6Class("ShortTermMemory",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    add_message = function(session_id, role, content, metadata = NULL) {
      result <- private$transport$request("add_message", list(
        session_id = session_id,
        role = role,
        content = content,
        metadata = string_metadata("add_message", metadata)
      ))
      parse_message(result)
    },

    get_conversation = function(session_id, limit = NULL) {
      result <- private$transport$request("get_conversation", list(
        session_id = session_id,
        limit = if (!is.null(limit)) as.integer(limit) else NULL
      ))
      parse_conversation(result)
    },

    # With user_id (REST only), only the conversations created with that user
    # are searched.
    search_messages = function(query, session_id = NULL, limit = 10L, threshold = NULL, user_id = NULL) {
      result <- private$transport$request("search_messages", list(
        query = query,
        session_id = session_id,
        limit = as.integer(limit),
        threshold = threshold,
        user_id = user_param("search_messages", user_id)
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_message)
    },

    list_sessions = function(limit = 100L) {
      result <- private$transport$request("list_sessions", list(
        limit = as.integer(limit)
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_session_info)
    },

    delete_message = function(message_id) {
      result <- private$transport$request("delete_message", list(
        message_id = as.character(message_id)
      ))
      isTRUE(result$deleted)
    },

    clear_session = function(session_id) {
      private$transport$request("clear_session", list(session_id = session_id))
      invisible(NULL)
    },

    # ---- Volume 5 / hosted-native ----------------------------------------

    create_conversation = function(user_id, metadata = NULL) {
      result <- private$transport$request("create_conversation", list(
        user_id = user_id,
        metadata = string_metadata("create_conversation", metadata)
      ))
      parse_conversation(result)
    },

    # One page of conversations, newest first: 50 by default, 200 at most.
    # Pass the page's next_cursor as cursor (REST only) to read the next one.
    # With user_id (REST only), only the conversations created with that user.
    list_conversations = function(limit = NULL, cursor = NULL, user_id = NULL) {
      result <- private$transport$request("list_conversations", list(
        limit = if (!is.null(limit)) as.integer(limit) else NULL,
        cursor = cursor,
        user_id = user_param("list_conversations", user_id)
      ))
      parse_conversation_page(result)
    },

    get_conversation_metadata = function(conversation_id) {
      result <- private$transport$request("get_conversation_metadata", list(
        conversation_id = as.character(conversation_id)
      ))
      parse_conversation(result)
    },

    # The entities extracted from the conversation stay unless purge =
    # "extracted" asks for their removal; only the delete that removes the
    # conversation can purge. The purge is REST-only.
    delete_conversation = function(conversation_id, purge = NULL) {
      result <- private$transport$request("delete_conversation", list(
        conversation_id = as.character(conversation_id),
        purge = purge
      ))
      invisible(if (rest_is_object(result) && !is.null(result$purged)) list(purged = result$purged) else list())
    },

    # Where entity extraction stands for each of the conversation's messages,
    # oldest first: each message's status is pending, processing, done, error
    # or skipped. A conversation that does not exist has no messages. The
    # bridge transport stops with a nams_rest_only_error.
    get_extraction_status = function(conversation_id) {
      result <- private$transport$request("get_extraction_status", list(
        conversation_id = as.character(conversation_id)
      ))
      list(messages = result$messages %||% list(), summary = result$summary %||% list())
    },

    get_context = function(conversation_id) {
      result <- private$transport$request("get_context", list(
        conversation_id = as.character(conversation_id)
      ))
      parse_context(result)
    },

    bulk_add_messages = function(conversation_id, messages) {
      if (length(messages) > 100) stop("bulk_add_messages: max 100 messages")
      for (message in messages) string_metadata("bulk_add_messages", message$metadata)
      result <- private$transport$request("bulk_add_messages", list(
        conversation_id = as.character(conversation_id),
        messages = messages
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_message)
    },

    get_observations = function(conversation_id, limit = NULL) {
      result <- private$transport$request("get_observations", list(
        conversation_id = as.character(conversation_id),
        limit = if (!is.null(limit)) as.integer(limit) else NULL
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_observation)
    },

    get_reflections = function(conversation_id) {
      result <- private$transport$request("get_reflections", list(
        conversation_id = as.character(conversation_id)
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_reflection)
    }
  ),

  private = list(transport = NULL)
)
