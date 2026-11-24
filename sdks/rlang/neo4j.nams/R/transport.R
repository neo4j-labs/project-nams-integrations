# Methods of the hosted REST API that the TCK bridge protocol has no method for.
bridge_rest_only <- c("list_api_keys", "create_api_key", "revoke_api_key", "rotate_api_key",
  "reveal_api_key", "refresh_access_token", "delete_user_memory", "get_extraction_status",
  "expand_graph", "bulk_add_entities", "bulk_add_relationships", "count_entities",
  "get_skill_capabilities", "generate_skill", "get_skill_run", "list_skills", "get_skill",
  "review_skill", "publish_skill", "delete_skill", "list_published_skills", "download_skill",
  "verify_skill", "explain_skill_provenance", "get_skill_drift", "get_skill_governance",
  "preview_skill_edit", "commit_skill_edit", "extract_skill_subprocedure",
  "list_ontologies", "get_ontology", "get_ontology_version", "get_active_ontology", "clone_ontology",
  "create_ontology", "update_ontology", "activate_ontology", "delete_ontology", "import_ontology",
  "diff_ontology", "migrate_ontology", "get_ontology_migration", "list_pending_types", "map_pending_type",
  "search_steps", "link_trace_to_message",
  "create_workspace", "list_workspaces", "get_workspace", "rename_workspace", "delete_workspace",
  "provision_workspace", "reprovision_workspace", "list_workspace_archives", "list_workspace_members",
  "invite_workspace_member", "remove_workspace_member", "list_workspace_invitations",
  "revoke_workspace_invitation", "list_my_invitations", "accept_invitation", "decline_invitation",
  "leave_workspace", "get_workspace_database", "switch_workspace_database",
  "test_workspace_database_connection", "reveal_workspace_database_credentials", "get_resolution_config",
  "set_resolution_config", "get_relations_config", "set_relations_config",
  "list_reviews", "get_review_stats", "decide_review", "reopen_review")

# Params that only NAMS takes: the TCK bridge protocol has no field for them in
# these methods.
bridge_rest_only_params <- list(
  list_conversations = "cursor",
  delete_conversation = "purge",
  add_entity = "properties",
  search_entities = "type",
  get_entity_by_name = "type",
  get_related_entities = "limit",
  list_entities = c("sort", "order", "cursor", "from", "to"),
  get_entity_graph = c("limit", "type", "from", "to"),
  add_relationship = "confidence",
  start_trace = c("metadata", "triggered_by_message_id"),
  record_step = c("trace_id", "metadata"),
  record_tool_call = c("message_id", "touched_entity_ids"),
  complete_trace = c("error_kind", "metrics", "related_entity_ids"),
  list_traces = "offset",
  get_similar_traces = c("min_score", "session_id"),
  cypher_query = "offset"
)

# The only bridge method that the TCK bridge protocol gives a user.
bridge_takes_user <- "create_conversation"

#' @title BridgeTransport — TCK bridge protocol HTTP transport
#'
#' @description
#' Sends bridge-style requests (`POST {endpoint}/{snake_case_method}`) with
#' snake_case JSON bodies. Used for the TCK conformance server and the local
#' reference adapter.
#'
#' @export
BridgeTransport <- R6::R6Class("BridgeTransport",
  public = list(
    initialize = function(endpoint, api_key = NULL, timeout = 30, headers = NULL) {
      private$endpoint <- sub("/+$", "", endpoint)
      private$api_key <- api_key
      private$timeout <- timeout
      private$headers <- if (is.null(headers)) list() else headers
    },

    connect = function() {
      tryCatch(self$request("setup"),
        error = function(e) NULL
      )
      invisible(self)
    },

    close = function() {
      invisible(NULL)
    },

    request = function(method, params = list()) {
      if (method %in% bridge_rest_only) {
        stop(nams_condition(
          sprintf("Method '%s' is not supported by BridgeTransport: it is REST-only", method),
          "nams_rest_only_error", method = method))
      }
      if (!identical(method, bridge_takes_user) && !is.null(params$user_id)) {
        stop(nams_condition(
          sprintf("Method '%s' takes no user on BridgeTransport: a user is REST-only", method),
          "nams_rest_only_error", method = method))
      }
      for (param in bridge_rest_only_params[[method]]) {
        if (!is.null(params[[param]])) {
          stop(nams_condition(
            sprintf("Method '%s' takes no '%s' on BridgeTransport: it is REST-only", method, param),
            "nams_rest_only_error", method = method, param = param))
        }
      }
      params <- params[!vapply(params, is.null, logical(1))]

      url <- paste0(private$endpoint, "/", method)
      req <- httr2::request(url) |>
        httr2::req_method("POST") |>
        httr2::req_headers("Content-Type" = "application/json") |>
        httr2::req_timeout(private$timeout)

      for (name in names(private$headers)) {
        req <- httr2::req_headers(req, !!name := private$headers[[name]])
      }
      if (!is.null(private$api_key) && nzchar(private$api_key)) {
        req <- httr2::req_headers(req,
          Authorization = paste("Bearer", private$api_key))
      }

      # jsonlite writes an unnamed empty list as [], and the bridge reads a body
      # as an object.
      if (length(params) == 0) params <- structure(list(), names = character(0))
      req <- httr2::req_body_json(req, params, auto_unbox = TRUE)

      resp <- req |>
        httr2::req_error(is_error = function(resp) FALSE) |>
        httr2::req_perform()

      status <- httr2::resp_status(resp)

      if (status == 204L) return(invisible(NULL))
      if (status == 401L || status == 403L) {
        stop(sprintf("Authentication failed: %d", status), call. = FALSE)
      }
      if (status >= 400L) {
        body <- tryCatch(httr2::resp_body_string(resp), error = function(e) "")
        stop(sprintf("HTTP %d: %s", status, body), call. = FALSE)
      }

      body_str <- tryCatch(httr2::resp_body_string(resp), error = function(e) "")
      if (nchar(body_str) == 0 || body_str == "null") return(NULL)
      httr2::resp_body_json(resp)
    }
  ),

  private = list(
    endpoint = NULL,
    api_key = NULL,
    timeout = 30,
    headers = list()
  )
)

#' @title HttpTransport (deprecated alias for BridgeTransport)
#' @description Kept for v0.1 backwards compatibility — prefer `BridgeTransport`.
#' @export
HttpTransport <- BridgeTransport
