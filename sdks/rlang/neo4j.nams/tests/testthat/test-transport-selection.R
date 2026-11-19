test_that("MemoryClient picks RestTransport for /v1 endpoints", {
  client <- MemoryClient$new(
    endpoint = "https://memory.neo4jlabs.com/v1",
    api_key = "k"
  )
  expect_true(inherits(client$.__enclos_env__$private$transport, "RestTransport"))
})

test_that("MemoryClient picks BridgeTransport for localhost", {
  client <- MemoryClient$new(endpoint = "http://localhost:3001")
  expect_true(inherits(client$.__enclos_env__$private$transport, "BridgeTransport"))
})

test_that("explicit transport_mode='bridge' overrides auto", {
  client <- MemoryClient$new(
    endpoint = "https://memory.neo4jlabs.com/v1",
    transport_mode = "bridge"
  )
  expect_true(inherits(client$.__enclos_env__$private$transport, "BridgeTransport"))
})

test_that("explicit transport_mode='rest' overrides auto", {
  client <- MemoryClient$new(
    endpoint = "http://localhost:3001",
    api_key = "k",
    transport_mode = "rest"
  )
  expect_true(inherits(client$.__enclos_env__$private$transport, "RestTransport"))
})

test_that("RestTransport raises on unknown method", {
  rt <- RestTransport$new("https://memory.test/v1", api_key = "k")
  expect_error(rt$request("not_a_real_method"), "not supported")
})

test_that("RestTransport raises on legacy unsupported method", {
  rt <- RestTransport$new("https://memory.test/v1", api_key = "k")
  expect_error(
    rt$request("add_preference", list(category = "x", preference = "y")),
    "no equivalent"
  )
})

test_that("RestTransport noop methods return NULL silently", {
  rt <- RestTransport$new("https://memory.test/v1", api_key = "k")
  expect_null(rt$request("setup"))
  expect_null(rt$request("teardown"))
})

test_that("clear_all_data deletes again while NAMS answers incomplete", {
  client <- MemoryClient$new(endpoint = "https://memory.test/v1", api_key = "k")
  statuses <- c("incomplete", "incomplete", "deleted")
  sent <- character()
  httr2::local_mocked_responses(function(req) {
    sent <<- c(sent, paste(req$method, req$url))
    httr2::response_json(body = list(status = statuses[[length(sent)]], deleted = list(conversations = 1L)))
  })

  expect_null(client$clear_all_data())
  expect_equal(sent, rep("DELETE https://memory.test/v1/memory/all", 3))
})

test_that("delete_user_memory deletes again while NAMS answers incomplete, and adds up the counts", {
  client <- MemoryClient$new(endpoint = "https://memory.test/v1", api_key = "k")
  replies <- list(
    list(status = "incomplete", userId = "alice", deleted = list(conversations = 1L, messages = 40L)),
    list(status = "incomplete", userId = "alice", deleted = list(messages = 40L, toolCalls = 3L)),
    list(status = "deleted", userId = "alice", deleted = list(messages = 1L, entities = 2L))
  )
  sent <- character()
  httr2::local_mocked_responses(function(req) {
    sent <<- c(sent, paste(req$method, req$url))
    httr2::response_json(body = replies[[length(sent)]])
  })

  result <- client$delete_user_memory("alice")

  expect_equal(sent, rep("DELETE https://memory.test/v1/memory?userId=alice", 3))
  expect_equal(result, list(user_id = "alice", deleted = list(
    conversations = 1L, messages = 81L, entities = 2L, relationships = 0L, aliases = 0L,
    observations = 0L, reflections = 0L, reasoning_traces = 0L, agent_steps = 0L, tool_calls = 3L)))
})

test_that("clear_all_data on REST raises when NAMS refuses", {
  client <- MemoryClient$new(endpoint = "https://memory.test/v1", api_key = "k", max_retries = 0L)
  httr2::local_mocked_responses(function(req) {
    httr2::response_json(status_code = 403L, body = list(error = "insufficient scope"))
  })

  expect_error(client$clear_all_data(), class = "nams_forbidden_error")
})

test_that("get_tool_stats without a tool name sends no filter", {
  client <- MemoryClient$new(endpoint = "https://memory.test/v1", api_key = "k")
  sent <- NULL
  httr2::local_mocked_responses(function(req) {
    sent <<- req$url
    httr2::response(
      headers = list(`Content-Type` = "application/json"),
      body = charToRaw(paste0(
        '{"tools":[{"name":"lookup","totalCalls":1,"successfulCalls":1,',
        '"failedCalls":0,"successRate":1,"avgDurationMs":null}]}'
      ))
    )
  })

  stats <- client$reasoning$get_tool_stats()

  expect_equal(sent, "https://memory.test/v1/reasoning/tools/stats")
  expect_equal(stats[[1]]$name, "lookup")
  expect_null(stats[[1]]$avg_duration_ms)
  expect_null(stats[[1]]$last_used_at)
})

test_that("skills download returns the zip's bytes of the served version when none is given", {
  client <- MemoryClient$new(endpoint = "https://memory.test/v1", api_key = "k")
  zip <- as.raw(c(0x50, 0x4b, 0x05, 0x06, rep(0, 18), 0xff))
  sent <- NULL
  httr2::local_mocked_responses(function(req) {
    sent <<- req$url
    httr2::response(headers = list(`Content-Type` = "application/zip"), body = zip)
  })

  bytes <- client$skills$download("sk-1")

  expect_equal(sent, "https://memory.test/v1/skills/sk-1/download")
  expect_identical(bytes, zip)
})

test_that("RestTransport returns the newest-first listing in insertion order", {
  rt <- RestTransport$new("https://memory.test/v1", api_key = "k")
  httr2::local_mocked_responses(function(req) {
    httr2::response_json(body = list(messages = list(
      list(id = "m2", role = "assistant", content = "second"),
      list(id = "m1", role = "user", content = "first")
    )))
  })
  conv <- rt$request("get_conversation", list(session_id = "conv-1"))
  expect_equal(vapply(conv$messages, `[[`, "", "content"), c("first", "second"))
})

test_that("search_messages omits threshold when unset", {
  rt <- RestTransport$new("https://memory.test/v1", api_key = "k")
  sent <- NULL
  httr2::local_mocked_responses(function(req) {
    sent <<- req$body$data
    httr2::response_json(body = list(messages = list()))
  })
  ShortTermMemory$new(rt)$search_messages("nobel", session_id = "conv-1")
  expect_equal(sent, list(query = "nobel", limit = 10L))
})

test_that("search_messages keeps results at or above the threshold, and those without a score", {
  rt <- RestTransport$new("https://memory.test/v1", api_key = "k")
  sent <- NULL
  httr2::local_mocked_responses(function(req) {
    sent <<- req$body$data
    httr2::response_json(body = list(messages = list(
      list(id = "m1", role = "user", content = "a", score = 0.9),
      list(id = "m2", role = "user", content = "b", score = 0.2),
      list(id = "m3", role = "user", content = "c", score = 0.5),
      list(id = "m4", role = "user", content = "d")
    )))
  })
  found <- ShortTermMemory$new(rt)$search_messages("nobel", session_id = "conv-1", threshold = 0.5)
  expect_equal(vapply(found, `[[`, "", "id"), c("m1", "m3", "m4"))
  expect_equal(sent, list(query = "nobel", limit = 10L))
})

test_that("QueryConsole omits empty params, which would serialise as an array", {
  rt <- RestTransport$new("https://memory.test/v1", api_key = "k")
  sent <- NULL
  httr2::local_mocked_responses(function(req) {
    sent <<- req$body$data
    httr2::response_json(body = list(columns = list("total"), rows = list()))
  })
  QueryConsole$new(rt)$cypher("MATCH (n) RETURN count(n) AS total")
  expect_equal(sent, list(cypher = "MATCH (n) RETURN count(n) AS total"))
})
