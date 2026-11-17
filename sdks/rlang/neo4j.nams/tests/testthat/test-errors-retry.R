# REST failures as typed conditions, and when the client sends a request again.

# A webfakes process that answers each request with the next reply. A reply is
# a list of status, body, headers and delay (seconds before answering). GET
# /__methods returns the methods it has seen. Each reply carries a Date header
# as a real server's does: httr2 reads it to make sense of a Retry-After date.
reply_stub <- function(...) {
  app <- webfakes::new_app()
  app$locals$replies <- list(...)
  app$locals$methods <- character(0)
  app$get("/__methods", function(req, res) {
    res$set_type("application/json")$send(as.character(jsonlite::toJSON(req$app$locals$methods)))
  })
  app$all(webfakes::new_regexp(".*"), function(req, res) {
    req$app$locals$methods <- c(req$app$locals$methods, toupper(req$method))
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

stub_client <- function(stub, ...) {
  MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_test_key", ...)
}

caught <- function(code) tryCatch({ force(code); NULL }, error = identity)

test_that("a 403 is a forbidden error that is still an authentication error", {
  stub <- reply_stub(list(status = 403L, body = '{"error":"not a member of workspace"}'))
  client <- stub_client(stub)

  err <- caught(client$short_term$list_conversations())

  expect_s3_class(err, "nams_forbidden_error")
  expect_s3_class(err, "nams_authentication_error")
  expect_equal(conditionMessage(err), "list_conversations failed: HTTP 403: not a member of workspace")
})

test_that("a 401 names the method, status, code and text", {
  stub <- reply_stub(list(status = 401L, body = '{"error":"unauthorized","message":"invalid API key"}'))
  client <- stub_client(stub)

  err <- caught(client$short_term$list_conversations())

  expect_s3_class(err, "nams_authentication_error")
  expect_equal(conditionMessage(err), "list_conversations failed: HTTP 401: unauthorized: invalid API key")
})

test_that("an authentication error carries the status and parsed body", {
  stub <- reply_stub(list(status = 403L, body = '{"error":"not a member of workspace"}'))
  client <- stub_client(stub)

  err <- caught(client$short_term$list_conversations())

  expect_equal(err$status, 403L)
  expect_equal(err$body, list(error = "not a member of workspace"))
})

test_that("connect raises a forbidden error on a 403", {
  stub <- reply_stub(list(status = 403L, body = '{"error":"not a member of workspace"}'))
  client <- stub_client(stub)

  err <- caught(client$connect())

  expect_s3_class(err, "nams_forbidden_error")
  expect_equal(err$status, 403L)
  expect_match(conditionMessage(err), "Authentication failed")
})

status_classes <- list(
  list(status = 400L, body = '{"error":"bad_request","message":"limit must be a number"}', class = "nams_bad_request_error"),
  list(status = 409L, body = '{"error":"database_unavailable","message":"workspace database is unavailable"}', class = "nams_conflict_error"),
  list(status = 422L, body = '{"error":"cross_user_merge","message":"entities belong to different users"}', class = "nams_unprocessable_entity_error"),
  list(status = 424L, body = '{"error":"external_database_error","message":"the workspace database refused the connection"}', class = "nams_external_database_error"),
  list(status = 429L, body = '{"error":"rate_limited","message":"too many requests"}', class = "nams_rate_limit_error"),
  list(status = 503L, body = '{"error":"user_partition_not_ready","message":"partition is not ready","workspaceId":"ws-1"}', class = "nams_service_unavailable_error"),
  list(status = 404L, body = '{"error":"conversation not found"}', class = "nams_transport_error"),
  list(status = 500L, body = '{"error":"internal","message":"unexpected failure"}', class = "nams_transport_error")
)

for (row in status_classes) {
  test_that(sprintf("a %d raises %s", row$status, row$class), {
    stub <- reply_stub(list(status = row$status, body = row$body))
    client <- stub_client(stub)

    err <- caught(client$short_term$list_conversations())

    expect_equal(class(err)[[1]], row$class)
    expect_s3_class(err, "nams_transport_error")
    expect_equal(err$status, row$status)
  })
}

test_that("a transport error carries the service's code", {
  stub <- reply_stub(list(status = 409L,
    body = '{"error":"database_unavailable","message":"workspace database is unavailable"}'))
  client <- stub_client(stub)

  err <- caught(client$short_term$list_conversations())

  expect_equal(err$code, "database_unavailable")
})

test_that("a code field is the code when error is free text", {
  stub <- reply_stub(list(status = 409L,
    body = '{"code":"database_busy","error":"the workspace database is busy"}'))
  client <- stub_client(stub)

  err <- caught(client$short_term$list_conversations())

  expect_equal(err$code, "database_busy")
})

test_that("a body that says nothing leaves only the method and status", {
  stub <- reply_stub(list(status = 500L, body = "upstream broke"))
  client <- stub_client(stub)

  err <- caught(client$short_term$list_conversations())

  expect_equal(conditionMessage(err), "list_conversations failed: HTTP 500")
})

test_that("the message gives the method, status, code and text", {
  stub <- reply_stub(list(status = 409L,
    body = '{"error":"database_unavailable","message":"workspace database is unavailable"}'))
  client <- stub_client(stub)

  err <- caught(client$short_term$list_conversations())

  expect_equal(conditionMessage(err),
    "list_conversations failed: HTTP 409: database_unavailable: workspace database is unavailable")
})

test_that("invalid_limit carries the most the service returns", {
  stub <- reply_stub(list(status = 400L,
    body = '{"error":"invalid_limit","message":"limit must be at most 100","max":100}'))
  client <- stub_client(stub)

  err <- caught(client$short_term$list_conversations(limit = 500))

  expect_s3_class(err, "nams_invalid_limit_error")
  expect_s3_class(err, "nams_bad_request_error")
  expect_equal(err$max, 100)
})

test_that("retry_after is read in seconds", {
  stub <- reply_stub(list(status = 429L, headers = list(`Retry-After` = "3600"),
    body = '{"error":"rate_limited","message":"too many requests"}'))
  client <- stub_client(stub)

  err <- caught(client$short_term$list_conversations())

  expect_equal(err$retry_after, 3600)
})

conversation <- "11111111-1111-1111-1111-111111111111"
message_created <- list(status = 201L,
  body = '{"id":"22222222-2222-2222-2222-222222222222","conversationId":"11111111-1111-1111-1111-111111111111","role":"user","content":"Find hotels in Zermatt","createdAt":"2026-11-12T00:00:00Z"}')

refusal <- function(status, code, retry_after = NULL) {
  list(status = status, headers = if (!is.null(retry_after)) list(`Retry-After` = retry_after),
    body = sprintf('{"error":"%s","message":"refused: %s"}', code, code))
}

add_message <- function(client) {
  client$short_term$add_message(conversation, "user", "Find hotels in Zermatt")
}

test_that("a POST is sent again after a refusal made before acting", {
  stub <- reply_stub(refusal(503L, "writes_paused", "0"), message_created)
  client <- stub_client(stub)

  message <- add_message(client)

  expect_equal(message$id, "22222222-2222-2222-2222-222222222222")
  expect_equal(stub_count(stub), 2)
})

test_that("the client gives up after two retries by default", {
  busy <- refusal(409L, "database_busy", "0")
  stub <- reply_stub(busy, busy, busy, message_created)
  client <- stub_client(stub)

  err <- caught(add_message(client))

  expect_s3_class(err, "nams_conflict_error")
  expect_equal(stub_count(stub), 3)
})

test_that("a Retry-After longer than 120 seconds fails at once", {
  stub <- reply_stub(refusal(503L, "writes_paused", "121"), message_created)
  client <- stub_client(stub)
  setTimeLimit(elapsed = 3, transient = TRUE)
  on.exit(setTimeLimit(elapsed = Inf), add = TRUE)

  err <- caught(add_message(client))

  expect_s3_class(err, "nams_service_unavailable_error")
  expect_equal(err$retry_after, 121)
  expect_equal(stub_count(stub), 1)
})

test_that("a POST is sent again after a 429 rate_limited with Retry-After", {
  stub <- reply_stub(refusal(429L, "rate_limited", "0"), message_created)
  client <- stub_client(stub)

  add_message(client)

  expect_equal(stub_count(stub), 2)
})

call_with <- function(client, verb) {
  switch(verb,
    GET = client$short_term$list_conversations(),
    PUT = client$long_term$update_entity("33333333-3333-3333-3333-333333333333", name = "Alice Smith"),
    DELETE = client$short_term$delete_conversation(conversation),
    add_message(client))
}

not_sent_again <- list(
  list(because = "a listed code without Retry-After", reply = refusal(409L, "database_busy"), verb = "POST"),
  list(because = "Retry-After on an unlisted code", reply = refusal(503L, "db_unreachable", "0"), verb = "POST"),
  list(because = "a 429 with another code and Retry-After", reply = refusal(429L, "too_many_attempts", "0"), verb = "POST"),
  list(because = "a 429 without Retry-After", reply = refusal(429L, "too_many_attempts"), verb = "POST"),
  list(because = "Retry-After as an HTTP date",
    reply = refusal(503L, "writes_paused", "Wed, 21 Oct 2026 07:28:00 GMT"), verb = "POST"),
  list(because = "a 502 on a GET", reply = refusal(502L, "bad_gateway"), verb = "GET"),
  list(because = "a 503 with an unlisted code and Retry-After on a DELETE",
    reply = refusal(503L, "db_unreachable", "0"), verb = "DELETE"),
  list(because = "a 502 on a POST", reply = refusal(502L, "bad_gateway"), verb = "POST")
)

for (row in not_sent_again) {
  test_that(paste("a request is not sent again after", row$because), {
    stub <- reply_stub(row$reply, message_created)
    client <- stub_client(stub)

    err <- caught(call_with(client, row$verb))

    expect_s3_class(err, "nams_transport_error")
    expect_equal(stub_count(stub), 1)
  })
}

slow <- function(reply) c(reply, list(delay = 0.6))
conversations_listed <- list(status = 200L, body = '{"conversations":[]}')

test_that("a GET is sent again after it times out, after 0.5 seconds", {
  stub <- reply_stub(slow(conversations_listed), conversations_listed)
  client <- stub_client(stub, timeout = 0.3)

  started <- Sys.time()
  conversations <- client$short_term$list_conversations()

  expect_length(conversations, 0)
  expect_gte(as.numeric(Sys.time() - started, units = "secs"), 0.75)
})

for (case in list(
  list(verb = "PUT", reply = list(status = 200L,
    body = '{"id":"33333333-3333-3333-3333-333333333333","name":"Alice Smith","type":"person"}')),
  list(verb = "DELETE", reply = list(status = 204L))
)) {
  test_that(paste("a", case$verb, "is sent again after it times out"), {
    stub <- reply_stub(slow(case$reply), case$reply)
    client <- stub_client(stub, timeout = 0.3)

    expect_no_error(call_with(client, case$verb))
    expect_gte(stub_count(stub), 2)
  })
}

test_that("a POST is not sent again after it times out", {
  stub <- reply_stub(slow(message_created), message_created)
  client <- stub_client(stub, timeout = 0.3)

  err <- caught(add_message(client))

  expect_s3_class(err, "httr2_failure")
  expect_equal(stub_count(stub), 1)
})

test_that("clear_all_data waits longer than the client timeout", {
  stub <- reply_stub(slow(list(status = 200L, body = '{"status":"deleted","deleted":{}}')))
  client <- stub_client(stub, timeout = 0.3, max_retries = 0L)

  expect_no_error(client$clear_all_data())
  expect_equal(stub_count(stub), 1)
})

test_that("a request is sent once with max_retries = 0", {
  stub <- reply_stub(refusal(503L, "writes_paused", "0"), message_created)
  client <- stub_client(stub, max_retries = 0)

  err <- caught(add_message(client))

  expect_s3_class(err, "nams_service_unavailable_error")
  expect_equal(stub_count(stub), 1)
})

test_that("a Retry-After longer than max_retry_wait fails at once", {
  stub <- reply_stub(refusal(409L, "database_busy", "6"), message_created)
  client <- stub_client(stub, max_retry_wait = 5)
  setTimeLimit(elapsed = 3, transient = TRUE)
  on.exit(setTimeLimit(elapsed = Inf), add = TRUE)

  err <- caught(add_message(client))

  expect_s3_class(err, "nams_conflict_error")
  expect_equal(stub_count(stub), 1)
})

# Sends this R process an interrupt, as Ctrl-C does, after `seconds`.
interrupt_after <- function(seconds) {
  system2("sh", c("-c", shQuote(sprintf("sleep %s; kill -INT %d", seconds, Sys.getpid()))), wait = FALSE)
}

interrupted <- function(code) tryCatch({ force(code); FALSE }, interrupt = function(e) TRUE)

test_that("an interrupt stops the wait before a retry", {
  skip_on_os("windows")
  stub <- reply_stub(refusal(503L, "writes_paused", "5"), message_created)
  client <- stub_client(stub)

  started <- Sys.time()
  interrupt_after(0.4)

  expect_true(interrupted(add_message(client)))
  expect_lt(as.numeric(Sys.time() - started, units = "secs"), 3)
  expect_equal(stub_count(stub), 1)
})

test_that("an interrupt stops a request in flight without sending it again", {
  skip_on_os("windows")
  stub <- reply_stub(c(conversations_listed, list(delay = 2)))
  client <- stub_client(stub)

  started <- Sys.time()
  interrupt_after(0.3)

  expect_true(interrupted(client$short_term$list_conversations()))
  expect_lt(as.numeric(Sys.time() - started, units = "secs"), 1.5)
  expect_equal(stub_count(stub), 1)
})
