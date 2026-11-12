test_that("snake_to_camel rewrites top-level keys", {
  expect_equal(snake_to_camel(list(user_id = "x")), list(userId = "x"))
})

test_that("snake_to_camel leaves camelCase unchanged", {
  expect_equal(snake_to_camel(list(userId = "x")), list(userId = "x"))
})

test_that("snake_to_camel handles nested objects", {
  result <- snake_to_camel(list(outer_key = list(inner_key = 1)))
  expect_equal(result, list(outerKey = list(innerKey = 1)))
})

test_that("snake_to_camel handles unnamed lists", {
  expect_equal(
    snake_to_camel(list(list(a_b = 1), list(c_d = 2))),
    list(list(aB = 1), list(cD = 2))
  )
})

test_that("snake_to_camel returns primitives unchanged", {
  expect_equal(snake_to_camel("hello"), "hello")
  expect_equal(snake_to_camel(42), 42)
  expect_null(snake_to_camel(NULL))
  expect_equal(snake_to_camel(TRUE), TRUE)
})

test_that("camel_to_snake rewrites top-level keys", {
  expect_equal(camel_to_snake(list(userId = "x")), list(user_id = "x"))
})

test_that("camel_to_snake leaves snake_case unchanged", {
  expect_equal(camel_to_snake(list(user_id = "x")), list(user_id = "x"))
})

test_that("camel_to_snake handles nested objects", {
  result <- camel_to_snake(list(outerKey = list(innerKey = 1)))
  expect_equal(result, list(outer_key = list(inner_key = 1)))
})

test_that("snake/camel roundtrip is idempotent", {
  original <- list(
    user_id = "alice",
    metadata = list(is_active = TRUE, tags = list("a", "b"))
  )
  expect_equal(camel_to_snake(snake_to_camel(original)), original)
})

test_that("a multi-word metadata key is sent as written", {
  metadata <- list(source_app = "web", traceId = "t-1")
  expect_equal(
    snake_to_camel(list(session_id = "s", metadata = metadata)),
    list(sessionId = "s", metadata = metadata)
  )
})

test_that("a multi-word metadata key is read back as written", {
  metadata <- list(source_app = "web", traceId = "t-1")
  expect_equal(
    camel_to_snake(list(conversationId = "c", metadata = metadata)),
    list(conversation_id = "c", metadata = metadata)
  )
})

test_that("a Cypher param is sent as written", {
  params <- list(user_id = "alice")
  expect_equal(
    snake_to_camel(list(cypher = "RETURN $user_id", params = params)),
    list(cypher = "RETURN $user_id", params = params)
  )
})

test_that("query row keys are read back as the columns name them", {
  columns <- list("entityName")
  rows <- list(list(entityName = "Alice"))
  expect_equal(
    camel_to_snake(list(columns = columns, rows = rows, hasMore = FALSE)),
    list(columns = columns, rows = rows, has_more = FALSE)
  )
})

test_that("a nested value inside metadata is kept as written", {
  metadata <- list(source_app = "web",
                   nested = list(innerKey = 1, outer_key = list(list(deepKey = 2))))
  expect_equal(
    snake_to_camel(list(messages = list(list(message_id = "m", metadata = metadata)))),
    list(messages = list(list(messageId = "m", metadata = metadata)))
  )
  expect_equal(
    camel_to_snake(list(messages = list(list(messageId = "m", metadata = metadata)))),
    list(messages = list(list(message_id = "m", metadata = metadata)))
  )
})

test_that("entity and relationship properties are kept as written", {
  properties <- list(home_city = "Zermatt", visitCount = 2)
  expect_equal(
    snake_to_camel(list(source_id = "a", properties = properties)),
    list(sourceId = "a", properties = properties)
  )
  expect_equal(
    camel_to_snake(list(sourceId = "a", properties = properties)),
    list(source_id = "a", properties = properties)
  )
})

test_that("tool-call arguments and result, and trace metrics, are kept as written", {
  args <- list(max_results = 3)
  result <- list(list(hitCount = 2))
  metrics <- list(latency_ms = 12)
  expect_equal(
    snake_to_camel(list(tool_name = "search", arguments = args, result = result, metrics = metrics)),
    list(toolName = "search", arguments = args, result = result, metrics = metrics)
  )
  expect_equal(
    camel_to_snake(list(toolName = "search", arguments = args, result = result, metrics = metrics)),
    list(tool_name = "search", arguments = args, result = result, metrics = metrics)
  )
})
