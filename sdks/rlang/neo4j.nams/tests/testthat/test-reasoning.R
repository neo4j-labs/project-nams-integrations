# --- ReasoningMemory unit tests (using MockTransport) ---

test_that("start_trace sends session_id and task", {
  mock <- MockTransport$new()
  mock$set_response("start_trace", list(
    id = "t-1", session_id = "sess-1", task = "Research", started_at = "t"
  ))
  rm <- ReasoningMemory$new(mock)

  result <- rm$start_trace("sess-1", "Research")

  expect_equal(result$id, "t-1")
  expect_equal(result$task, "Research")
  call <- mock$last_call()
  expect_equal(call$params$session_id, "sess-1")
  expect_equal(call$params$task, "Research")
})

test_that("add_step sends optional fields", {
  mock <- MockTransport$new()
  mock$set_response("add_step", list(
    id = "s-1", trace_id = "t-1", step_number = 1
  ))
  rm <- ReasoningMemory$new(mock)

  result <- rm$add_step("t-1", thought = "thinking", action = "search")

  expect_equal(result$id, "s-1")
  expect_equal(result$step_number, 1L)
  call <- mock$last_call()
  expect_equal(call$params$thought, "thinking")
  expect_equal(call$params$action, "search")
  expect_false("observation" %in% names(call$params))
})

test_that("add_step omits all optional fields when NULL", {
  mock <- MockTransport$new()
  mock$set_response("add_step", list(id = "s-1", trace_id = "t-1", step_number = 1))
  rm <- ReasoningMemory$new(mock)

  rm$add_step("t-1")

  call <- mock$last_call()
  expect_equal(call$params$trace_id, "t-1")
  expect_false("thought" %in% names(call$params))
  expect_false("action" %in% names(call$params))
  expect_false("observation" %in% names(call$params))
})

test_that("record_tool_call sends all parameters", {
  mock <- MockTransport$new()
  mock$set_response("record_tool_call", list(
    id = "tc-1", tool_name = "web_search", status = "success"
  ))
  rm <- ReasoningMemory$new(mock)

  result <- rm$record_tool_call(
    "s-1", "web_search", list(query = "test"),
    result = "found it", status = "success", duration_ms = 150L, error = NULL
  )

  expect_equal(result$id, "tc-1")
  expect_equal(result$tool_name, "web_search")
  call <- mock$last_call()
  expect_equal(call$params$step_id, "s-1")
  expect_equal(call$params$tool_name, "web_search")
  expect_equal(call$params$arguments$query, "test")
  expect_equal(call$params$result, "found it")
  expect_equal(call$params$status, "success")
  expect_equal(call$params$duration_ms, 150L)
})

test_that("record_tool_call omits optional fields when NULL", {
  mock <- MockTransport$new()
  mock$set_response("record_tool_call", list(id = "tc-1", tool_name = "t", status = "success"))
  rm <- ReasoningMemory$new(mock)

  rm$record_tool_call("s-1", "t", list())

  call <- mock$last_call()
  expect_false("result" %in% names(call$params))
  expect_false("duration_ms" %in% names(call$params))
  expect_false("error" %in% names(call$params))
  expect_equal(call$params$status, "success")
})

test_that("complete_trace sends outcome and success", {
  mock <- MockTransport$new()
  mock$set_response("complete_trace", list(
    id = "t-1", session_id = "s1", task = "x", outcome = "Done", success = TRUE, started_at = "t"
  ))
  rm <- ReasoningMemory$new(mock)

  result <- rm$complete_trace("t-1", outcome = "Done", success = TRUE)

  expect_equal(result$outcome, "Done")
  expect_true(result$success)
  call <- mock$last_call()
  expect_equal(call$params$outcome, "Done")
  expect_true(call$params$success)
})

test_that("complete_trace omits optional fields when NULL", {
  mock <- MockTransport$new()
  mock$set_response("complete_trace", list(
    id = "t-1", session_id = "s1", task = "x", started_at = "t"
  ))
  rm <- ReasoningMemory$new(mock)

  rm$complete_trace("t-1")

  call <- mock$last_call()
  expect_false("outcome" %in% names(call$params))
  expect_false("success" %in% names(call$params))
})

test_that("get_trace_with_steps returns trace when found", {
  mock <- MockTransport$new()
  mock$set_response("get_trace_with_steps", list(
    id = "t-1", session_id = "s1", task = "analyze",
    steps = list(
      list(id = "s1", trace_id = "t-1", step_number = 1, thought = "hmm")
    ),
    started_at = "t"
  ))
  rm <- ReasoningMemory$new(mock)

  trace <- rm$get_trace_with_steps("t-1")

  expect_equal(trace$id, "t-1")
  expect_equal(length(trace$steps), 1)
  expect_equal(trace$steps[[1]]$thought, "hmm")
})

test_that("get_trace_with_steps returns NULL when not found", {
  mock <- MockTransport$new()
  mock$set_response("get_trace_with_steps", NULL)
  rm <- ReasoningMemory$new(mock)

  expect_null(rm$get_trace_with_steps("nonexistent"))
})

test_that("get_trace_with_steps on REST reads a trace NAMS does not find as NULL", {
  stub <- reply_stub(list(status = 404L, body = '{"error":"trace not found"}'))

  expect_null(stub_client(stub)$reasoning$get_trace_with_steps("t-1"))
})

test_that("get_trace_with_steps on REST stops with any other failure", {
  stub <- reply_stub(list(status = 424L, body = '{"error":"external_database_error"}'))

  err <- caught(stub_client(stub)$reasoning$get_trace_with_steps("t-1"))

  expect_s3_class(err, "nams_external_database_error")
})

test_that("list_traces reads the bare list of the bridge as a page", {
  mock <- MockTransport$new()
  mock$set_response("list_traces", list(
    list(id = "t1", session_id = "s1", task = "a", started_at = "t"),
    list(id = "t2", session_id = "s1", task = "b", started_at = "t")
  ))
  rm <- ReasoningMemory$new(mock)

  page <- rm$list_traces(session_id = "s1")

  expect_equal(vapply(page$traces, `[[`, "", "task"), c("a", "b"))
  expect_null(page$has_more)
})

test_that("list_traces returns an empty page on NULL", {
  mock <- MockTransport$new()
  mock$set_response("list_traces", NULL)
  rm <- ReasoningMemory$new(mock)

  expect_equal(rm$list_traces(), list(traces = list(), has_more = NULL))
})

test_that("list_traces passes session_id, limit and offset, and no limit unless given one", {
  mock <- MockTransport$new()
  mock$set_response("list_traces", list())
  rm <- ReasoningMemory$new(mock)

  rm$list_traces(session_id = "s1", limit = 50L, offset = 100L)
  expect_equal(mock$last_call()$params[c("session_id", "limit", "offset")],
               list(session_id = "s1", limit = 50L, offset = 100L))

  rm$list_traces()
  expect_null(mock$last_call()$params$limit)
})

test_that("get_tool_stats returns list of stats", {
  mock <- MockTransport$new()
  mock$set_response("get_tool_stats", list(
    list(name = "search", total_calls = 10, successful_calls = 8,
         failed_calls = 2, success_rate = 0.8, avg_duration_ms = 42)
  ))
  rm <- ReasoningMemory$new(mock)

  stats <- rm$get_tool_stats()

  expect_equal(length(stats), 1)
  expect_equal(stats[[1]]$name, "search")
  expect_equal(stats[[1]]$total_calls, 10L)
})

test_that("get_tool_stats returns empty list on NULL", {
  mock <- MockTransport$new()
  mock$set_response("get_tool_stats", NULL)
  rm <- ReasoningMemory$new(mock)

  expect_equal(rm$get_tool_stats(), list())
})

test_that("get_tool_stats passes tool_name filter", {
  mock <- MockTransport$new()
  mock$set_response("get_tool_stats", list())
  rm <- ReasoningMemory$new(mock)

  rm$get_tool_stats(tool_name = "lm")

  call <- mock$last_call()
  expect_equal(call$params$tool_name, "lm")
})

test_that("get_similar_traces sends all parameters", {
  mock <- MockTransport$new()
  mock$set_response("get_similar_traces", list())
  rm <- ReasoningMemory$new(mock)

  rm$get_similar_traces("test task", limit = 3L, success_only = FALSE)

  call <- mock$last_call()
  expect_equal(call$params$task, "test task")
  expect_equal(call$params$limit, 3L)
  expect_false(call$params$success_only)
})

test_that("get_similar_traces returns empty list on NULL", {
  mock <- MockTransport$new()
  mock$set_response("get_similar_traces", NULL)
  rm <- ReasoningMemory$new(mock)

  expect_equal(rm$get_similar_traces("x"), list())
})

test_that("trace and step metadata that is not a string is refused before any request", {
  not_a_string <- list(source = "app", count = 42)
  calls <- list(
    start_trace = function(rm) rm$start_trace("c1", "task", metadata = not_a_string),
    record_step = function(rm) rm$record_step("c1", "r", "a", metadata = not_a_string)
  )
  for (method in names(calls)) {
    mock <- MockTransport$new()

    expect_error(
      calls[[method]](ReasoningMemory$new(mock)),
      sprintf('^%s: metadata "count" must be a string$', method),
      class = "nams_validation_error"
    )
    expect_equal(mock$call_count(), 0)
  }
})

test_that("a metric that is not a single finite number is refused before any request", {
  values <- list(a_string = "fast", a_logical = TRUE, missing = NA_real_, not_a_number = NaN, infinite = Inf,
                 two_numbers = c(1, 2))
  for (name in names(values)) {
    mock <- MockTransport$new()
    metrics <- list(latency_ms = 820.5, tokens = values[[name]])

    expect_error(
      ReasoningMemory$new(mock)$complete_trace("t1", metrics = metrics),
      '^complete_trace: metric "tokens" must be a finite number$',
      class = "nams_validation_error", info = name
    )
    expect_equal(mock$call_count(), 0, info = name)
  }
})

# Nothing listens on the endpoint, so a request would fail with an httr2 error instead.
test_that("step search and the trace-message link stop on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  calls <- list(
    search_steps = function() client$reasoning$search_steps("hotels"),
    link_trace_to_message = function() client$reasoning$link_trace_to_message("t1", "m1")
  )
  for (method in names(calls)) {
    expect_error(calls[[method]](),
                 sprintf("^Method '%s' is not supported by BridgeTransport: it is REST-only$", method),
                 class = "nams_rest_only_error", info = method)
  }
})

test_that("a field that the bridge protocol lacks stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  rm <- client$reasoning
  calls <- list(
    list("start_trace", "metadata", function() rm$start_trace("c1", "task", metadata = list(channel = "web"))),
    list("start_trace", "triggered_by_message_id", function() rm$start_trace("c1", "task", triggered_by_message_id = "m1")),
    list("record_step", "trace_id", function() rm$record_step("c1", "r", "a", trace_id = "t1")),
    list("record_step", "metadata", function() rm$record_step("c1", "r", "a", metadata = list(model = "m"))),
    list("record_tool_call", "message_id", function() rm$record_tool_call("s1", "search", list(), message_id = "m1")),
    list("record_tool_call", "touched_entity_ids",
         function() rm$record_tool_call("s1", "search", list(), touched_entity_ids = "e1")),
    list("complete_trace", "error_kind", function() rm$complete_trace("t1", error_kind = "timeout")),
    list("complete_trace", "metrics", function() rm$complete_trace("t1", metrics = list(tokens = 1200))),
    list("complete_trace", "related_entity_ids", function() rm$complete_trace("t1", related_entity_ids = "e1")),
    list("get_similar_traces", "min_score", function() rm$get_similar_traces("task", min_score = 0.5)),
    list("get_similar_traces", "session_id", function() rm$get_similar_traces("task", session_id = "c1"))
  )
  for (call in calls) {
    expect_error(call[[3]](),
                 sprintf("^Method '%s' takes no '%s' on BridgeTransport: it is REST-only$", call[[1]], call[[2]]),
                 class = "nams_rest_only_error", info = paste(call[[1]], call[[2]]))
  }
})
