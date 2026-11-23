#' @title MemoryClient — root entry point
#'
#' @description
#' Picks the transport automatically based on the endpoint shape:
#'
#' * REST when the endpoint contains a `/v1` segment (hosted service).
#' * Bridge otherwise (TCK conformance servers, local reference).
#'
#' Override with `transport_mode = "bridge"` or `"rest"`.
#'
#' @export
MemoryClient <- R6::R6Class("MemoryClient",
  public = list(
    short_term = NULL,
    long_term = NULL,
    reasoning = NULL,
    query = NULL,
    auth = NULL,
    ontology = NULL,
    reviews = NULL,
    skills = NULL,
    workspace = NULL,

    #' @param endpoint Service URL (`http://localhost:3001` or
    #'   `https://memory.neo4jlabs.com/v1`).
    #' @param api_key Bearer API key (e.g. `nams_*`).
    #' @param transport Pre-built transport instance — overrides endpoint.
    #' @param transport_mode "auto", "bridge", or "rest".
    #' @param token_provider Optional function returning a fresh token (REST).
    #' @param headers Named list of additional headers.
    #' @param timeout Request timeout in seconds (default 30).
    #' @param max_retries How many times the REST transport sends a request
    #'   again after NAMS refuses it before acting (with Retry-After), or after
    #'   a GET, PUT or DELETE times out or loses its connection (default 2;
    #'   0 turns retry off).
    #' @param max_retry_wait The longest Retry-After, in seconds, the REST
    #'   transport waits for before sending again (default 120). A refusal
    #'   asking for longer fails at once, with its `retry_after` set.
    #' @param workspace_id The workspace that an account-wide (admin) API key
    #'   acts on, sent by the REST transport as the `X-Workspace-Id` header on
    #'   every request but those that act on the account, those of `auth` and
    #'   the `workspace` methods that create, list, join or leave a workspace;
    #'   the bridge transport sends none. A workspace key needs none, and NAMS
    #'   refuses another workspace with 403. `NULL` reads
    #'   `MEMORY_WORKSPACE_ID`. An `X-Workspace-Id` in `headers` wins.
    initialize = function(endpoint = NULL, api_key = NULL, transport = NULL,
                          transport_mode = "auto",
                          token_provider = NULL, headers = NULL,
                          timeout = 30, max_retries = 2L, max_retry_wait = 120,
                          workspace_id = NULL) {
      if (!is.null(transport)) {
        private$transport <- transport
      } else if (!is.null(endpoint)) {
        mode <- transport_mode
        if (mode == "auto") {
          mode <- if (grepl("/v[0-9]+(/|$)", endpoint)) "rest" else "bridge"
        }
        private$transport <- if (mode == "rest") {
          RestTransport$new(endpoint, api_key = api_key, timeout = timeout,
            token_provider = token_provider, headers = headers,
            max_retries = max_retries, max_retry_wait = max_retry_wait,
            workspace_id = if (is.null(workspace_id)) Sys.getenv("MEMORY_WORKSPACE_ID") else workspace_id)
        } else {
          BridgeTransport$new(endpoint, api_key = api_key, timeout = timeout,
            headers = headers)
        }
      } else {
        stop("Either 'endpoint' or 'transport' must be provided", call. = FALSE)
      }

      self$short_term <- ShortTermMemory$new(private$transport)
      self$long_term <- LongTermMemory$new(private$transport)
      self$reasoning <- ReasoningMemory$new(private$transport)
      self$query <- QueryConsole$new(private$transport)
      self$auth <- AuthClient$new(private$transport)
      self$ontology <- OntologyClient$new(private$transport)
      self$reviews <- ReviewsClient$new(private$transport)
      self$skills <- SkillsClient$new(private$transport)
      self$workspace <- WorkspaceClient$new(private$transport)
    },

    connect = function() { private$transport$connect(); invisible(self) },
    close = function() { private$transport$close(); invisible(NULL) },

    #' @description
    #' Delete all memory of the whole workspace, for every user: conversations
    #' and their messages, reasoning traces, steps and tool calls, entities
    #' with their aliases, relationships and feedback, and skills. The
    #' ontology, settings, members and API keys stay. NAMS requires the
    #' `memory:write` and `entities:write` scopes. NAMS deletes in batches and
    #' answers `incomplete` when it runs out of time, so the call is sent again
    #' until NAMS answers `deleted`. Each round can take up to about a minute,
    #' so on REST its request times out after 60 seconds, or after the
    #' client's `timeout` when that is longer. On the bridge transport a
    #' failure is ignored.
    clear_all_data = function() {
      if (!inherits(private$transport, "RestTransport")) {
        tryCatch(private$transport$request("clear_all_data"),
          error = function(e) NULL)
        return(invisible(NULL))
      }
      repeat {
        reply <- private$transport$request("clear_all_data")
        if (!identical(reply$status, "incomplete")) break
      }
      invisible(NULL)
    },

    #' @description
    #' Delete everything stored for one user: the conversations created with
    #' `user_id`, with everything they own, and the entities in that user's
    #' memory, with their aliases and relationships. Shared entities and other
    #' users' memory stay. NAMS requires the `memory:write` and
    #' `entities:write` scopes. REST only: on the bridge it stops with a
    #' `nams_rest_only_error`, and an empty user with a
    #' `nams_validation_error`, before any request. NAMS deletes in batches
    #' and answers `incomplete` when it runs out of time, so the call is sent
    #' again until NAMS answers `deleted`, and the result counts what every
    #' call deleted. Each round can take up to about a minute, so its request
    #' times out after 60 seconds, or after the client's `timeout` when that is
    #' longer.
    delete_user_memory = function(user_id) {
      params <- list(user_id = user_param("delete_user_memory", user_id))
      deleted <- list(conversations = 0L, messages = 0L, entities = 0L, relationships = 0L, aliases = 0L,
        observations = 0L, reflections = 0L, reasoning_traces = 0L, agent_steps = 0L, tool_calls = 0L)
      repeat {
        reply <- private$transport$request("delete_user_memory", params)
        for (kind in names(deleted)) {
          count <- reply$deleted[[kind]]
          if (is.numeric(count)) deleted[[kind]] <- deleted[[kind]] + as.integer(count)
        }
        if (!identical(reply$status, "incomplete")) break
      }
      list(user_id = if (is.null(reply$user_id)) user_id else reply$user_id, deleted = deleted)
    }
  ),

  private = list(transport = NULL)
)
