# A webfakes process that answers each request with the next reply. A reply is
# a list of status, body, headers and delay (seconds before answering). GET
# /__methods returns the methods it has seen, and GET /__workspaces the
# X-Workspace-Id of each request, "" where there was none. Each reply carries a
# Date header as a real server's does: httr2 reads it to make sense of a
# Retry-After date.
reply_stub <- function(...) {
  app <- webfakes::new_app()
  app$locals$replies <- list(...)
  app$locals$methods <- character(0)
  app$locals$workspaces <- character(0)
  app$get("/__methods", function(req, res) {
    res$set_type("application/json")$send(as.character(jsonlite::toJSON(req$app$locals$methods)))
  })
  app$get("/__workspaces", function(req, res) {
    res$set_type("application/json")$send(as.character(jsonlite::toJSON(req$app$locals$workspaces)))
  })
  app$all(webfakes::new_regexp(".*"), function(req, res) {
    req$app$locals$methods <- c(req$app$locals$methods, toupper(req$method))
    workspace <- req$get_header("X-Workspace-Id")
    req$app$locals$workspaces <- c(req$app$locals$workspaces, if (is.null(workspace)) "" else workspace)
    n <- length(req$app$locals$methods)
    replies <- req$app$locals$replies
    r <- if (n <= length(replies)) replies[[n]] else list(status = 500L, body = '{"error":"no reply queued"}')
    if (!is.null(r$delay)) Sys.sleep(r$delay)
    res$set_header("Date", format(Sys.time(), "%a, %d %b %Y %H:%M:%S GMT", tz = "GMT"))
    for (h in names(r$headers)) res$set_header(h, r$headers[[h]])
    if (is.null(r$body)) return(res$send_status(r$status))
    res$set_status(r$status)$set_type("application/json")$send(r$body)
  })
  webfakes::new_app_process(app)
}

stub_count <- function(stub) {
  resp <- httr2::request(stub$url("/__methods")) |> httr2::req_perform()
  length(httr2::resp_body_json(resp))
}

stub_workspaces <- function(stub) {
  resp <- httr2::request(stub$url("/__workspaces")) |> httr2::req_perform()
  unlist(httr2::resp_body_json(resp))
}

stub_client <- function(stub, ...) {
  MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_test_key", ...)
}

caught <- function(code) tryCatch({ force(code); NULL }, error = identity)
