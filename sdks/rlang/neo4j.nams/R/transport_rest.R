#' @title RestTransport — hosted Neo4j Agent Memory REST API
#'
#' @description
#' Speaks the hosted REST API at `https://memory.neo4jlabs.com/v1`. Maps
#' bridge-style `request(method, params)` calls to REST endpoints through the
#' request and result mapping of each route (`rest_routes`). Methods that have
#' no REST equivalent raise a "method not supported by RestTransport" error.
#'
#' @export
RestTransport <- R6::R6Class("RestTransport",
  public = list(
    initialize = function(endpoint, api_key = NULL, timeout = 30,
                          token_provider = NULL, headers = NULL,
                          max_retries = nams_default_max_retries,
                          max_retry_wait = nams_default_max_retry_wait,
                          workspace_id = NULL) {
      private$endpoint <- sub("/+$", "", endpoint)
      private$workspace_id <- workspace_id
      private$api_key <- api_key
      private$timeout <- timeout
      private$token_provider <- token_provider
      private$headers <- if (is.null(headers)) list() else headers
      private$max_retries <- max_retries
      private$max_retry_wait <- max_retry_wait
    },

    connect = function() {
      url <- paste0(private$endpoint, "/conversations?limit=1")
      req <- httr2::request(url) |>
        httr2::req_method("GET") |>
        httr2::req_timeout(private$timeout)
      req <- private$apply_auth(req, has_body = FALSE)

      resp <- tryCatch(
        req |> httr2::req_error(is_error = function(r) FALSE) |> httr2::req_perform(),
        error = function(e) NULL
      )
      if (is.null(resp)) return(invisible(self))
      status <- httr2::resp_status(resp)
      if (status == 401L || status == 403L) stop(nams_auth_error(resp))
      if (status == 400L) stop(nams_rest_error("connect", resp))
      invisible(self)
    },

    close = function() invisible(NULL),

    request = function(method, params = list()) {
      params <- if (is.null(params)) list() else params
      params <- params[!vapply(params, is.null, logical(1))]
      route <- rest_routes[[method]]
      if (is.null(route)) {
        stop(sprintf("Method '%s' is not supported by RestTransport", method),
             call. = FALSE)
      }
      if (identical(route$kind, "noop")) return(NULL)
      if (identical(route$kind, "unsupported")) {
        stop(sprintf("Method '%s' has no equivalent in the hosted REST API",
                     method), call. = FALSE)
      }

      route <- rest_scoped(route, params)
      missing <- rest_missing_param(route, params)
      if (!is.null(missing)) {
        stop(nams_condition(
          sprintf("Method '%s' needs '%s' on the REST transport: NAMS requires it", method, missing),
          "nams_validation_error"))
      }
      needs <- if (!is.null(route$invalid)) route$invalid(params)
      if (!is.null(needs)) {
        stop(nams_condition(
          sprintf("Method '%s' needs %s on the REST transport: NAMS requires it", method, needs),
          "nams_validation_error"))
      }
      path <- route$path
      for (param in names(route$path_params)) {
        v <- params[[param]]
        if (is.null(v) || (is.character(v) && nchar(v) == 0)) {
          stop(sprintf("Missing path param '%s' for method '%s'", param, method),
               call. = FALSE)
        }
        path <- gsub(paste0("\\{", route$path_params[[param]], "\\}"),
          utils::URLencode(as.character(v), reserved = TRUE), path)
      }

      query <- rest_send(params, route$query)
      qs_pairs <- vapply(names(query), function(name) {
        paste0(name, "=", utils::URLencode(as.character(query[[name]]), reserved = TRUE))
      }, character(1))
      qs <- if (length(qs_pairs)) paste0("?", paste(qs_pairs, collapse = "&")) else ""

      url <- paste0(private$endpoint, path, qs)
      req <- httr2::request(url) |>
        httr2::req_method(route$method) |>
        httr2::req_timeout(max(private$timeout, route$min_timeout))

      if (!is.null(route$body)) {
        req <- req |>
          httr2::req_headers("Content-Type" = "application/json") |>
          httr2::req_body_json(rest_send(params, route$body), auto_unbox = TRUE)
      }

      retries <- 0L
      repeat {
        result <- tryCatch(withVisible(private$attempt(method, req, route, params)),
          error = identity)
        if (!inherits(result, "error")) {
          follow_up <- if (!is.null(route$followed_by)) route$followed_by(params, result$value)
          if (!is.null(follow_up)) return(self$request(follow_up$method, follow_up$params))
          return(if (result$visible) result$value else invisible(result$value))
        }
        wait <- nams_retry_wait(result, route$method, retries, private$max_retries,
          private$max_retry_wait)
        if (is.null(wait)) {
          if (isTRUE(route$not_found_is_null) && inherits(result, "nams_transport_error") &&
              identical(result$status, 404L)) {
            return(NULL)
          }
          stop(result)
        }
        Sys.sleep(wait)
        retries <- retries + 1L
      }
    }
  ),

  private = list(
    endpoint = NULL,
    api_key = NULL,
    token_provider = NULL,
    timeout = 30,
    headers = list(),
    workspace_id = NULL,
    max_retries = NULL,
    max_retry_wait = NULL,

    # Sends the request once and returns the parsed reply, or raises the
    # typed failure.
    attempt = function(method, req, route, params) {
      resp <- private$apply_auth(req, has_body = !is.null(route$body),
        in_workspace = !isTRUE(route$account_level)) |>
        httr2::req_error(is_error = function(r) FALSE) |>
        httr2::req_perform()

      status <- httr2::resp_status(resp)
      if (status == 401L || status == 403L) stop(nams_auth_error(resp, method))
      if (status == 204L) return(invisible(NULL))
      if (isTRUE(route$binary) && status < 400L) {
        return(if (httr2::resp_has_body(resp)) httr2::resp_body_raw(resp) else raw(0))
      }

      body_str <- tryCatch(httr2::resp_body_string(resp), error = function(e) "")
      if (status >= 400L) stop(nams_rest_error(method, resp))
      if (nchar(body_str) == 0) return(NULL)

      raw <- httr2::resp_body_json(resp, simplifyVector = FALSE)
      if (is.null(route$result)) raw else route$result(raw, params)
    },

    apply_auth = function(req, has_body, in_workspace = TRUE) {
      for (name in names(private$headers)) {
        req <- httr2::req_headers(req, !!name := private$headers[[name]])
      }
      if (in_workspace && !is.null(private$workspace_id) && nzchar(private$workspace_id) &&
          !"x-workspace-id" %in% tolower(names(private$headers))) {
        req <- httr2::req_headers(req, `X-Workspace-Id` = private$workspace_id)
      }
      token <- private$api_key
      if (!is.null(private$token_provider)) {
        token <- private$token_provider()
      }
      if (!is.null(token) && nzchar(token)) {
        req <- httr2::req_headers(req, Authorization = paste("Bearer", token))
      }
      req
    }
  )
)
