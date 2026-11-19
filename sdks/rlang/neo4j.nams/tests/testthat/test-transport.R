# --- HttpTransport construction ---

test_that("HttpTransport strips trailing slashes from endpoint", {
  transport <- HttpTransport$new("http://localhost:3001/")
  expect_equal(transport$.__enclos_env__$private$endpoint, "http://localhost:3001")
})

test_that("HttpTransport strips multiple trailing slashes", {
  transport <- HttpTransport$new("http://localhost:3001///")
  expect_equal(transport$.__enclos_env__$private$endpoint, "http://localhost:3001")
})

test_that("HttpTransport stores endpoint without trailing slash", {
  transport <- HttpTransport$new("http://localhost:3001")
  expect_equal(transport$.__enclos_env__$private$endpoint, "http://localhost:3001")
})

test_that("HttpTransport stores custom timeout", {
  transport <- HttpTransport$new("http://localhost:3001", timeout = 60)
  expect_equal(transport$.__enclos_env__$private$timeout, 60)
})

test_that("HttpTransport default timeout is 30", {
  transport <- HttpTransport$new("http://localhost:3001")
  expect_equal(transport$.__enclos_env__$private$timeout, 30)
})

test_that("HttpTransport close returns NULL invisibly", {
  transport <- HttpTransport$new("http://localhost:3001")
  result <- transport$close()
  expect_null(result)
})

test_that("HttpTransport request errors on unreachable server", {
  transport <- HttpTransport$new("http://localhost:59999", timeout = 1)
  expect_error(transport$request("setup"))
})

# Nothing listens on the endpoint, so a request would fail with an httr2 error instead.
test_that("each REST-only auth method stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  calls <- list(
    list_api_keys = function() client$auth$list_api_keys(),
    create_api_key = function() client$auth$create_api_key("ci", "admin"),
    revoke_api_key = function() client$auth$revoke_api_key("k1"),
    rotate_api_key = function() client$auth$rotate_api_key("k1"),
    reveal_api_key = function() client$auth$reveal_api_key("k1"),
    refresh_access_token = function() client$auth$refresh_access_token("r1")
  )
  for (method in names(calls)) {
    expect_error(calls[[method]](), class = "nams_rest_only_error", info = method)
  }
})

entity_id <- "3f2b8c1e-5d4a-4e7b-9c6f-000000000011"
user_scoped_calls <- function(client, user_id) list(
  "short_term$list_conversations" = function() client$short_term$list_conversations(user_id = user_id),
  "short_term$search_messages" = function() client$short_term$search_messages("hotels", user_id = user_id),
  "long_term$add_entity" = function() client$long_term$add_entity("Alice", "PERSON", user_id = user_id),
  "long_term$search_entities" = function() client$long_term$search_entities("Alice", user_id = user_id),
  "long_term$list_entities" = function() client$long_term$list_entities(user_id = user_id),
  "long_term$get_entity" = function() client$long_term$get_entity(entity_id, user_id = user_id),
  "long_term$get_entity_history" = function() client$long_term$get_entity_history(entity_id, user_id = user_id),
  "long_term$get_entity_graph" = function() client$long_term$get_entity_graph(user_id = user_id),
  "long_term$get_entity_by_name" = function() client$long_term$get_entity_by_name("Alice", user_id = user_id),
  "long_term$add_relationship" = function() client$long_term$add_relationship(entity_id, entity_id, "KNOWS",
                                                                              user_id = user_id),
  "reasoning$get_similar_traces" = function() client$reasoning$get_similar_traces("Find a hotel", user_id = user_id),
  "reasoning$list_traces" = function() client$reasoning$list_traces(user_id = user_id),
  "delete_user_memory" = function() client$delete_user_memory(user_id)
)

# Nothing listens on the endpoint, so a request would fail with an httr2 error instead.
test_that("a user on the bridge transport stops with a nams_rest_only_error before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  calls <- user_scoped_calls(client, "alice")
  for (method in names(calls)) {
    expect_error(calls[[method]](), class = "nams_rest_only_error", info = method)
  }
})

test_that("a blank user stops with a nams_validation_error before any request, on both transports", {
  for (endpoint in c("http://localhost:59999", "http://localhost:59999/v1")) {
    client <- MemoryClient$new(endpoint = endpoint, api_key = "k", max_retries = 0L)
    for (blank in c("", " \t")) {
      calls <- user_scoped_calls(client, blank)
      for (method in names(calls)) {
        expect_error(calls[[method]](), class = "nams_validation_error", info = paste(endpoint, method, blank))
      }
    }
  }
})
