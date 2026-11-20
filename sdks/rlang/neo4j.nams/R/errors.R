# An error condition of the given classes, all of which inherit from
# nams_error, carrying the fields in `...`.
nams_condition <- function(message, class, ...) {
  structure(
    class = c(class, "nams_error", "error", "condition"),
    list(message = message, call = NULL, ...)
  )
}

# The user to send as user_id. NAMS reads an empty user as none, which widens a
# read to every user's memory, so a blank one is refused before any request.
user_param <- function(method, user_id) {
  if (is.character(user_id) && length(user_id) == 1L && !nzchar(trimws(user_id))) {
    stop(nams_condition(sprintf("%s: user_id must not be blank", method), "nams_validation_error"))
  }
  user_id
}

# The condition for a 401 or 403: a nams_authentication_error, and for a 403
# also a nams_forbidden_error. Without a `method`, as from connect(), the
# message stays "Authentication failed: <status>", which callers match.
nams_auth_error <- function(resp, method = NULL) {
  status <- httr2::resp_status(resp)
  class <- if (status == 403L) {
    c("nams_forbidden_error", "nams_authentication_error")
  } else {
    "nams_authentication_error"
  }
  body <- nams_parse_body(resp)
  message <- if (is.null(method)) {
    sprintf("Authentication failed: %d", status)
  } else {
    text <- nams_code_and_text(body)
    nams_failed_message(method, status, text$code, text$said)
  }
  nams_condition(message, class, status = status, body = body)
}

# The NAMS code and text of a parsed error body: a code field wins over
# error, and message over error.
nams_code_and_text <- function(body) {
  fields <- if (is.list(body)) body else list()
  list(
    code = nams_text(fields$code) %||% nams_text(fields$error),
    said = nams_text(fields$message) %||% nams_text(fields$error)
  )
}

# "<method> failed: HTTP <status>", then the code and the text where
# present, without repeating one.
nams_failed_message <- function(method, status, code, said) {
  paste(c(sprintf("%s failed: HTTP %d", method, status), unique(c(code, said))), collapse = ": ")
}

# The class of the condition for each status, besides nams_transport_error.
nams_status_classes <- c(
  "400" = "nams_bad_request_error",
  "409" = "nams_conflict_error",
  "422" = "nams_unprocessable_entity_error",
  "424" = "nams_external_database_error",
  "429" = "nams_rate_limit_error",
  "503" = "nams_service_unavailable_error"
)

# The condition for a REST failure of `method` other than a 401 or 403.
nams_rest_error <- function(method, resp) {
  status <- httr2::resp_status(resp)
  kind <- nams_status_classes[as.character(status)]
  body <- nams_parse_body(resp)
  text <- nams_code_and_text(body)
  code <- text$code
  invalid_limit <- status == 400L && identical(code, "invalid_limit")
  max <- if (invalid_limit && is.numeric(body$max) && length(body$max) == 1L) body$max
  nams_condition(nams_failed_message(method, status, code, text$said),
    c(if (invalid_limit) "nams_invalid_limit_error", if (!is.na(kind)) unname(kind), "nams_transport_error"),
    status = status, code = code, retry_after = nams_retry_after(resp), max = max, body = body)
}

nams_default_max_retries <- 2L
nams_default_max_retry_wait <- 120

# Codes NAMS refuses with before it acts, by status, so a request refused
# with one and a Retry-After is safe to send again.
nams_refusals <- list(
  "409" = "database_busy",
  "429" = "rate_limited",
  "503" = c("writes_paused", "user_partition_not_ready")
)

# Seconds to wait before sending again after err, or NULL to give up. A
# refusal waits its Retry-After. A timeout or a lost connection may have
# reached NAMS, so only a GET, PUT or DELETE is sent again, after 0.5s and
# then 1s.
nams_retry_wait <- function(err, http_method, retries, max_retries, max_retry_wait) {
  if (retries >= max_retries) return(NULL)
  if (inherits(err, "httr2_failure")) {
    return(if (!identical(http_method, "POST")) 0.5 * 2^retries)
  }
  if (!inherits(err, "nams_transport_error") || is.null(err$retry_after)) return(NULL)
  if (!isTRUE(err$code %in% nams_refusals[[as.character(err$status)]])) return(NULL)
  if (err$retry_after > max_retry_wait) return(NULL)
  err$retry_after
}

# The Retry-After header in seconds; an HTTP date counts as no header.
nams_retry_after <- function(resp) {
  value <- trimws(httr2::resp_header(resp, "Retry-After") %||% "")
  if (grepl("^[0-9]+$", value)) as.numeric(value) else NULL
}

# x when it is a single non-empty string, else NULL.
nams_text <- function(x) if (is.character(x) && length(x) == 1L && nzchar(x)) x else NULL

# The response body parsed as JSON, or its text when it is not JSON.
nams_parse_body <- function(resp) {
  text <- tryCatch(httr2::resp_body_string(resp), error = function(e) "")
  if (!nzchar(text)) return(NULL)
  tryCatch(jsonlite::fromJSON(text, simplifyVector = FALSE), error = function(e) text)
}
