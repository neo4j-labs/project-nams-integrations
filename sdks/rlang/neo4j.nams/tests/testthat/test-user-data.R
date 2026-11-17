# User data crosses the REST transport with its keys as written, in both
# directions: metadata, Cypher params and rows, and tool-call arguments and
# result, which REST sends as their JSON text.

METADATA <- list(source_app = "web", traceId = "t-1", nested = list(inner_key = list(deepKey = "v")))

# A webfakes process that answers every request with status and body. GET
# /__sent returns the body of the last other request.
echo_stub <- function(status, body) {
  app <- webfakes::new_app()
  app$locals$sent <- "null"
  app$get("/__sent", function(req, res) {
    res$set_type("application/json")$send(req$app$locals$sent)
  })
  app$all(webfakes::new_regexp(".*"), function(req, res) {
    text <- rawToChar(req$.body %||% raw(0))
    if (nzchar(text)) req$app$locals$sent <- text
    res$set_status(status)$set_type("application/json")$send(body)
  })
  webfakes::new_app_process(app)
}

stub_sent <- function(stub) {
  httr2::request(stub$url("/__sent")) |> httr2::req_perform() |>
    httr2::resp_body_json(simplifyVector = FALSE)
}

json <- function(x) as.character(jsonlite::toJSON(x, auto_unbox = TRUE))

test_that("message metadata is sent and read back as written", {
  stub <- echo_stub(201L, json(list(id = "m1", conversationId = "c1", role = "user", content = "x", metadata = METADATA)))
  client <- MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_test_key")

  message <- client$short_term$add_message("c1", "user", "x", metadata = METADATA)

  expect_equal(stub_sent(stub)$metadata, METADATA)
  expect_equal(message$metadata, METADATA)
})

test_that("conversation metadata is sent and read back as written", {
  stub <- echo_stub(201L, json(list(id = "c1", userId = "alice", workspaceId = "ws", metadata = METADATA)))
  client <- MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_test_key")

  conversation <- client$short_term$create_conversation("alice", metadata = METADATA)

  expect_equal(stub_sent(stub)$metadata, METADATA)
  expect_equal(conversation$metadata, METADATA)
})

test_that("bulk message metadata is sent as written", {
  stub <- echo_stub(201L, json(list(messages = list(list(id = "m1", role = "user", content = "x", metadata = METADATA)))))
  client <- MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_test_key")

  messages <- client$short_term$bulk_add_messages("c1", list(list(role = "user", content = "x", metadata = METADATA)))

  expect_equal(stub_sent(stub)$messages[[1]]$metadata, METADATA)
  expect_equal(messages[[1]]$metadata, METADATA)
})

test_that("Cypher params and rows keep their keys", {
  stub <- echo_stub(200L, json(list(
    columns = list("entityName", "entity_type"),
    rows = list(list(entityName = "Alice", entity_type = "PERSON")),
    stats = setNames(list(), character(0)))))
  client <- MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_test_key")
  params <- list(user_id = "alice", nested = list(inner_key = 1L))

  result <- client$query$cypher("MATCH (e {userId: $user_id}) RETURN e.name AS entityName", params = params)

  expect_equal(stub_sent(stub)$params, params)
  expect_equal(result$columns, list("entityName", "entity_type"))
  expect_equal(result$rows, list(list(entityName = "Alice", entity_type = "PERSON")))
})

test_that("tool-call arguments and result are sent as their JSON text", {
  stub <- echo_stub(201L, json(list(id = "t1", stepId = "s1", toolName = "search", status = "success")))
  client <- MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_test_key")

  client$reasoning$record_tool_call("s1", "search",
                                    list(city_name = "Zermatt", maxResults = 3L, filter = "stars>=4"),
                                    result = list(hotel_count = 3L))

  expect_equal(stub_sent(stub)$input, '{"city_name":"Zermatt","maxResults":3,"filter":"stars>=4"}')
  expect_equal(stub_sent(stub)$output, '{"hotel_count":3}')
})
