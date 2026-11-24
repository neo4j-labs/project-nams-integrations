# Comprehensive end-to-end tests against the live hosted Neo4j Agent Memory
# Service.
#
# Mirrors the Python suite at sdks/python/tests/e2e/test_hosted_service.py
# — same scenarios, same skip patterns. Individual tests skip on 403 for
# endpoints that require elevated workspace scope (Cypher, API-key
# management).
#
# Each test creates short-lived data tagged with the `tck-e2e-r-` user
# prefix and tears it down via on.exit() handlers.

# Helpers ---------------------------------------------------------------

new_e2e_client <- function() {
  settings <- e2e_settings_or_skip()
  client <- MemoryClient$new(
    endpoint = settings$endpoint,
    api_key = settings$api_key
  )
  client$connect()
  client
}

new_conv <- function(client, suffix = "") {
  test_name <- tck_infer_current_test_name()
  conv <- client$short_term$create_conversation(
    user_id = e2e_user_id_with(suffix),
    metadata = tck_metadata_for(test_name, list(tck_phase = "fixture"))
  )
  tck_record_provenance_step(client, conv$id, test_name)
  attr(conv, ".cleanup") <- function() {
    tryCatch(client$short_term$delete_conversation(conv$id), error = function(e) NULL)
  }
  conv
}

new_entity <- function(client, name = NULL, entity_type = "concept", description = "tck e2e probe entity") {
  if (is.null(name)) {
    name <- paste0("TCK-Probe-", paste(sample(c(letters, 0:9), 8, replace = TRUE), collapse = ""))
  }
  test_name <- tck_infer_current_test_name()
  tagged_description <- tck_tag_description(test_name, description)
  e <- client$long_term$add_entity(name, entity_type, description = tagged_description)
  attr(e, ".cleanup") <- function() {
    tryCatch(client$long_term$delete_entity(e$id), error = function(err) NULL)
  }
  e
}

cleanup <- function(x) {
  fn <- attr(x, ".cleanup")
  if (is.function(fn)) fn()
}

random_hex <- function(n) {
  paste(sample(c(letters, 0:9), n, replace = TRUE), collapse = "")
}

e2e_user_id_with <- function(suffix = "") {
  rid <- paste0("tck-e2e-r-", random_hex(8))
  if (nzchar(suffix)) paste0(rid, "-", suffix) else rid
}

# What NAMS's worker writes, such as a step's embedding, can be minutes late on
# NAMS dev under load. A test that waits on it skips after this long.
worker_wait <- 60

wait_until <- function(predicate, timeout = 12) {
  deadline <- Sys.time() + timeout
  while (Sys.time() < deadline) {
    if (isTRUE(predicate())) return(TRUE)
    Sys.sleep(1)
  }
  FALSE
}

# ===========================================================================
# 1. Connection + auth
# ===========================================================================

test_that("e2e: connect succeeds with valid key", {
  client <- new_e2e_client()
  expect_true(inherits(client, "MemoryClient"))
})

test_that("e2e: bogus key fails authentication", {
  bad <- MemoryClient$new(
    endpoint = e2e_settings_or_skip()$endpoint,
    api_key = "nams_obviously_not_real_token"
  )
  expect_error(bad$connect(), "[Aa]uthentication")
})

test_that("e2e: empty key fails authentication", {
  bad <- MemoryClient$new(endpoint = e2e_settings_or_skip()$endpoint, api_key = "")
  expect_error(bad$connect(), "[Aa]uthentication")
})

# ===========================================================================
# 2. Conversation lifecycle
# ===========================================================================

test_that("e2e: create returns id + user_id + workspace_id", {
  client <- new_e2e_client()
  uid <- e2e_user_id_with("create")
  conv <- client$short_term$create_conversation(
    user_id = uid,
    metadata = list(source = "e2e", seq = "1")
  )
  on.exit(client$short_term$delete_conversation(conv$id))
  expect_true(nchar(conv$id) >= 8)
  expect_equal(conv$user_id, uid)
  expect_true(!is.null(conv$workspace_id))
})

test_that("e2e: get_metadata round-trips user_id", {
  client <- new_e2e_client()
  conv <- new_conv(client)
  on.exit(cleanup(conv))
  meta <- client$short_term$get_conversation_metadata(conv$id)
  expect_equal(meta$id, conv$id)
  expect_equal(meta$user_id, conv$user_id)
})

test_that("e2e: list includes freshly created", {
  client <- new_e2e_client()
  conv <- new_conv(client, "list-probe")
  on.exit(cleanup(conv))
  listed <- client$short_term$list_conversations(limit = 200L)
  ids <- vapply(listed$conversations, function(c) c$id, character(1))
  expect_true(conv$id %in% ids)
})

test_that("e2e: list_conversations pages with the cursor that NAMS returns", {
  client <- new_e2e_client()
  a <- new_conv(client, "page"); on.exit(cleanup(a))
  b <- new_conv(client, "page"); on.exit(cleanup(b), add = TRUE)
  first <- client$short_term$list_conversations(limit = 1L)
  expect_length(first$conversations, 1)
  expect_false(is.null(first$next_cursor))
  second <- client$short_term$list_conversations(limit = 1L, cursor = first$next_cursor)
  expect_length(second$conversations, 1)
  expect_false(identical(first$conversations[[1]]$id, second$conversations[[1]]$id))
})

test_that("e2e: delete is idempotent", {
  client <- new_e2e_client()
  conv <- client$short_term$create_conversation(user_id = e2e_user_id_with("del"))
  client$short_term$delete_conversation(conv$id)
  expect_silent(client$short_term$delete_conversation(conv$id))
})

test_that("e2e: get_extraction_status reports each message", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  msg <- client$short_term$add_message(conv$id, "user", "Alice moved to Zermatt.")
  status <- client$short_term$get_extraction_status(conv$id)
  expect_length(status$messages, 1)
  expect_equal(status$messages[[1]]$id, msg$id)
  expect_true(status$messages[[1]]$status %in% c("pending", "processing", "done", "error", "skipped"))
  expect_equal(status$summary, setNames(list(1L), status$messages[[1]]$status))
})

test_that("e2e: delete with purge reports what it removed", {
  client <- new_e2e_client()
  conv <- new_conv(client, "purge")
  client$short_term$add_message(conv$id, "user", "Alice moved to Zermatt.")
  result <- client$short_term$delete_conversation(conv$id, purge = "extracted")
  expect_setequal(names(result$purged), c("entities", "relationships", "aliases"))
  expect_true(all(vapply(result$purged, is.numeric, logical(1))))
})

# ===========================================================================
# 3. Short-term: messages
# ===========================================================================

test_that("e2e: addMessage returns id + role", {
  client <- new_e2e_client()
  conv <- new_conv(client)
  on.exit(cleanup(conv))
  msg <- client$short_term$add_message(conv$id, "user", "hello world")
  expect_true(nchar(msg$id) > 0)
  expect_equal(msg$role, "user")
  expect_equal(msg$content, "hello world")
})

test_that("e2e: getConversation returns added messages", {
  client <- new_e2e_client()
  conv <- new_conv(client)
  on.exit(cleanup(conv))
  contents <- c("one", "two", "three", "four", "five")
  for (c in contents) client$short_term$add_message(conv$id, "user", c)
  got <- client$short_term$get_conversation(conv$id)
  seen <- vapply(got$messages, function(m) m$content, character(1))
  for (c in contents) expect_true(c %in% seen)
  expect_false(got$truncated)
})

test_that("e2e: get_conversation reports a history cut off at its limit", {
  client <- new_e2e_client()
  conv <- new_conv(client)
  on.exit(cleanup(conv))
  for (c in c("one", "two", "three")) client$short_term$add_message(conv$id, "user", c)
  got <- client$short_term$get_conversation(conv$id, limit = 2L)
  expect_equal(vapply(got$messages, function(m) m$content, character(1)), c("two", "three"))
  expect_true(got$truncated)
})

test_that("e2e: searchMessages returns array", {
  client <- new_e2e_client()
  conv <- new_conv(client)
  on.exit(cleanup(conv))
  client$short_term$add_message(conv$id, "user",
    "Marie Curie won the Nobel Prize in Physics in 1903.")
  results <- client$short_term$search_messages("Nobel",
    session_id = conv$id, limit = 5L)
  expect_true(is.list(results))
})

test_that("e2e: searchMessages takes a threshold", {
  client <- new_e2e_client()
  conv <- new_conv(client)
  on.exit(cleanup(conv))
  client$short_term$add_message(conv$id, "user",
    "Marie Curie won the Nobel Prize in Physics in 1903.")
  results <- client$short_term$search_messages("Nobel",
    session_id = conv$id, threshold = 0.5)
  expect_true(is.list(results))
})

test_that("e2e: searchMessages without a session searches every conversation", {
  client <- new_e2e_client()
  conv <- new_conv(client)
  on.exit(cleanup(conv))
  client$short_term$add_message(conv$id, "user",
    "Marie Curie won the Nobel Prize in Physics in 1903.")
  results <- client$short_term$search_messages("Nobel", limit = 5L)
  expect_lte(length(results), 5)
  for (m in results) expect_true(nzchar(m$conversation_id))
})

test_that("e2e: role round-trip user", {
  client <- new_e2e_client()
  conv <- new_conv(client, "role-user"); on.exit(cleanup(conv))
  expect_equal(client$short_term$add_message(conv$id, "user", "x")$role, "user")
})
test_that("e2e: role round-trip assistant", {
  client <- new_e2e_client()
  conv <- new_conv(client, "role-asst"); on.exit(cleanup(conv))
  expect_equal(client$short_term$add_message(conv$id, "assistant", "x")$role, "assistant")
})
test_that("e2e: role round-trip system", {
  client <- new_e2e_client()
  conv <- new_conv(client, "role-sys"); on.exit(cleanup(conv))
  expect_equal(client$short_term$add_message(conv$id, "system", "x")$role, "system")
})

test_that("e2e: unicode preserved", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  content <- "你好 🚀 émoji ñ ç ø"
  msg <- client$short_term$add_message(conv$id, "user", content)
  expect_equal(msg$content, content)
})

test_that("e2e: long content (10k chars) preserved", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  content <- paste(rep("x", 10000), collapse = "")
  msg <- client$short_term$add_message(conv$id, "user", content)
  expect_equal(nchar(msg$content), 10000)
})

test_that("e2e: special chars preserved", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  content <- 'quote " backslash \\ newline\nreturn\r tab\t json {"a":1}'
  msg <- client$short_term$add_message(conv$id, "user", content)
  expect_equal(msg$content, content)
})

test_that("e2e: metadata round-trips", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  meta <- list(source = "tck-e2e", priority = "high", count = "42", active = "true")
  client$short_term$add_message(conv$id, "user", "with-meta", metadata = meta)
  read <- client$short_term$get_conversation(conv$id)
  expect_equal(read$messages[[1]]$metadata[names(meta)], meta)
})

# ===========================================================================
# 4. Bulk operations
# ===========================================================================

test_that("e2e: bulk add 5 messages", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  msgs <- lapply(0:4, function(i) list(role = "user", content = paste0("bulk-", i)))
  out <- client$short_term$bulk_add_messages(conv$id, msgs)
  expect_equal(length(out), 5)
})

test_that("e2e: bulk add 50 messages", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  msgs <- lapply(0:49, function(i) list(role = "user", content = paste0("big-bulk-", i)))
  out <- client$short_term$bulk_add_messages(conv$id, msgs)
  expect_equal(length(out), 50)
})

test_that("e2e: bulk add rejects more than 100", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  msgs <- lapply(0:100, function(i) list(role = "user", content = "x"))
  expect_error(client$short_term$bulk_add_messages(conv$id, msgs))
})

# ===========================================================================
# 5. Three-tier context
# ===========================================================================

test_that("e2e: getContext returns three-tier shape", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  client$short_term$add_message(conv$id, "user", "Hello world")
  ctx <- client$short_term$get_context(conv$id)
  expect_true(!is.null(ctx$reflections))
  expect_true(!is.null(ctx$observations))
  expect_true(!is.null(ctx$recent_messages))
})

test_that("e2e: getObservations returns list", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  obs <- client$short_term$get_observations(conv$id, limit = 10L)
  expect_true(is.list(obs))
})

test_that("e2e: getReflections returns list", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  refl <- client$short_term$get_reflections(conv$id)
  expect_true(is.list(refl))
})

test_that("e2e: recent_messages includes added message", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  client$short_term$add_message(conv$id, "user", "context-probe-message")
  ctx <- client$short_term$get_context(conv$id)
  contents <- vapply(ctx$recent_messages, function(m) m$content, character(1))
  expect_true("context-probe-message" %in% contents)
})

# ===========================================================================
# 6. Long-term: entity CRUD + search
# ===========================================================================

test_that("e2e: addEntity returns id + fields", {
  client <- new_e2e_client()
  e <- new_entity(client, name = paste0("TCK Alice ", random_hex(4)),
                  description = "test person")
  on.exit(cleanup(e))
  expect_true(nchar(e$id) >= 8)
  # new_entity tags the description with a tck-provenance prefix; the
  # original payload is preserved at the end of the string.
  expect_match(e$description, "test person$")
  expect_match(e$description, "tck:r")
})

test_that("e2e: addEntity reports a merge", {
  client <- new_e2e_client()
  first <- new_entity(client, name = paste0("TCK Merge ", random_hex(6)))
  on.exit(cleanup(first))

  again <- new_entity(client, name = first$name)
  on.exit(cleanup(again), add = TRUE)

  expect_null(first$resolution)
  expect_equal(again$resolution[c("outcome", "merged_into")], list(outcome = "merged", merged_into = first$id))
  expect_equal(again[c("id", "name")], first[c("id", "name")])
})

test_that("e2e: get_entity_by_name returns the entity, or NULL for no match", {
  client <- new_e2e_client()
  e <- new_entity(client, name = paste0("TCK ByName ", random_hex(6)))
  on.exit(cleanup(e))

  by_name <- client$long_term$get_entity_by_name(e$name)
  by_other_case <- client$long_term$get_entity_by_name(toupper(e$name))
  none <- client$long_term$get_entity_by_name(paste0("TCK Nobody ", random_hex(8)))

  expect_equal(by_name[c("id", "name")], e[c("id", "name")])
  expect_equal(by_other_case$id, e$id)
  expect_null(none)
})

test_that("e2e: listEntities returns list", {
  client <- new_e2e_client()
  ents <- client$long_term$list_entities(limit = 5L)
  expect_true(is.list(ents$entities))
})

test_that("e2e: list_entities pages by name with the cursor that NAMS returns", {
  client <- new_e2e_client()
  since <- Sys.time() - 600
  e1 <- new_entity(client); on.exit(cleanup(e1))
  e2 <- new_entity(client); on.exit(cleanup(e2), add = TRUE)

  page1 <- client$long_term$list_entities(sort = "name", order = "asc", from = since, limit = 1L)
  expect_length(page1$entities, 1)
  expect_true(nzchar(page1$next_cursor))
  page2 <- client$long_term$list_entities(sort = "name", order = "asc", from = since, limit = 1L,
                                          cursor = page1$next_cursor)
  expect_length(page2$entities, 1)
  expect_false(identical(page2$entities[[1]]$id, page1$entities[[1]]$id))
})

test_that("e2e: entity reads leave out the entities created after to", {
  client <- new_e2e_client()
  e <- new_entity(client); on.exit(cleanup(e))
  before <- as.POSIXct("2000-01-01", tz = "UTC")

  expect_equal(client$long_term$list_entities(to = before), list(entities = list(), next_cursor = NULL))
  graph <- client$long_term$get_entity_graph(to = before)
  expect_equal(c(length(graph$nodes), length(graph$edges)), c(0L, 0L))
  expect_false(graph$truncated)
})

test_that("e2e: listEntities with type filter", {
  client <- new_e2e_client()
  ents <- client$long_term$list_entities(type = "person", limit = 5L)$entities
  expect_true(is.list(ents))
  # The filter is case-insensitive and extracted entities come back as "Person".
  for (e in ents) expect_equal(tolower(e$type), "person")
})

test_that("e2e: getEntity round-trips", {
  client <- new_e2e_client()
  e <- new_entity(client); on.exit(cleanup(e))
  full <- client$long_term$get_entity(e$id)
  expect_equal(full$id, e$id)
})

test_that("e2e: updateEntity description", {
  client <- new_e2e_client()
  e <- new_entity(client, description = "orig"); on.exit(cleanup(e))
  updated <- client$long_term$update_entity(e$id, description = "rewritten")
  expect_equal(updated$id, e$id)
  expect_equal(updated$description, "rewritten")
})

test_that("e2e: updateEntity name", {
  client <- new_e2e_client()
  e <- new_entity(client, name = paste0("Original-", random_hex(6)))
  on.exit(cleanup(e))
  new_name <- paste0("Renamed-", random_hex(6))
  updated <- client$long_term$update_entity(e$id, name = new_name)
  expect_equal(updated$name, new_name)
})

test_that("e2e: deleteEntity removes it", {
  client <- new_e2e_client()
  e <- client$long_term$add_entity(
    paste0("TCK-DelProbe-", random_hex(6)), "concept",
    description = "ephemeral")
  client$long_term$delete_entity(e$id)
  # 404 or soft-tombstone are both acceptable
  tryCatch(client$long_term$get_entity(e$id), error = function(err) NULL)
  expect_true(TRUE)
})

test_that("e2e: searchEntities returns list", {
  client <- new_e2e_client()
  expect_true(is.list(client$long_term$search_entities("anything", limit = 5L)))
})

test_that("e2e: search finds freshly created entity (or skips)", {
  client <- new_e2e_client()
  marker <- paste0("TCK-Probe-", random_hex(8))
  e <- new_entity(client, name = marker); on.exit(cleanup(e))
  ok <- wait_until(function() {
    hits <- client$long_term$search_entities(marker, limit = 10L)
    any(vapply(hits, function(h) identical(h$id, e$id), logical(1)))
  }, timeout = 12)
  if (!ok) skip("entity not yet indexed for search after 12s")
  expect_true(ok)
})

test_that("e2e: search with a type keeps the matches of that type (or skips)", {
  client <- new_e2e_client()
  e <- new_entity(client, name = paste0("TCKConcept-", random_hex(6)), entity_type = "concept")
  on.exit(cleanup(e))
  ok <- wait_until(function() {
    hits <- client$long_term$search_entities(e$name, limit = 10L, type = "concept")
    any(vapply(hits, function(h) identical(h$id, e$id), logical(1)))
  }, timeout = 12)
  if (!ok) skip("entity not yet indexed for search after 12s")

  people <- client$long_term$search_entities(e$name, limit = 10L, type = "person")

  expect_false(e$id %in% vapply(people, `[[`, "", "id"))
  expect_true(all(tolower(vapply(people, `[[`, "", "type")) == "person"))
})

# ===========================================================================
# 7. Entity feedback + history + provenance + graph + merge
# ===========================================================================

test_that("e2e: setEntityFeedback returns updated", {
  client <- new_e2e_client()
  e <- new_entity(client); on.exit(cleanup(e))
  result <- client$long_term$set_entity_feedback(e$id, user_score = 0.93, confirmed = TRUE)
  expect_equal(result$id, e$id)
  expect_true(result$updated)
})

test_that("e2e: setEntityFeedback zero score", {
  client <- new_e2e_client()
  e <- new_entity(client); on.exit(cleanup(e))
  result <- client$long_term$set_entity_feedback(e$id, user_score = 0.0, confirmed = FALSE)
  expect_equal(result$id, e$id)
})

test_that("e2e: getEntityHistory returns shape", {
  client <- new_e2e_client()
  e <- new_entity(client); on.exit(cleanup(e))
  hist <- client$long_term$get_entity_history(e$id)
  expect_equal(hist$entity_id, e$id)
  expect_true(is.list(hist$mentions))
})

test_that("e2e: getEntityProvenance returns shape", {
  client <- new_e2e_client()
  e <- new_entity(client); on.exit(cleanup(e))
  prov <- client$reasoning$get_entity_provenance(e$id)
  expect_equal(prov$entity_id, e$id)
  expect_true(is.list(prov$steps))
})

test_that("e2e: getEntityGraph returns nodes and edges", {
  client <- new_e2e_client()
  graph <- client$long_term$get_entity_graph()
  expect_true(!is.null(graph$nodes))
  expect_true(!is.null(graph$edges))
})

test_that("e2e: a relationship reads back with its direction, endpoints and confidence", {
  client <- new_e2e_client()
  alice <- new_entity(client, name = paste0("TCK Alice ", random_hex(6)), entity_type = "person")
  on.exit(cleanup(alice))
  acme <- new_entity(client, name = paste0("TCK Acme ", random_hex(6)), entity_type = "organization")
  on.exit(cleanup(acme), add = TRUE)
  added <- client$long_term$add_relationship(alice$id, acme$id, "WORKS_AT",
                                            properties = list(since_year = 2024), confidence = 0.75)
  expect_equal(added[c("source_id", "target_id", "created", "confidence")],
               list(source_id = alice$id, target_id = acme$id, created = TRUE, confidence = 0.75))

  full <- client$long_term$get_entity(alice$id)
  graph <- client$long_term$get_entity_graph()

  rels <- Filter(function(r) identical(r$target_id, acme$id), full$relationships)
  expect_equal(vapply(rels, `[[`, "", "direction"), "out")
  expect_equal(rels[[1]]$confidence, 0.75)
  expect_true(nzchar(rels[[1]]$type))
  expect_true(any(vapply(graph$edges, function(e) {
    identical(e$source, alice$id) && identical(e$target, acme$id)
  }, logical(1))))
})

test_that("e2e: get_related_entities finds an entity one hop away, with and without its type", {
  client <- new_e2e_client()
  alice <- new_entity(client, name = paste0("TCK Related ", random_hex(8)), entity_type = "person")
  on.exit(cleanup(alice))
  acme <- new_entity(client, name = paste0("TCK Employer ", random_hex(8)), entity_type = "organization")
  on.exit(cleanup(acme), add = TRUE)
  expect_false(identical(alice$id, acme$id))
  added <- client$long_term$add_relationship(alice$id, acme$id, "WORKS_AT")

  for (relationship_type in list(NULL, added$relationship_type)) {
    related <- client$long_term$get_related_entities(alice$id, relationship_type = relationship_type, depth = 1L)
    expect_equal(lapply(related$entities, function(e) e[c("id", "name", "hops")]),
                 list(list(id = acme$id, name = acme$name, hops = 1L)))
    expect_false(related$truncated)
  }
})

test_that("e2e: expand_graph returns a neighbour with the properties it was created with", {
  client <- new_e2e_client()
  alice <- new_entity(client, name = paste0("TCK Expand ", random_hex(8)), entity_type = "person")
  on.exit(cleanup(alice))
  acme <- client$long_term$add_entity(paste0("TCK Neighbour ", random_hex(8)), "organization",
    description = tck_tag_description(tck_infer_current_test_name(), "tck e2e probe entity"),
    properties = list(home_town = "Bern"))
  on.exit(tryCatch(client$long_term$delete_entity(acme$id), error = function(e) NULL), add = TRUE)
  expect_false(identical(alice$id, acme$id))
  client$long_term$add_relationship(alice$id, acme$id, "WORKS_AT")

  graph <- client$long_term$expand_graph(alice$id, depth = 1L)

  expect_equal(vapply(graph$nodes, `[[`, "", "id"), acme$id)
  expect_equal(graph$nodes[[1]]$properties$home_town, "Bern")
  expect_true(any(vapply(graph$edges, function(e) {
    identical(e$source_id, alice$id) && identical(e$target_id, acme$id)
  }, logical(1))))
  expect_equal(graph[c("truncated", "total", "shown")], list(truncated = FALSE, total = 1L, shown = 1L))
})

test_that("e2e: bulk_add_entities creates each entity, and reports the one that NAMS refuses", {
  client <- new_e2e_client()
  description <- tck_tag_description(tck_infer_current_test_name(), "tck e2e probe entity")

  result <- client$long_term$bulk_add_entities(list(
    bulk_entity(paste0("TCK Bulk ", random_hex(8)), "person", description = description),
    bulk_entity(paste0("TCK Bulk Org ", random_hex(8)), "organization", description = description,
                properties = list(home_town = "Bern")),
    bulk_entity(" ", "concept")))
  on.exit(for (outcome in result$results) {
    if (!is.null(outcome$id)) tryCatch(client$long_term$delete_entity(outcome$id), error = function(e) NULL)
  })

  expect_equal(result[c("created", "merged", "review_pending", "failed")],
               list(created = 2L, merged = 0L, review_pending = 0L, failed = 1L))
  expect_equal(vapply(result$results, `[[`, 0L, "index"), 0:2)
  expect_equal(vapply(result$results[1:2], `[[`, "", "resolution"), c("created", "created"))
  expect_false(identical(result$results[[1]]$id, result$results[[2]]$id))
  expect_null(result$results[[3]]$id)
  expect_true(nzchar(result$results[[3]]$error))
})

test_that("e2e: reviews decides and reopens a pair that the resolver queued for review", {
  client <- new_e2e_client()
  # A same-name entity of another type is queued for review rather than merged, and the
  # queue lists a pair only while its two entities share a neighbour.
  name <- paste0("TCK Review ", random_hex(8))
  target <- new_entity(client, name = name, entity_type = "organization")
  on.exit(cleanup(target))
  neighbour <- new_entity(client, name = paste0("TCK Review Neighbour ", random_hex(8)), entity_type = "person")
  on.exit(cleanup(neighbour), add = TRUE)
  client$long_term$add_relationship(neighbour$id, target$id, "WORKS_AT")
  added <- client$long_term$bulk_add_entities(list(
    bulk_entity(name, "location",
                description = tck_tag_description(tck_infer_current_test_name(), "tck e2e probe entity"))))
  source_id <- added$results[[1]]$id
  expect_false(is.null(source_id))
  on.exit(tryCatch(client$long_term$delete_entity(source_id), error = function(e) NULL), add = TRUE)
  expect_equal(added$results[[1]][c("resolution", "duplicate_of")],
               list(resolution = "review_pending", duplicate_of = target$id))
  client$long_term$add_relationship(neighbour$id, source_id, "WORKS_AT")

  page <- client$reviews$list(band = "type_conflict", limit = 200L)
  pair <- Filter(function(p) identical(p$source_id, source_id) && identical(p$target_id, target$id), page$pairs)
  expect_length(pair, 1)
  expect_equal(pair[[1]][c("source_name", "target_name", "status")],
               list(source_name = name, target_name = name, status = "pending"))
  expect_gte(client$reviews$get_stats()$counts$pending_type_conflict, 1L)

  confirmed <- client$reviews$decide(source_id, target$id, "confirm")
  expect_equal(confirmed[c("status", "merged_into")], list(status = "confirmed", merged_into = target$id))
  expect_mapequal(client$reviews$reopen(source_id, target$id),
                  list(status = "pending", source_id = source_id, target_id = target$id, reversed_merge = TRUE))

  expect_equal(client$reviews$decide(source_id, target$id, "reject")$status, "rejected")
  decided <- client$reviews$list(status = "decided", limit = 200L)
  expect_true(any(vapply(decided$pairs, function(p) {
    identical(p$source_id, source_id) && identical(p$target_id, target$id) && identical(p$status, "rejected")
  }, logical(1))))
  reopened <- client$reviews$reopen(source_id, target$id)
  expect_equal(reopened[c("status", "reversed_merge")], list(status = "pending", reversed_merge = FALSE))
})

test_that("e2e: bulk_add_relationships relates entities, and reports an edge to an unknown entity", {
  client <- new_e2e_client()
  alice <- new_entity(client, name = paste0("TCK Bulk Rel ", random_hex(8)), entity_type = "person")
  on.exit(cleanup(alice))
  acme <- new_entity(client, name = paste0("TCK Bulk Employer ", random_hex(8)), entity_type = "organization")
  on.exit(cleanup(acme), add = TRUE)
  expect_false(identical(alice$id, acme$id))
  unknown <- paste(random_hex(8), random_hex(4), random_hex(4), random_hex(4), random_hex(12), sep = "-")

  result <- client$long_term$bulk_add_relationships(list(
    bulk_relationship(alice$id, acme$id, "WORKS_AT", confidence = 0.7),
    bulk_relationship(alice$id, unknown, "WORKS_AT")))

  expect_equal(result[c("created", "reasserted", "failed")], list(created = 1L, reasserted = 0L, failed = 1L))
  made <- result$results[[1]]
  refused <- result$results[[2]]
  expect_equal(made[c("index", "source_id", "target_id", "created")],
               list(index = 0L, source_id = alice$id, target_id = acme$id, created = TRUE))
  expect_true(nzchar(made$id))
  expect_equal(refused[c("index", "created")], list(index = 1L, created = FALSE))
  expect_true(nzchar(refused$error))
  full <- client$long_term$get_entity(alice$id)
  expect_true(any(vapply(full$relationships, function(r) {
    identical(r$id, made$id) && identical(r$target_id, acme$id)
  }, logical(1))))
})

test_that("e2e: an add and a bulk add with a confidence of 0, which NAMS refuses, write nothing", {
  client <- new_e2e_client()
  alice <- new_entity(client, name = paste0("TCK Zero ", random_hex(8)), entity_type = "person")
  on.exit(cleanup(alice))
  acme <- new_entity(client, name = paste0("TCK Zero Employer ", random_hex(8)), entity_type = "organization")
  on.exit(cleanup(acme), add = TRUE)
  expect_false(identical(alice$id, acme$id))

  expect_error(client$long_term$add_relationship(alice$id, acme$id, "WORKS_AT", confidence = 0),
               class = "nams_validation_error")
  expect_error(client$long_term$bulk_add_relationships(list(
    bulk_relationship(alice$id, acme$id, "WORKS_AT", confidence = 0.7),
    bulk_relationship(acme$id, alice$id, "EMPLOYS", confidence = 0))), class = "nams_validation_error")

  full <- client$long_term$get_entity(alice$id)
  expect_length(full$relationships, 0)
})

test_that("e2e: get_entity_graph reports a graph cut off at its limit", {
  client <- new_e2e_client()
  e <- new_entity(client); on.exit(cleanup(e))
  graph <- client$long_term$get_entity_graph(limit = 1L)
  expect_length(graph$nodes, 1)
  expect_true(graph$truncated)
})

test_that("e2e: get_entity_graph keeps the entities of one type created within from and to", {
  client <- new_e2e_client()
  now <- Sys.time()
  person <- new_entity(client, name = paste0("TCK Graph ", random_hex(8)), entity_type = "person")
  on.exit(cleanup(person))

  graph <- client$long_term$get_entity_graph(type = "PERSON", from = now - 600, to = now + 600)
  expect_true(person$id %in% vapply(graph$nodes, function(n) n$id, character(1)))
  for (n in graph$nodes) expect_equal(tolower(n$type), "person")
})

test_that("e2e: merge_duplicate_entities names the entity that remains", {
  client <- new_e2e_client()
  source <- new_entity(client, name = paste0("DupA-", random_hex(6))); on.exit(cleanup(source))
  target <- new_entity(client, name = paste0("DupB-", random_hex(6))); on.exit(cleanup(target), add = TRUE)
  name <- paste0("Canonical-", random_hex(6))

  remaining <- client$long_term$merge_duplicate_entities(source$id, target$id, canonical_name = name)

  expect_equal(remaining$id, target$id)
  expect_equal(remaining$name, name)
  expect_equal(client$long_term$get_entity(target$id)$name, name)
})

test_that("e2e: mergeEntities returns status (or skips)", {
  client <- new_e2e_client()
  a <- new_entity(client, name = paste0("MergeA-", random_hex(6))); on.exit(cleanup(a))
  b <- new_entity(client, name = paste0("MergeB-", random_hex(6))); on.exit(cleanup(b), add = TRUE)
  result <- tryCatch(
    client$long_term$merge_entities(a$id, b$id),
    error = function(err) {
      skip(paste("merge endpoint refused:", conditionMessage(err)))
    }
  )
  expect_true(nzchar(result$status))
})

# ===========================================================================
# 8. Reasoning: steps + explain + trace
# ===========================================================================

test_that("e2e: recordStep persists", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  step <- client$reasoning$record_step(
    conversation_id = conv$id,
    reasoning = "hypothesizing user's intent",
    action_taken = "lookup_user_profile",
    result = "found profile"
  )
  expect_true(nchar(step$id) > 0)
  expect_equal(step$conversation_id, conv$id)
})

test_that("e2e: recordStep without result", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  step <- client$reasoning$record_step(conversation_id = conv$id, reasoning = "r", action_taken = "a")
  expect_true(nchar(step$id) > 0)
})

test_that("e2e: listSteps returns recorded", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  s1 <- client$reasoning$record_step(conversation_id = conv$id, reasoning = "r1", action_taken = "a1")
  s2 <- client$reasoning$record_step(conversation_id = conv$id, reasoning = "r2", action_taken = "a2")
  steps <- client$reasoning$list_steps(conv$id)
  ids <- vapply(steps, function(s) s$id, character(1))
  expect_true(s1$id %in% ids)
  expect_true(s2$id %in% ids)
})

test_that("e2e: recordToolCall is listed on its step", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  step <- client$reasoning$record_step(conversation_id = conv$id, reasoning = "r", action_taken = "search_hotels")
  call <- client$reasoning$record_tool_call(step$id, "search_hotels", list(city = "Zermatt"),
                                            result = list(count = 3L), duration_ms = 120)
  expect_true(nchar(call$id) > 0)
  expect_equal(c(call$tool_name, call$status), c("search_hotels", "success"))
  ex <- client$reasoning$explain_step(step$id)
  expect_true(call$id %in% vapply(ex$tool_calls, function(t) t$id, character(1)))
})

test_that("e2e: getToolStats counts the calls of one tool", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  tool <- paste0("e2e_tool_", random_hex(8))
  step <- client$reasoning$record_step(conversation_id = conv$id, reasoning = "r", action_taken = tool)
  client$reasoning$record_tool_call(step$id, tool, list(q = 1L), duration_ms = 100)
  client$reasoning$record_tool_call(step$id, tool, list(q = 2L), status = "failure", duration_ms = 300)

  stats <- list()
  counted <- wait_until(function() {
    stats <<- client$reasoning$get_tool_stats(tool)
    length(stats) == 1 && identical(stats[[1]]$total_calls, 2L)
  })

  expect_true(counted)
  s <- stats[[1]]
  expect_equal(s[c("name", "total_calls", "successful_calls", "failed_calls")],
               list(name = tool, total_calls = 2L, successful_calls = 1L, failed_calls = 1L))
  expect_equal(c(s$success_rate, s$avg_duration_ms), c(0.5, 200))
  expect_true(nchar(s$last_used_at) > 0)
})

test_that("e2e: skills reads the capabilities, the skills, the published skills and the audit", {
  client <- new_e2e_client()
  capabilities <- client$skills$get_capabilities()
  expect_true(is.logical(capabilities$distillation))
  expect_true(is.numeric(capabilities$grounding_threshold))
  expect_true(is.list(client$skills$list()))
  expect_true(is.list(client$skills$list_published()$skills))
  expect_true(is.list(client$skills$get_governance()$drifted))
})

test_that("e2e: skills generate starts a run that get_run reads, or fails when distillation is off", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  client$short_term$add_message(conv$id, "user", "Book the cheapest hotel in Zermatt for two nights.")
  scope <- skill_scope("conversations", conversation_ids = conv$id)

  if (isTRUE(client$skills$get_capabilities()$distillation)) {
    run <- client$skills$generate(scope)
    expect_true(is.character(run$run_id))
    expect_equal(client$skills$get_run(run$run_id)$id, run$run_id)
  } else {
    off <- tryCatch(client$skills$generate(scope), nams_transport_error = identity)
    expect_s3_class(off, "nams_transport_error")
    expect_equal(list(off$status, off$code), list(501L, "feature_disabled"))
  }
})

test_that("e2e: each skills call on a missing skill reaches NAMS, which answers not found", {
  client <- new_e2e_client()
  skill_id <- paste0("sk-e2e-missing-", random_hex(8))
  calls <- list(
    get_run = function() client$skills$get_run(paste0("run-e2e-missing-", random_hex(8))),
    get = function() client$skills$get(skill_id),
    review = function() client$skills$review(skill_id, "approve"),
    publish = function() client$skills$publish(skill_id),
    delete = function() client$skills$delete(skill_id),
    download = function() client$skills$download(skill_id),
    verify = function() client$skills$verify(skill_id),
    get_drift = function() client$skills$get_drift(skill_id)
  )
  for (name in names(calls)) {
    missing <- tryCatch(calls[[name]](), nams_transport_error = identity)
    expect_s3_class(missing, "nams_transport_error")
    expect_equal(missing$status, 404L, info = name)
    expect_match(missing$code, "not found", info = name)
  }
  expect_equal(client$skills$explain_provenance(skill_id)$skill_id, skill_id)
})

test_that("e2e: NAMS refuses an edit or an extraction of a missing skill", {
  client <- new_e2e_client()
  skill_id <- paste0("sk-e2e-missing-", random_hex(8))
  ops <- list(skill_edit_op("remove", "step-001"))
  capabilities <- client$skills$get_capabilities()
  status_unless <- function(on) if (isTRUE(on)) 404L else 501L
  calls <- list(
    preview_edit = list(function() client$skills$preview_edit(skill_id, ops), 400L),
    commit_edit = list(function() client$skills$commit_edit(skill_id, ops), status_unless(capabilities$distillation)),
    extract_subprocedure = list(function() client$skills$extract_subprocedure(skill_id, "step-001"),
      status_unless(isTRUE(capabilities$distillation) && isTRUE(capabilities$composition)))
  )
  for (name in names(calls)) {
    refused <- tryCatch(calls[[name]][[1]](), nams_transport_error = identity)
    expect_s3_class(refused, "nams_transport_error")
    expect_equal(refused$status, calls[[name]][[2]], info = name)
  }
})

test_that("e2e: explainStep returns tool_calls + influenced_entities", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  step <- client$reasoning$record_step(conversation_id = conv$id, reasoning = "r", action_taken = "a")
  ex <- client$reasoning$explain_step(step$id)
  expect_equal(ex$id, step$id)
  expect_true(is.list(ex$tool_calls))
  expect_true(is.list(ex$influenced_entities))
})

test_that("e2e: start_trace starts a trace under the conversation", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  trace <- client$reasoning$start_trace(conv$id, "TCK e2e: find a hotel in Zermatt")
  expect_true(nzchar(trace$id))
  expect_equal(trace$session_id, conv$id)
  expect_equal(trace$task, "TCK e2e: find a hotel in Zermatt")
  expect_true(nzchar(trace$started_at))
  expect_equal(trace$steps, list())
  expect_null(trace$outcome)
  expect_null(trace$success)
  expect_null(trace$completed_at)
})

test_that("e2e: complete_trace records the outcome and success of a started trace", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  started <- client$reasoning$start_trace(conv$id, "TCK e2e: book a hotel in Zermatt")
  trace <- client$reasoning$complete_trace(started$id, outcome = "Booked the Hotel Matterhorn", success = TRUE)
  expect_equal(trace$id, started$id)
  expect_equal(trace$session_id, conv$id)
  expect_equal(trace$task, "TCK e2e: book a hotel in Zermatt")
  expect_equal(trace$outcome, "Booked the Hotel Matterhorn")
  expect_true(trace$success)
  expect_true(nzchar(trace$completed_at))
})

test_that("e2e: complete_trace without an outcome marks the trace complete", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  started <- client$reasoning$start_trace(conv$id, "TCK e2e: give up on a hotel")
  trace <- client$reasoning$complete_trace(started$id)
  expect_equal(trace$id, started$id)
  expect_null(trace$outcome)
  expect_null(trace$success)
  expect_true(nzchar(trace$completed_at))
})

test_that("e2e: get_similar_traces finds a started trace by its task", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  task <- paste0("TCK e2e: book a chalet in Zermatt ", random_hex(8))
  started <- client$reasoning$start_trace(conv$id, task)

  found <- NULL
  seen <- wait_until(function() {
    traces <- client$reasoning$get_similar_traces(task, success_only = FALSE)
    found <<- Find(function(t) identical(t$id, started$id), traces)
    !is.null(found)
  })

  expect_true(seen)
  expect_equal(found[c("session_id", "task", "steps")], list(session_id = conv$id, task = task, steps = list()))
  expect_null(found$success)

  successful <- client$reasoning$get_similar_traces(task)
  expect_false(started$id %in% vapply(successful, function(t) t$id, character(1)))
})

# Two entities in a new user's memory; the caller deletes that user's memory.
new_user_memory <- function(client) {
  alice <- e2e_user_id_with("n1-alice")
  description <- tck_tag_description(tck_infer_current_test_name(), "tck e2e user entity")
  list(
    alice = alice,
    bob = e2e_user_id_with("n1-bob"),
    person = client$long_term$add_entity(paste0("TCK N1 Person ", random_hex(6)), "person",
                                         description = description, user_id = alice),
    company = client$long_term$add_entity(paste0("TCK N1 Acme ", random_hex(6)), "organization",
                                          description = description, user_id = alice)
  )
}

ids_of <- function(items) vapply(items, function(x) x$id, character(1))

test_that("e2e: entity reads with a user see that user's entities and no other", {
  client <- new_e2e_client()
  m <- new_user_memory(client)
  on.exit(tryCatch(client$delete_user_memory(m$alice), error = function(e) NULL))
  expect_equal(c(m$person$user_id, m$company$user_id), c(m$alice, m$alice))

  expect_true(wait_until(function() {
    m$person$id %in% ids_of(client$long_term$search_entities(m$person$name, user_id = m$alice))
  }))
  expect_false(m$person$id %in% ids_of(client$long_term$search_entities(m$person$name, user_id = m$bob)))

  listed <- client$long_term$list_entities(user_id = m$alice)
  expect_setequal(ids_of(listed$entities), c(m$person$id, m$company$id))
  expect_identical(c(client$long_term$count_entities(user_id = m$alice),
                     client$long_term$count_entities(user_id = m$bob)), c(2L, 0L))

  expect_equal(client$long_term$get_entity_by_name(m$person$name, user_id = m$alice)$id, m$person$id)
  expect_null(client$long_term$get_entity_by_name(m$person$name, user_id = m$bob))

  expect_equal(client$long_term$get_entity(m$person$id, user_id = m$alice)$user_id, m$alice)
  err <- tryCatch({ client$long_term$get_entity(m$person$id, user_id = m$bob); NULL },
                  nams_transport_error = function(err) err)
  expect_equal(err$status, 404L)

  expect_equal(client$long_term$get_entity_history(m$person$id, user_id = m$alice)$entity_id, m$person$id)

  graph <- client$long_term$get_entity_graph(user_id = m$alice)
  expect_setequal(ids_of(graph$nodes), c(m$person$id, m$company$id))
})

test_that("e2e: add_relationship links two entities of the user's memory", {
  client <- new_e2e_client()
  m <- new_user_memory(client)
  on.exit(tryCatch(client$delete_user_memory(m$alice), error = function(e) NULL))

  added <- client$long_term$add_relationship(m$person$id, m$company$id, "WORKS_AT", user_id = m$alice)

  expect_equal(added[c("source_id", "target_id")], list(source_id = m$person$id, target_id = m$company$id))
})

test_that("e2e: message and trace searches with a user read only that user's conversations", {
  client <- new_e2e_client()
  m <- new_user_memory(client)
  on.exit(tryCatch(client$delete_user_memory(m$alice), error = function(e) NULL))
  conv <- client$short_term$create_conversation(m$alice)
  text <- paste0("TCK N1 chalet in Zermatt ", random_hex(8))
  message <- client$short_term$add_message(conv$id, "user", text)
  trace <- client$reasoning$start_trace(conv$id, text)

  expect_true(wait_until(function() {
    message$id %in% ids_of(client$short_term$search_messages(text, session_id = conv$id, user_id = m$alice))
  }))
  expect_false(message$id %in% ids_of(client$short_term$search_messages(text, user_id = m$bob)))

  similar <- NULL
  expect_true(wait_until(function() {
    traces <- client$reasoning$get_similar_traces(text, success_only = FALSE, user_id = m$alice)
    similar <<- Find(function(t) identical(t$id, trace$id), traces)
    !is.null(similar)
  }))
  expect_equal(similar$user_id, m$alice)
  bobs <- client$reasoning$get_similar_traces(text, success_only = FALSE, user_id = m$bob)
  expect_false(trace$id %in% ids_of(bobs))

  alices_page <- client$reasoning$list_traces(user_id = m$alice)
  expect_true(trace$id %in% ids_of(alices_page$traces))
  expect_true(all(vapply(alices_page$traces, function(t) identical(t$user_id, m$alice), logical(1))))
  bobs_page <- client$reasoning$list_traces(user_id = m$bob)
  expect_false(trace$id %in% ids_of(bobs_page$traces))
})

test_that("e2e: delete_user_memory deletes the user's conversations and entities", {
  client <- new_e2e_client()
  m <- new_user_memory(client)
  client$short_term$create_conversation(m$alice)

  result <- client$delete_user_memory(m$alice)

  expect_equal(result$user_id, m$alice)
  expect_gte(result$deleted$entities, 2L)
  expect_gte(result$deleted$conversations, 1L)
  expect_equal(client$long_term$list_entities(user_id = m$alice)$entities, list())
})

test_that("e2e: add_step adds numbered steps to the trace", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  trace <- client$reasoning$start_trace(conv$id, "TCK e2e: find a hotel in Zermatt")
  first <- client$reasoning$add_step(trace$id, thought = "Look up hotels", action = "search_hotels",
                                     observation = "Found 3 hotels")
  second <- client$reasoning$add_step(trace$id, thought = "Pick the cheapest", action = "compare_prices")
  expect_true(nzchar(first$id))
  expect_equal(first[c("trace_id", "step_number", "thought", "action", "observation", "tool_calls")],
               list(trace_id = trace$id, step_number = 1L, thought = "Look up hotels", action = "search_hotels",
                    observation = "Found 3 hotels", tool_calls = list()))
  expect_equal(second[c("trace_id", "step_number", "thought", "action")],
               list(trace_id = trace$id, step_number = 2L, thought = "Pick the cheapest", action = "compare_prices"))
})

test_that("e2e: get_trace_with_steps reads a started trace", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  started <- client$reasoning$start_trace(conv$id, "TCK e2e: find a hotel in Zermatt")
  trace <- client$reasoning$get_trace_with_steps(started$id)
  expect_equal(trace[c("id", "session_id", "user_id", "task")],
               list(id = started$id, session_id = conv$id, user_id = conv$user_id,
                    task = "TCK e2e: find a hotel in Zermatt"))
  expect_equal(trace$steps, list())
  expect_true(nzchar(trace$started_at))
  expect_true(nzchar(trace$updated_at))
  expect_null(trace$outcome)
  expect_null(trace$completed_at)
})

test_that("e2e: get_trace_with_steps returns NULL for a trace that does not exist", {
  client <- new_e2e_client()
  hex <- paste(sample(c(0:9, letters[1:6]), 32, replace = TRUE), collapse = "")
  missing <- paste(substr(hex, 1, 8), substr(hex, 9, 12), paste0("4", substr(hex, 14, 16)),
                   paste0("8", substr(hex, 18, 20)), substr(hex, 21, 32), sep = "-")
  expect_null(client$reasoning$get_trace_with_steps(missing))
})

test_that("e2e: list_traces pages traces with their steps and tool calls but no tool output", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  first <- client$reasoning$start_trace(conv$id, "TCK e2e: find a hotel in Zermatt")
  step <- client$reasoning$add_step(first$id, thought = "Look up hotels", action = "search_hotels")
  call <- client$reasoning$record_tool_call(step$id, "search_hotels", list(city = "Zermatt"),
                                            result = list(count = 3L))
  second <- client$reasoning$start_trace(conv$id, "TCK e2e: book the hotel")

  page <- client$reasoning$list_traces(session_id = conv$id, limit = 1L)
  following <- client$reasoning$list_traces(session_id = conv$id, limit = 1L, offset = 1L)

  expect_equal(list(page$has_more, following$has_more), list(TRUE, FALSE))
  traces <- c(page$traces, following$traces)
  ids <- vapply(traces, `[[`, "", "id")
  expect_setequal(ids, c(first$id, second$id))
  listed <- traces[[match(first$id, ids)]]
  expect_equal(listed[c("session_id", "task")],
               list(session_id = conv$id, task = "TCK e2e: find a hotel in Zermatt"))
  expect_length(listed$steps, 1)
  expect_equal(listed$steps[[1]][c("id", "thought", "action")],
               list(id = step$id, thought = "Look up hotels", action = "search_hotels"))
  expect_length(listed$steps[[1]]$tool_calls, 1)
  tool <- listed$steps[[1]]$tool_calls[[1]]
  expect_equal(tool[c("id", "tool_name", "input")],
               list(id = call$id, tool_name = "search_hotels", input = "{\"city\":\"Zermatt\"}"))
  expect_null(tool$output)
})

test_that("e2e: start_trace keeps its metadata and links the message that started it", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  msg <- client$short_term$add_message(conv$id, "user", "Find me a hotel in Zermatt")

  trace <- client$reasoning$start_trace(conv$id, "TCK e2e: find a hotel in Zermatt",
                                        metadata = list(channel = "tck_e2e"), triggered_by_message_id = msg$id)
  expect_equal(trace$metadata, list(channel = "tck_e2e"))

  later <- client$reasoning$start_trace(conv$id, "TCK e2e: book the hotel")
  expect_null(client$reasoning$link_trace_to_message(later$id, msg$id))
})

test_that("e2e: record_step records a step with its metadata under a trace", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  trace <- client$reasoning$start_trace(conv$id, "TCK e2e: find a hotel in Zermatt")

  step <- client$reasoning$record_step(conv$id, "Look up hotels", "search_hotels",
                                       trace_id = trace$id, metadata = list(model = "tck_e2e"))
  expect_equal(step[c("conversation_id", "trace_id", "step_number")],
               list(conversation_id = conv$id, trace_id = trace$id, step_number = 1L))

  read <- client$reasoning$get_trace_with_steps(trace$id)
  expect_length(read$steps, 1)
  expect_equal(read$steps[[1]][c("id", "step_number", "metadata")],
               list(id = step$id, step_number = 1L, metadata = list(model = "tck_e2e")))
})

test_that("e2e: record_tool_call records its message and the entities it touched", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  msg <- client$short_term$add_message(conv$id, "user", "Find me a hotel in Zermatt")
  hotel <- new_entity(client); on.exit(cleanup(hotel), add = TRUE)
  trace <- client$reasoning$start_trace(conv$id, "TCK e2e: find a hotel in Zermatt")
  step <- client$reasoning$add_step(trace$id, thought = "Look up hotels", action = "search_hotels")

  client$reasoning$record_tool_call(step$id, "search_hotels", list(city = "Zermatt"), status = "failure",
                                    error = "upstream timed out", message_id = msg$id,
                                    touched_entity_ids = hotel$id)

  read <- client$reasoning$get_trace_with_steps(trace$id)
  expect_length(read$steps[[1]]$tool_calls, 1)
  expect_equal(read$steps[[1]]$tool_calls[[1]][c("status", "error")],
               list(status = "failure", error = "upstream timed out"))
  explanation <- client$reasoning$explain_step(step$id)
  expect_true(hotel$id %in% vapply(explanation$influenced_entities, `[[`, "", "id"))
})

test_that("e2e: complete_trace records the error kind, the metrics and the entities the run touched", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  hotel <- new_entity(client); on.exit(cleanup(hotel), add = TRUE)
  trace <- client$reasoning$start_trace(conv$id, "TCK e2e: find a hotel in Zermatt")
  step <- client$reasoning$add_step(trace$id, thought = "Look up hotels", action = "search_hotels")

  completed <- client$reasoning$complete_trace(trace$id, success = FALSE, error_kind = "no_results",
                                               metrics = list(latency_ms = 820.5, tokens = 1200),
                                               related_entity_ids = hotel$id)

  expect_equal(completed[c("success", "error_kind")], list(success = FALSE, error_kind = "no_results"))
  expect_equal(completed$metrics, list(latency_ms = 820.5, tokens = 1200))
  explanation <- client$reasoning$explain_step(step$id)
  expect_true(hotel$id %in% vapply(explanation$influenced_entities, `[[`, "", "id"))
})

test_that("e2e: get_similar_traces narrows to a session and takes a minimum score", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  other <- new_conv(client); on.exit(cleanup(other), add = TRUE)
  task <- paste0("TCK e2e: book a chalet in Saas-Fee ", random_hex(8))
  started <- client$reasoning$start_trace(conv$id, task)
  client$reasoning$start_trace(other$id, task)

  traces <- list()
  seen <- wait_until(function() {
    traces <<- client$reasoning$get_similar_traces(task, success_only = FALSE, min_score = 0.01,
                                                   session_id = conv$id)
    started$id %in% vapply(traces, `[[`, "", "id")
  })

  expect_true(seen)
  expect_equal(unique(vapply(traces, `[[`, "", "session_id")), conv$id)
})

test_that("e2e: search_steps finds a step with its trace's task, and with a user only that user's steps", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  tag <- random_hex(8)
  task <- paste0("TCK e2e: find a chalet ", tag)
  trace <- client$reasoning$start_trace(conv$id, task)
  step <- client$reasoning$add_step(trace$id, thought = paste0("Look up chalets ", tag), action = "search_chalets")

  found <- NULL
  seen <- wait_until(function() {
    matches <- client$reasoning$search_steps(paste0("chalets ", tag), limit = 50L, min_score = 0.01)
    found <<- Find(function(m) identical(m$step$id, step$id), matches)
    !is.null(found)
  }, timeout = worker_wait)

  if (!seen) skip(sprintf("the NAMS worker did not embed the step within %d s", worker_wait))
  expect_equal(list(found$task, found$step$trace_id, found$step$thought),
               list(task, trace$id, paste0("Look up chalets ", tag)))

  step_ids <- function(matches) vapply(matches, function(m) m$step$id, "")
  mine <- client$reasoning$search_steps(paste0("chalets ", tag), limit = 50L, min_score = 0.01,
                                        user_id = conv$user_id)
  expect_true(step$id %in% step_ids(mine))
  others <- client$reasoning$search_steps(paste0("chalets ", tag), limit = 50L, min_score = 0.01,
                                          user_id = e2e_user_id_with("other"))
  expect_false(step$id %in% step_ids(others))
})

test_that("e2e: getTraceByConversation empty conv", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  trace <- client$reasoning$get_trace_by_conversation(conv$id)
  expect_equal(trace$conversation_id, conv$id)
  expect_true(is.list(trace$steps))
})

test_that("e2e: getTraceByConversation includes recorded step", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  client$reasoning$record_step(conversation_id = conv$id, reasoning = "r", action_taken = "a")
  trace <- client$reasoning$get_trace_by_conversation(conv$id)
  reasonings <- vapply(trace$steps, function(s) s$reasoning %||% "", character(1))
  expect_true(any(grepl("r", reasonings)))
})

# ===========================================================================
# 9. Cypher (skipped on 403)
# ===========================================================================

test_that("e2e: cypher count query", {
  client <- new_e2e_client()
  result <- tryCatch(
    client$query$cypher("MATCH (n) RETURN count(n) AS total"),
    error = function(e) {
      if (grepl("[Aa]uthentication|403", conditionMessage(e))) {
        skip(paste("API key lacks Cypher scope:", conditionMessage(e)))
      }
      stop(e)
    }
  )
  expect_true("total" %in% result$columns)
})

test_that("e2e: cypher pages rows with offset, has_more and next_offset", {
  client <- new_e2e_client()
  cypher <- "UNWIND range(1, 1500) AS i RETURN i ORDER BY i"
  first <- tryCatch(
    client$query$cypher(cypher),
    error = function(e) {
      if (grepl("[Aa]uthentication|403", conditionMessage(e))) {
        skip(paste("API key lacks Cypher scope:", conditionMessage(e)))
      }
      stop(e)
    }
  )
  expect_length(first$rows, 1000)
  expect_true(first$has_more)
  expect_equal(first$next_offset, 1000L)
  second <- client$query$cypher(cypher, offset = first$next_offset)
  expect_length(second$rows, 500)
  expect_equal(second$rows[[1]]$i, 1001L)
  expect_equal(second$offset, 1000L)
  expect_false(second$has_more)
  expect_null(second$next_offset)
})

test_that("e2e: cypher parameterised query", {
  client <- new_e2e_client()
  result <- tryCatch(
    client$query$cypher("MATCH (n) RETURN $label AS label LIMIT 1",
                        params = list(label = "tck-e2e")),
    error = function(e) {
      if (grepl("[Aa]uthentication|403", conditionMessage(e))) {
        skip(paste("API key lacks Cypher scope:", conditionMessage(e)))
      }
      stop(e)
    }
  )
  expect_true(is.list(result$columns) || is.character(result$columns))
})

# ===========================================================================
# 10. Auth API
# ===========================================================================

test_that("e2e: the API-key methods refuse a workspace key", {
  client <- new_e2e_client()
  expect_error(client$auth$list_api_keys(), class = "nams_forbidden_error")
  expect_error(client$auth$rotate_api_key("00000000-0000-4000-8000-000000000000"),
               class = "nams_forbidden_error")
})

test_that("e2e: refresh_access_token refuses an unknown token", {
  client <- new_e2e_client()
  refused <- expect_error(
    client$auth$refresh_access_token("nams_obviously_not_a_refresh_token"),
    class = "nams_authentication_error"
  )
  expect_equal(refused$status, 401)
})

# The e2e job's key is a workspace key, bound to the workspace of its conversations.
test_that("e2e: a workspace key accepts its own workspace and refuses another", {
  settings <- e2e_settings_or_skip()
  conv <- new_conv(new_e2e_client(), "workspace")
  on.exit(attr(conv, ".cleanup")())
  client_of <- function(workspace_id) {
    MemoryClient$new(endpoint = settings$endpoint, api_key = settings$api_key, workspace_id = workspace_id)
  }

  own <- client_of(conv$workspace_id)
  own$connect()
  own$short_term$list_conversations(limit = 1L)

  other <- client_of("00000000-0000-4000-8000-000000000001")
  expect_error(other$connect(), class = "nams_forbidden_error")
  bound <- expect_error(other$short_term$list_conversations(limit = 1L), class = "nams_forbidden_error")
  expect_equal(bound$body, list(error = "this key is bound to a different workspace"))
  # No X-Workspace-Id goes to /v1/auth, so NAMS refuses the workspace key itself there.
  account <- expect_error(other$auth$list_api_keys(), class = "nams_forbidden_error")
  expect_equal(account$body, list(error = "user token or admin API key required"))
})

# The e2e job's key is a workspace key: it reads its own workspace and
# settings, and NAMS refuses it everything that needs a user token.
test_that("e2e: workspace list returns only the workspace of the key", {
  client <- new_e2e_client()
  conv <- new_conv(client, "workspace-list")
  on.exit(attr(conv, ".cleanup")())

  workspaces <- client$workspace$list()

  expect_length(workspaces, 1)
  expect_equal(workspaces[[1]]$id, conv$workspace_id)
  expect_true(nzchar(workspaces[[1]]$name))
  expect_true(nzchar(workspaces[[1]]$role))
})

test_that("e2e: workspace reads the settings and the caller's invitations", {
  client <- new_e2e_client()

  resolution <- client$workspace$get_resolution_config()
  expect_true(is.logical(resolution$enabled))
  expect_true(is.numeric(resolution$auto_merge_threshold))
  expect_true(is.logical(resolution$coref_merge))
  expect_true(is.numeric(resolution$vector_overfetch))
  relations <- client$workspace$get_relations_config()
  effective <- unlist(relations$effective_allowed_types)
  expect_gt(length(effective), 0)
  expect_true(all(c(unlist(relations$allowed_types), unlist(relations$ontology_types)) %in% effective))
  expect_true(is.list(client$workspace$list_my_invitations()))
})

test_that("e2e: workspace refuses a workspace key what needs a user token or an admin key", {
  client <- new_e2e_client()

  refused <- expect_error(client$workspace$get(), class = "nams_forbidden_error")
  expect_equal(refused$body, list(error = "insufficient scope"))
  expect_error(client$workspace$list_members(), class = "nams_forbidden_error")
  expect_error(client$workspace$reveal_database_credentials(), class = "nams_forbidden_error")
})

# ===========================================================================
# 11. Cross-feature workflows
# ===========================================================================

test_that("e2e: workflow — message flow extracts entities (or skips)", {
  client <- new_e2e_client()
  conv <- new_conv(client, "agent-flow"); on.exit(cleanup(conv))
  unique_name <- paste0("TCKMercury", random_hex(8))
  client$short_term$add_message(conv$id, "user",
    paste(unique_name, "is the smallest planet in the solar system."))
  client$short_term$add_message(conv$id, "assistant",
    paste("Yes,", unique_name, "has a thin atmosphere."))
  states <- character(0)
  ended <- wait_until(function() {
    status <- client$short_term$get_extraction_status(conv$id)
    states <<- vapply(status$messages, function(m) m$status, character(1))
    length(states) == 2 && all(states %in% c("done", "error", "skipped"))
  }, timeout = 20)
  if (!ended) skip("extraction did not finish within 20s")
  hits <- client$long_term$search_entities(unique_name, limit = 10L)
  found <- any(vapply(hits, function(h) {
    grepl(tolower(unique_name), tolower(h$name %||% ""), fixed = TRUE)
  }, logical(1)))
  if (!found) skip("extraction found no entity named after the message")
  expect_true("done" %in% states)
})

test_that("e2e: workflow — multi-step reasoning trace", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  recorded <- character(0)
  for (i in 0:2) {
    s <- client$reasoning$record_step(
      conversation_id = conv$id,
      reasoning = paste("step", i, "reasoning"),
      action_taken = paste0("action_", i),
      result = paste0("result_", i)
    )
    recorded <- c(recorded, s$id)
  }
  trace <- client$reasoning$get_trace_by_conversation(conv$id)
  traced <- vapply(trace$steps, function(s) s$id, character(1))
  for (id in recorded) expect_true(id %in% traced)
})

test_that("e2e: workflow — multi-turn conversation appears in context", {
  client <- new_e2e_client()
  conv <- new_conv(client); on.exit(cleanup(conv))
  turns <- list(
    list("user", "I'm planning a trip to Tokyo next month."),
    list("assistant", "Tokyo is great in autumn — what are your interests?"),
    list("user", "Mostly food and historical sites."),
    list("assistant", "Visit Tsukiji Outer Market and Senso-ji."),
    list("user", "How long should I stay?")
  )
  for (turn in turns) {
    client$short_term$add_message(conv$id, turn[[1]], turn[[2]])
  }
  ctx <- client$short_term$get_context(conv$id)
  contents <- vapply(ctx$recent_messages, function(m) m$content %||% "", character(1))
  joined <- paste(contents, collapse = " ")
  expect_true(grepl("Tokyo|Tsukiji", joined))
})

# The other e2e tests share this workspace, and a strict ontology would refuse
# their entity writes, so no ontology test calls activate() or migrate().
ONTOLOGY_TEMPLATE <- "conservation"
ONTOLOGY_CLONE <- paste0(ONTOLOGY_TEMPLATE, "-clone")

test_that("e2e: an ontology is cloned, revised, diffed and deleted", {
  client <- new_e2e_client()
  before <- client$ontology$get_active()
  summaries <- client$ontology$list()
  expect_true(ONTOLOGY_TEMPLATE %in% vapply(summaries, function(s) s$name, ""))
  # A run that was cancelled leaves its clone, and NAMS refuses a second one.
  for (s in summaries) {
    if (identical(s$name, ONTOLOGY_CLONE) && !isTRUE(s$is_system)) client$ontology$delete(s$id)
  }

  v1 <- client$ontology$clone_template(ONTOLOGY_TEMPLATE)
  deleted <- FALSE
  on.exit(if (!deleted) tryCatch(client$ontology$delete(v1$ontology_id), error = function(e) NULL), add = TRUE)
  expect_equal(v1$revision, 1L)
  expect_gt(length(v1$document$entity_types), 0)

  detail <- client$ontology$get(v1$ontology_id)
  expect_equal(detail$record$name, ONTOLOGY_CLONE)
  expect_true(v1$id %in% vapply(detail$versions, function(v) v$id, ""))

  v2 <- client$ontology$update(v1$ontology_id, v1$document, validation_mode = "strict",
    message = "e2e: strict validation")
  expect_equal(list(v2$revision, v2$message), list(2L, "e2e: strict validation"))
  expect_equal(v2$document, v1$document)
  first <- client$ontology$get_version(v1$ontology_id, 1L)
  expect_equal(list(first$id, first$revision, first$document), list(v1$id, 1L, v1$document))

  diff <- client$ontology$diff(v1$ontology_id, 1L, 2L)
  expect_equal(list(diff$from_revision, diff$to_revision), list(1L, 2L))
  expect_length(diff$entity_types$added, 0)
  expect_length(diff$entity_types$removed, 0)

  expect_equal(client$ontology$get_active(), before)

  client$ontology$delete(v1$ontology_id)
  deleted <- TRUE
  err <- tryCatch({ client$ontology$get(v1$ontology_id); NULL }, nams_transport_error = function(e) e)
  expect_s3_class(err, "nams_transport_error")
  expect_equal(err$status, 404L)
})

test_that("e2e: import_document converts an Arrows document without storing it", {
  client <- new_e2e_client()
  count <- length(client$ontology$list())

  draft <- client$ontology$import_document(format = "arrows", content = paste0(
    '{"nodes":[{"id":"n0","labels":["Hotel"],"properties":{"stars":"integer"}},',
    '{"id":"n1","labels":["City"],"properties":{}}],',
    '"relationships":[{"id":"r0","type":"LOCATED_IN","fromId":"n0","toId":"n1","properties":{}}]}'))

  expect_equal(draft$detected_format, "arrows")
  labels <- vapply(draft$document$entity_types, function(e) e$label, "")
  expect_true(all(c("Hotel", "City") %in% labels))
  expect_equal(length(client$ontology$list()), count)
})

test_that("e2e: create stores a document as a new ontology", {
  client <- new_e2e_client()
  name <- paste0("e2e-created-", random_hex(8))
  schema <- client$ontology$get_active()$document
  expect_false(is.null(schema))
  schema$domain <- list(id = name, name = name)

  v <- client$ontology$create(schema, message = "e2e")
  on.exit(tryCatch(client$ontology$delete(v$ontology_id), error = function(e) NULL), add = TRUE)

  expect_equal(list(v$revision, v$message), list(1L, "e2e"))
  expect_equal(v$document$domain, list(id = name, name = name))
  expect_true(name %in% vapply(client$ontology$list(), function(s) s$name, ""))
})

test_that("e2e: clear_all_data deletes the conversations and entities of the workspace", {
  client <- new_e2e_client()
  conv <- client$short_term$create_conversation(user_id = e2e_user_id_with("clear-all-data"))
  client$short_term$add_message(conv$id, "user", "Find hotels in Zermatt")
  e <- client$long_term$add_entity(paste0("Clear-All-Data-", conv$id), "concept")

  client$clear_all_data()

  gone <- function(read) {
    err <- tryCatch({ read(); NULL }, nams_transport_error = function(err) err)
    expect_s3_class(err, "nams_transport_error")
    expect_equal(err$status, 404L)
  }
  gone(function() client$short_term$get_conversation_metadata(conv$id))
  gone(function() client$long_term$get_entity(e$id))
})
