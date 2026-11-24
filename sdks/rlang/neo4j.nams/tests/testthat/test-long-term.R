# --- LongTermMemory unit tests (using MockTransport) ---

test_that("add_entity sends correct parameters", {
  mock <- MockTransport$new()
  mock$set_response("add_entity", list(
    id = "e-1", name = "Alice", type = "PERSON", created_at = "t"
  ))
  lt <- LongTermMemory$new(mock)

  result <- lt$add_entity("Alice", "PERSON", description = "Engineer")

  expect_equal(result$id, "e-1")
  expect_equal(result$name, "Alice")
  call <- mock$last_call()
  expect_equal(call$params$name, "Alice")
  expect_equal(call$params$entity_type, "PERSON")
  expect_equal(call$params$description, "Engineer")
})

test_that("add_entity omits description when NULL", {
  mock <- MockTransport$new()
  mock$set_response("add_entity", list(id = "e-1", name = "x", type = "OBJECT", created_at = "t"))
  lt <- LongTermMemory$new(mock)

  lt$add_entity("x", "OBJECT")

  call <- mock$last_call()
  expect_false("description" %in% names(call$params))
})

test_that("add_preference sends correct parameters", {
  mock <- MockTransport$new()
  mock$set_response("add_preference", list(id = "p-1", category = "theme", preference = "dark"))
  lt <- LongTermMemory$new(mock)

  result <- lt$add_preference("theme", "dark", context = "for coding")

  expect_equal(result$category, "theme")
  call <- mock$last_call()
  expect_equal(call$params$context, "for coding")
})

test_that("add_fact sends subject, predicate, obj", {
  mock <- MockTransport$new()
  mock$set_response("add_fact", list(
    id = "f-1", subject = "Alice", predicate = "WORKS_AT", object = "Acme"
  ))
  lt <- LongTermMemory$new(mock)

  result <- lt$add_fact("Alice", "WORKS_AT", "Acme")

  expect_equal(result$subject, "Alice")
  expect_equal(result$predicate, "WORKS_AT")
  expect_equal(result$object, "Acme")
  call <- mock$last_call()
  expect_equal(call$params$obj, "Acme")
})

test_that("search_entities returns list of entities", {
  mock <- MockTransport$new()
  mock$set_response("search_entities", list(
    list(id = "e1", name = "Alice", type = "PERSON", created_at = "t"),
    list(id = "e2", name = "Bob", type = "PERSON", created_at = "t")
  ))
  lt <- LongTermMemory$new(mock)

  results <- lt$search_entities("people")

  expect_equal(length(results), 2)
  expect_equal(results[[1]]$name, "Alice")
  expect_equal(results[[2]]$name, "Bob")
})

test_that("search_entities returns empty list on NULL", {
  mock <- MockTransport$new()
  mock$set_response("search_entities", NULL)
  lt <- LongTermMemory$new(mock)

  expect_equal(lt$search_entities("nothing"), list())
})

test_that("search_preferences passes category and limit", {
  mock <- MockTransport$new()
  mock$set_response("search_preferences", list())
  lt <- LongTermMemory$new(mock)

  lt$search_preferences("dark", category = "theme", limit = 5L)

  call <- mock$last_call()
  expect_equal(call$params$query, "dark")
  expect_equal(call$params$category, "theme")
  expect_equal(call$params$limit, 5L)
})

test_that("get_entity_by_name returns entity when found", {
  mock <- MockTransport$new()
  mock$set_response("get_entity_by_name", list(
    id = "e1", name = "Alice", type = "PERSON", created_at = "t"
  ))
  lt <- LongTermMemory$new(mock)

  result <- lt$get_entity_by_name("Alice")

  expect_equal(result$name, "Alice")
})

test_that("get_entity_by_name returns NULL when not found", {
  mock <- MockTransport$new()
  mock$set_response("get_entity_by_name", NULL)
  lt <- LongTermMemory$new(mock)

  expect_null(lt$get_entity_by_name("Unknown"))
})

test_that("get_related_entities passes all parameters", {
  mock <- MockTransport$new()
  mock$set_response("get_related_entities", list())
  lt <- LongTermMemory$new(mock)

  lt$get_related_entities("e1", relationship_type = "WORKS_AT", depth = 2L)

  call <- mock$last_call()
  expect_equal(call$params$entity_id, "e1")
  expect_equal(call$params$relationship_type, "WORKS_AT")
  expect_equal(call$params$depth, 2L)
})

test_that("get_related_entities reads the bare list of the bridge with no hops and no truncated", {
  mock <- MockTransport$new()
  mock$set_response("get_related_entities", list(list(id = "e2", name = "Acme", type = "ORGANIZATION")))

  related <- LongTermMemory$new(mock)$get_related_entities("e1")

  expect_equal(related$entities[[1]][c("id", "name", "hops")], list(id = "e2", name = "Acme", hops = NULL))
  expect_null(related$truncated)
})

test_that("get_related_entities on REST fails with NAMS's 404 for an entity outside the user's memory", {
  stub <- reply_stub(list(status = 404L, body = '{"error":"entity not found"}'))

  err <- tryCatch(stub_client(stub)$long_term$get_related_entities("e1", user_id = "alice"), error = function(e) e)

  expect_s3_class(err, "nams_transport_error")
  expect_equal(list(err$status, err$code), list(404L, "entity not found"))
})

test_that("add_relationship sends all parameters", {
  mock <- MockTransport$new()
  mock$set_response("add_relationship", list(
    id = "r1", source_id = "e1", target_id = "e2", relationship_type = "KNOWS"
  ))
  lt <- LongTermMemory$new(mock)

  result <- lt$add_relationship("e1", "e2", "KNOWS", properties = list(since = "2020"))

  expect_equal(result$source_id, "e1")
  call <- mock$last_call()
  expect_equal(call$params$properties$since, "2020")
})

test_that("a confidence above 1, or not a single finite number, is refused before any request", {
  values <- list(above_one = 1.5, not_a_number = NaN, infinite = Inf, minus_infinite = -Inf, missing = NA_real_,
                 a_string = "0.8", two_numbers = c(0.5, 0.6))
  for (name in names(values)) {
    mock <- MockTransport$new()

    expect_error(
      LongTermMemory$new(mock)$add_relationship("e1", "e2", "KNOWS", confidence = values[[name]]),
      "^add_relationship: confidence must be a finite number of at most 1$",
      class = "nams_validation_error", info = name
    )
    expect_equal(mock$call_count(), 0, info = name)
  }
})

test_that("a confidence of 1, or of 0 or below, which NAMS stores as 1, is sent", {
  mock <- MockTransport$new()
  mock$set_response("add_relationship", list(id = "r1", source_id = "e1", target_id = "e2",
                                             relationship_type = "KNOWS"))
  lt <- LongTermMemory$new(mock)

  for (confidence in c(1, 0, -0.5)) lt$add_relationship("e1", "e2", "KNOWS", confidence = confidence)

  expect_equal(vapply(mock$calls, function(call) call$params$confidence, numeric(1)), c(1, 0, -0.5))
})

test_that("merge_duplicate_entities sends IDs and canonical name", {
  mock <- MockTransport$new()
  mock$set_response("merge_duplicate_entities", list(
    id = "e1", name = "Alice Smith", type = "PERSON", canonical_name = "Alice", created_at = "t"
  ))
  lt <- LongTermMemory$new(mock)

  result <- lt$merge_duplicate_entities("e1", "e2", canonical_name = "Alice")

  expect_equal(result$canonical_name, "Alice")
  call <- mock$last_call()
  expect_equal(call$params$source_id, "e1")
  expect_equal(call$params$target_id, "e2")
  expect_equal(call$params$canonical_name, "Alice")
})

# --- add_entity against a REST stub ---

merged_reply <- list(status = 200L, body = '{"id":"e1","resolution":"merged","merged_into":"e1","confidence":0.93}')

test_that("add_entity returns the existing entity when NAMS merges the name", {
  stub <- reply_stub(merged_reply,
    list(status = 200L, body = '{"id":"e1","name":"Alice","type":"person","description":"A traveller"}'))

  e <- stub_client(stub)$long_term$add_entity("Alice Smith", "PERSON")

  expect_equal(stub_count(stub), 2)
  expect_equal(e[c("id", "name", "type", "description")],
               list(id = "e1", name = "Alice", type = "person", description = "A traveller"))
  expect_equal(e$resolution, list(outcome = "merged", merged_into = "e1", confidence = 0.93))
})

test_that("add_entity returns what was sent when the merged entity is gone", {
  stub <- reply_stub(merged_reply, list(status = 404L, body = '{"error":"entity not found"}'))

  e <- stub_client(stub)$long_term$add_entity("Alice Smith", "PERSON")

  expect_equal(e[c("id", "name", "type")], list(id = "e1", name = "Alice Smith", type = "PERSON"))
  expect_equal(e$resolution, list(outcome = "merged", merged_into = "e1", confidence = 0.93))
})

test_that("add_entity reads the merged entity in the memory of the user's add", {
  mock <- MockTransport$new()
  mock$set_response("add_entity", list(id = "e1", resolution = "merged", merged_into = "e1"))
  mock$set_response("get_entity", list(id = "e1", name = "Alice", type = "person", user_id = "alice"))

  LongTermMemory$new(mock)$add_entity("Alice Smith", "PERSON", user_id = "alice")

  expect_equal(mock$last_call(), list(method = "get_entity", params = list(entity_id = "e1", user_id = "alice")))
})

test_that("add_entity keeps the user of what was sent when the merged entity is gone", {
  stub <- reply_stub(merged_reply, list(status = 404L, body = '{"error":"entity not found"}'))

  e <- stub_client(stub)$long_term$add_entity("Alice Smith", "PERSON", user_id = "alice")

  expect_equal(e$user_id, "alice")
})

test_that("add_entity fails when the merged entity cannot be read", {
  stub <- reply_stub(merged_reply, list(status = 500L, body = '{"error":"internal"}'))

  err <- caught(stub_client(stub, max_retries = 0L)$long_term$add_entity("Alice Smith", "PERSON"))

  expect_s3_class(err, "nams_transport_error")
  expect_equal(err$status, 500L)
})

test_that("get_entity_by_name on REST returns the best of NAMS's matches", {
  stub <- reply_stub(list(status = 200L, body = paste0(
    '{"entities":[{"id":"e1","name":"Acme Corp","matchKind":"name"},',
    '{"id":"e2","name":"ACME","matchKind":"alias"}]}')))

  e <- stub_client(stub)$long_term$get_entity_by_name("Acme Corporation")

  expect_equal(e[c("id", "name")], list(id = "e1", name = "Acme Corp"))
})

test_that("get_entity_by_name on REST returns NULL when nothing matches", {
  stub <- reply_stub(list(status = 200L, body = '{"entities":[]}'))

  expect_null(stub_client(stub)$long_term$get_entity_by_name("Nobody"))
})

test_that("add_entity reports no resolution for a created answer", {
  stub <- reply_stub(list(status = 201L,
    body = '{"id":"e2","name":"Alice Smith","type":"PERSON","resolution":"review_pending","duplicate_of":"e1"}'))

  e <- stub_client(stub)$long_term$add_entity("Alice Smith", "PERSON")

  expect_equal(stub_count(stub), 1)
  expect_equal(e[c("id", "name")], list(id = "e2", name = "Alice Smith"))
  expect_null(e$resolution)
})

test_that("a time bound that is not a POSIXct stops with a nams_validation_error before any request", {
  mock <- MockTransport$new()
  lt <- LongTermMemory$new(mock)
  calls <- list(
    list("list_entities", "from", function() lt$list_entities(from = "2026-08-01")),
    list("list_entities", "to", function() lt$list_entities(to = as.Date("2026-08-01"))),
    list("get_entity_graph", "from", function() lt$get_entity_graph(from = as.POSIXct(NA))),
    list("get_entity_graph", "to", function() lt$get_entity_graph(to = 1754006400))
  )
  for (call in calls) {
    expect_error(call[[3]](), sprintf("^%s: %s must be a POSIXct time$", call[[1]], call[[2]]),
                 class = "nams_validation_error", info = paste(call[[1]], call[[2]]))
  }
  expect_equal(mock$call_count(), 0)
})
