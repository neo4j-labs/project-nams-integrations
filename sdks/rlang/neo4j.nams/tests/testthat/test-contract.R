# One contract test per method that contract/coverage.json maps for R: the
# method is called through the REST transport against a local stub, the
# captured request must be the manifest's operation and match the pinned spec,
# and the operation's fixture must match the spec and be mapped by the SDK.
#
# A case with `gap` is a known mismatch that a later plan item fixes. It runs
# through expect_gap(), so the PR that fixes the mismatch must remove the marker.

cid <- function(n) sprintf("3f2b8c1e-5d4a-4e7b-9c6f-0000000000%02d", n)
CONV <- cid(1); MSG1 <- cid(2); MSG2 <- cid(3); ENT1 <- cid(11); ENT2 <- cid(12); ENT3 <- cid(13)
STEP <- cid(21); TOOL <- cid(22); TRACE <- cid(23); TOOL2 <- cid(24); OBS <- cid(31); REFL <- cid(32); REFL0 <- cid(33)
KEY <- cid(41); REL <- cid(61); WS <- cid(71); ENT4 <- cid(14); REL2 <- cid(62)
ENT15 <- cid(15); ENT16 <- cid(16); REL3 <- cid(63)
ONT <- cid(51); VER <- cid(52); JOB <- cid(53); VER0 <- cid(54)
# The pairId that NAMS computes for the pair ENT4 → ENT1.
PAIR <- "f7c863dea2d47dfe"
LODGE <- "pt_5e0c2a91d4b7"
T1 <- "2026-08-26T09:15:30Z"
T2 <- "2026-08-26T09:16:00Z"
CURSOR <- "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI3VDEwOjAwOjAwWiJ9"
NEXT_CURSOR <- "eyJ1cGRhdGVkQXQiOiIyMDI2LTA4LTI2VDA5OjE2OjAwWiJ9"
# The cursor of the entity page before the fixture's, and the one that NAMS
# computes for its last entity.
ENTITY_CURSOR <- "eyJ2IjoiQWRhIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTAifQ"
NEXT_ENTITY_CURSOR <- "eyJ2IjoiQm9iIiwiaWQiOiIzZjJiOGMxZS01ZDRhLTRlN2ItOWM2Zi0wMDAwMDAwMDAwMTUifQ"

# User data that the SDK sends, and that NAMS returns, with its keys as written.
SENT_METADATA <- list(trip_id = "t-1")
RETURNED_METADATA <- list(sourceApp = "docs")
SENT_METRICS <- list(latency_ms = 820.5, tokens = 1200)
SENT_PROPERTIES <- list(home_town = "Bern")

# The ontology fixtures name their fields in snake_case, as the SDK does, so
# a result reads as the fixture's body.
fixture_body <- function(operation) {
  jsonlite::fromJSON(contract_fixture(operation)$body, simplifyVector = FALSE)
}
TRAVEL <- fixture_body("GET /v1/ontologies/active")$ontology

# A version as the SDK reads it: with the document that NAMS sends as JSON
# text in schema_json.
version_read <- function(wire) {
  document <- jsonlite::fromJSON(wire$schema_json, simplifyVector = FALSE)
  wire$schema_json <- NULL
  c(wire, list(document = document))
}

RUN <- paste0("run-", cid(81)); SKILL <- paste0("sk-", RUN); SKILL_VERSION <- paste0("sv-", RUN)

WS2 <- cid(72); INV <- cid(91); INV2 <- cid(92)
ALICE <- "auth0|65f1c2d4e5f6a7b8c9d0e1f1"; IVY <- "auth0|65f1c2d4e5f6a7b8c9d0e1f2"
# Relation types are user data: their keys go to NAMS and come back as written.
RELATION_DESCRIPTIONS <- list(WORKS_AT = "Employment, current or past", "located-in" = "Kept as written")
EXTERNAL <- database_connection("neo4j+s://db.example.com", "nams", "external-password", database = "memory")
RESOLUTION <- list(enabled = TRUE, auto_merge_threshold = 0.92, embedding_weight = 0.6, fuzzy_weight = 0.4,
                   fuzzy_min_score = 0.5, semantic_min_score = 0.55, top_k = 25L, type_strict = TRUE)
maps_resolution <- function(review, coref_merge, vector_overfetch) {
  function(r) {
    expect_equal(r[names(RESOLUTION)], RESOLUTION)
    expect_equal(r[c("review_threshold", "coref_merge", "vector_overfetch")],
                 list(review_threshold = review, coref_merge = coref_merge, vector_overfetch = vector_overfetch))
  }
}

# Asserts that the result is the fixture's body as it is.
# A Skills fixture as the SDK names its fields: each name in snake_case.
skill_fixture <- function(operation) snake_case_names(fixture_body(operation))

snake_case_names <- function(x) {
  if (!is.list(x)) return(x)
  if (!is.null(names(x))) {
    names(x) <- ifelse(names(x) == "$schema", "schema", tolower(gsub("([A-Z])", "_\\1", names(x))))
  }
  lapply(x, snake_case_names)
}

maps_skill_fixture <- function(operation) {
  function(r) expect_equal(r, skill_fixture(operation))
}

# `query` is the query that the first request must carry, beyond the spec.
# `query` is the query that the first request must carry, beyond the spec,
# and `path` its path, where the spec cannot tell its parameters apart.
contract_case <- function(call, maps = NULL, sent = NULL, gap = NULL, query = NULL, path = NULL) {
  list(call = call, maps = maps, sent = sent, gap = gap, query = query, path = path)
}

cases <- list(
  "clear_all_data" = contract_case(function(c) c$clear_all_data()),
  "delete_user_memory" = contract_case(
    function(c) c$delete_user_memory("alice"),
    maps = function(r) {
      expect_equal(r, list(user_id = "alice", deleted = list(
        conversations = 2L, messages = 7L, entities = 3L, relationships = 1L, aliases = 0L,
        observations = 1L, reflections = 1L, reasoning_traces = 1L, agent_steps = 2L, tool_calls = 1L)))
    },
    query = list(userId = "alice")),

  # Short-term memory
  "short_term$add_message" = contract_case(
    function(c) c$short_term$add_message(CONV, "user", "Find hotels in Zermatt", metadata = SENT_METADATA),
    maps = function(m) {
      expect_equal(m[c("id", "role", "conversation_id")], list(id = MSG1, role = "user", conversation_id = CONV))
      expect_equal(m$metadata, RETURNED_METADATA)
    },
    sent = function(body) expect_equal(body$metadata, SENT_METADATA)),
  "short_term$get_conversation" = contract_case(
    function(c) c$short_term$get_conversation(CONV, limit = 2L),
    maps = function(conv) {
      expect_equal(vapply(conv$messages, `[[`, "", "id"), c(MSG1, MSG2))
      expect_equal(conv$messages[[1]]$timestamp, T1)
      expect_equal(conv$messages[[1]]$metadata, RETURNED_METADATA)
      expect_true(conv$truncated)
    },
    query = list(limit = "2")),
  "short_term$search_messages (POST /v1/conversations/{id}/search)" = contract_case(
    function(c) c$short_term$search_messages("hotels", session_id = CONV, limit = 5L, threshold = 0.5),
    maps = function(messages) {
      expect_equal(messages[[1]]$id, MSG1)
      expect_equal(messages[[1]]$metadata, RETURNED_METADATA)
    }),
  "short_term$search_messages (POST /v1/messages/search)" = contract_case(
    function(c) c$short_term$search_messages("hotels", limit = 5L, threshold = 0.5, user_id = "alice"),
    maps = function(messages) {
      expect_equal(messages[[1]][c("id", "conversation_id")], list(id = MSG1, conversation_id = CONV))
      expect_equal(messages[[1]]$metadata, RETURNED_METADATA)
    },
    sent = function(body) expect_equal(body, list(query = "hotels", limit = 5L, userId = "alice"))),
  "short_term$create_conversation" = contract_case(
    function(c) c$short_term$create_conversation("alice", metadata = SENT_METADATA),
    maps = function(conv) {
      expect_equal(conv[c("id", "user_id", "workspace_id")], list(id = CONV, user_id = "alice", workspace_id = WS))
      expect_equal(conv$metadata, RETURNED_METADATA)
    },
    sent = function(body) expect_equal(body$metadata, SENT_METADATA)),
  "short_term$list_conversations" = contract_case(
    function(c) c$short_term$list_conversations(limit = 1L, cursor = CURSOR, user_id = "alice"),
    maps = function(page) {
      convs <- page$conversations
      expect_equal(convs[[1]][c("id", "user_id", "title")], list(id = CONV, user_id = "alice", title = "Trip to Zermatt"))
      expect_equal(convs[[1]]$metadata, RETURNED_METADATA)
      expect_equal(page$next_cursor, NEXT_CURSOR)
    },
    query = list(limit = "1", cursor = CURSOR, userId = "alice")),
  "short_term$get_conversation_metadata" = contract_case(
    function(c) c$short_term$get_conversation_metadata(CONV),
    maps = function(conv) {
      expect_equal(conv[c("id", "user_id", "workspace_id", "created_at")],
                   list(id = CONV, user_id = "alice", workspace_id = WS, created_at = T1))
      expect_equal(conv$metadata, RETURNED_METADATA)
    }),
  "short_term$delete_conversation" = contract_case(
    function(c) c$short_term$delete_conversation(CONV, purge = "extracted"),
    query = list(purge = "extracted"),
    maps = function(result) {
      expect_equal(result$purged, list(entities = 4, relationships = 6, aliases = 2))
    }),
  "short_term$get_extraction_status" = contract_case(
    function(c) c$short_term$get_extraction_status(CONV),
    maps = function(status) {
      expect_equal(status, list(
        messages = list(
          list(id = MSG1, role = "user", status = "done", last_run_at = "2026-08-26T09:15:42.517Z",
               attempts = 1L, error = NULL),
          list(id = MSG2, role = "assistant", status = "error", last_run_at = "2026-08-26T09:16:05.031Z",
               attempts = 2L, error = "extraction timed out")),
        summary = list(done = 1L, error = 1L)))
    }),
  "short_term$get_context" = contract_case(
    function(c) c$short_term$get_context(CONV),
    maps = function(ctx) {
      expect_equal(ctx$recent_messages[[1]]$id, MSG2)
      expect_equal(ctx$reflections[[1]][c("id", "source_obs_ids", "superseded_by_id")],
                   list(id = REFL, source_obs_ids = list(OBS), superseded_by_id = REFL0))
      expect_equal(ctx$observations[[1]][c("id", "source_msg_ids")], list(id = OBS, source_msg_ids = list(MSG1, MSG2)))
    }),
  "short_term$bulk_add_messages" = contract_case(
    function(c) c$short_term$bulk_add_messages(CONV, list(
      list(role = "user", content = "Find hotels in Zermatt", metadata = SENT_METADATA),
      list(role = "assistant", content = "Here are three hotels."))),
    maps = function(messages) {
      expect_equal(vapply(messages, `[[`, "", "id"), c(MSG1, MSG2))
      expect_equal(messages[[1]]$metadata, RETURNED_METADATA)
    },
    sent = function(body) expect_equal(body$messages[[1]]$metadata, SENT_METADATA)),
  "short_term$get_observations" = contract_case(
    function(c) c$short_term$get_observations(CONV, limit = 10L),
    maps = function(obs) {
      expect_equal(obs[[1]][c("id", "conversation_id", "source_msg_ids")],
                   list(id = OBS, conversation_id = CONV, source_msg_ids = list(MSG1, MSG2)))
    }),
  "short_term$get_reflections" = contract_case(
    function(c) c$short_term$get_reflections(CONV),
    maps = function(refl) {
      expect_equal(refl[[1]][c("id", "conversation_id", "source_obs_ids", "superseded_by_id")],
                   list(id = REFL, conversation_id = CONV, source_obs_ids = list(OBS), superseded_by_id = REFL0))
    }),

  # Long-term memory
  "long_term$add_entity" = contract_case(
    function(c) c$long_term$add_entity("Alice", "PERSON", description = "A traveller", properties = SENT_PROPERTIES,
                                       user_id = "alice"),
    maps = function(e) {
      expect_equal(e[c("id", "name", "type", "description", "user_id")],
                   list(id = ENT1, name = "Alice", type = "PERSON", description = "A traveller", user_id = "alice"))
      expect_null(e$resolution)
    },
    sent = function(body) {
      expect_equal(body, list(name = "Alice", type = "PERSON", description = "A traveller",
                              properties = SENT_PROPERTIES, userId = "alice"))
    }),
  "long_term$bulk_add_entities" = contract_case(
    function(c) c$long_term$bulk_add_entities(list(
      bulk_entity("Alice", "PERSON", description = "A traveller", properties = SENT_PROPERTIES, user_id = "alice"),
      bulk_entity("Alice Smith", "PERSON", user_id = "alice"),
      bulk_entity("Zermat", "LOCATION"),
      bulk_entity("Matterhorn", "Peak"))),
    sent = function(body) {
      expect_equal(body, list(entities = list(
        list(name = "Alice", type = "PERSON", description = "A traveller", properties = SENT_PROPERTIES,
             userId = "alice"),
        list(name = "Alice Smith", type = "PERSON", userId = "alice"),
        list(name = "Zermat", type = "LOCATION"),
        list(name = "Matterhorn", type = "Peak"))))
    },
    maps = function(r) {
      expect_equal(r, list(
        results = list(
          list(index = 0L, name = "Alice", type = "PERSON", id = ENT1, resolution = "created", user_id = "alice"),
          list(index = 1L, name = "Alice Smith", type = "PERSON", id = ENT1, resolution = "merged",
               merged_into = ENT1, user_id = "alice"),
          list(index = 2L, name = "Zermat", type = "LOCATION", id = ENT3, resolution = "review_pending",
               duplicate_of = ENT2),
          list(index = 3L, name = "Matterhorn", type = "Peak",
               error = 'Type "Peak" is not declared in the active ontology (revision 2)')),
        created = 1L, merged = 1L, review_pending = 1L, failed = 1L))
    }),
  "long_term$search_entities" = contract_case(
    function(c) c$long_term$search_entities("Alice", limit = 5L, type = "PERSON", user_id = "alice"),
    maps = function(es) {
      expect_equal(es[[1]][c("id", "name", "type", "confidence", "user_id")],
                   list(id = ENT1, name = "Alice", type = "PERSON", confidence = 0.9, user_id = "alice"))
    },
    sent = function(body) expect_equal(body, list(query = "Alice", limit = 5L, type = "PERSON", userId = "alice"))),
  "long_term$get_entity_by_name" = contract_case(
    function(c) c$long_term$get_entity_by_name("Alice", type = "PERSON", user_id = "alice"),
    maps = function(e) {
      expect_equal(e[c("id", "name", "type", "source_stage")],
                   list(id = ENT1, name = "Alice", type = "PERSON", source_stage = "extraction"))
    },
    query = list(name = "Alice", type = "PERSON", userId = "alice")),
  "long_term$list_entities" = contract_case(
    function(c) c$long_term$list_entities(type = "PERSON", limit = 2L, sort = "name", order = "asc",
                                          cursor = ENTITY_CURSOR,
                                          from = as.POSIXct("2026-08-01 00:00:00", tz = "UTC"),
                                          to = as.POSIXct("2026-09-01 01:59:59.5", tz = "Europe/Berlin")),
    maps = function(page) {
      expect_named(page, c("entities", "next_cursor"))
      expect_equal(page$entities[[1]][c("id", "name", "created_at", "source_stage", "user_id")],
                   list(id = ENT1, name = "Alice", created_at = T1, source_stage = "extraction", user_id = "alice"))
      read <- c("id", "name", "type", "description", "confidence", "source_stage", "user_id", "created_at",
                "updated_at")
      expect_equal(page$entities[[2]][read],
                   list(id = ENT15, name = "Bob", type = "PERSON", description = "", confidence = NULL,
                        source_stage = NULL, user_id = NULL, created_at = "2026-08-27T10:00:00Z",
                        updated_at = "2026-08-27T10:00:00Z"))
      expect_identical(page$next_cursor, NEXT_ENTITY_CURSOR)
    },
    query = list(type = "PERSON", limit = "2", sort = "name", order = "asc", cursor = ENTITY_CURSOR,
                 from = "2026-08-01T00:00:00Z", to = "2026-08-31T23:59:59.5Z")),
  "long_term$get_related_entities" = contract_case(
    function(c) c$long_term$get_related_entities(ENT1, relationship_type = "knows", depth = 3L, limit = 2L,
                                                 user_id = "alice"),
    maps = function(related) {
      read <- c("id", "name", "type", "description", "confidence", "source_stage", "user_id", "created_at",
                "updated_at", "hops")
      expect_equal(lapply(related$entities, function(e) e[read]), list(
        list(id = ENT2, name = "Zermatt", type = "LOCATION", description = "A village below the Matterhorn",
             confidence = 0.8, source_stage = "extraction", user_id = "alice", created_at = T1, updated_at = T2,
             hops = 1L),
        list(id = ENT3, name = "Gornergrat", type = "LOCATION", description = "", confidence = NULL,
             source_stage = NULL, user_id = "alice", created_at = T2, updated_at = NULL, hops = 2L)))
      expect_true(related$truncated)
    },
    query = list(depth = "3", relationshipType = "knows", limit = "2", userId = "alice")),
  "long_term$get_entity" = contract_case(
    function(c) c$long_term$get_entity(ENT1, user_id = "alice"),
    maps = function(e) {
      expect_equal(e[c("id", "name")], list(id = ENT1, name = "Alice"))
      expect_equal(e$relationships[[1]][c("id", "type", "direction", "target_id", "target_name")],
                   list(id = REL, type = "VISITED", direction = "out", target_id = ENT2, target_name = "Zermatt"))
    },
    query = list(userId = "alice")),
  "long_term$update_entity" = contract_case(
    function(c) c$long_term$update_entity(ENT1, name = "Alice Smith", description = "A frequent traveller"),
    maps = function(e) {
      expect_equal(e[c("id", "name", "description")],
                   list(id = ENT1, name = "Alice Smith", description = "A frequent traveller"))
    },
    sent = function(body) expect_equal(body, list(name = "Alice Smith", description = "A frequent traveller"))),
  "long_term$delete_entity" = contract_case(
    function(c) c$long_term$delete_entity(ENT1)),
  "long_term$set_entity_feedback" = contract_case(
    function(c) c$long_term$set_entity_feedback(ENT1, 0.9, TRUE),
    maps = function(r) expect_equal(r, list(id = ENT1, updated = TRUE))),
  "long_term$get_entity_history" = contract_case(
    function(c) c$long_term$get_entity_history(ENT1, user_id = "alice"),
    maps = function(h) {
      expect_equal(h$entity_id, ENT1)
      expect_equal(h$mentions[[1]][c("conversation_id", "message_id", "timestamp")],
                   list(conversation_id = CONV, message_id = MSG1, timestamp = T1))
    },
    query = list(userId = "alice")),
  "long_term$merge_entities" = contract_case(
    function(c) c$long_term$merge_entities(ENT2, ENT1),
    maps = function(r) expect_equal(r, list(source_id = ENT2, target_id = ENT1, status = "merged"))),
  "long_term$get_entity_graph" = contract_case(
    function(c) c$long_term$get_entity_graph(limit = 2L, user_id = "alice", type = "PERSON",
                                             from = as.POSIXct("2026-08-01 00:00:00", tz = "UTC"),
                                             to = as.POSIXct("2026-08-31 23:59:59", tz = "UTC")),
    maps = function(g) {
      expect_equal(lapply(g$nodes, function(n) n[c("id", "name", "type")]),
                   list(list(id = ENT16, name = "Carol", type = "PERSON"),
                        list(id = ENT1, name = "Alice", type = "PERSON")))
      expect_equal(lapply(g$edges, function(e) e[c("id", "source", "target", "type")]),
                   list(list(id = REL3, source = ENT1, target = ENT16, type = "KNOWS")))
      expect_true(g$truncated)
    },
    query = list(limit = "2", userId = "alice", type = "PERSON", from = "2026-08-01T00:00:00Z",
                 to = "2026-08-31T23:59:59Z")),
  "long_term$count_entities" = contract_case(
    function(c) c$long_term$count_entities(user_id = "alice"),
    maps = function(count) expect_identical(count, 3L),
    query = list(userId = "alice")),
  "long_term$add_relationship" = contract_case(
    function(c) c$long_term$add_relationship(ENT1, ENT2, "VISITED", properties = SENT_METADATA, confidence = 0.8,
                                             user_id = "alice"),
    maps = function(r) {
      expect_equal(r[c("id", "source_id", "target_id", "relationship_type", "predicate", "confidence", "created")],
                   list(id = REL, source_id = ENT1, target_id = ENT2, relationship_type = "VISITED",
                        predicate = "visited", confidence = 0.8, created = TRUE))
    },
    sent = function(body) {
      expect_equal(body, list(sourceId = ENT1, targetId = ENT2, relationshipType = "VISITED", confidence = 0.8,
                              properties = SENT_METADATA, userId = "alice"))
    }),
  "long_term$bulk_add_relationships" = contract_case(
    function(c) c$long_term$bulk_add_relationships(list(
      bulk_relationship(ENT1, ENT2, "VISITED", confidence = 0.8, properties = SENT_METADATA, user_id = "alice"),
      bulk_relationship(ENT1, ENT3, "admires"),
      bulk_relationship(ENT2, ENT4, "NEAR"))),
    sent = function(body) {
      expect_equal(body, list(relationships = list(
        list(sourceId = ENT1, targetId = ENT2, relationshipType = "VISITED", confidence = 0.8,
             properties = SENT_METADATA, userId = "alice"),
        list(sourceId = ENT1, targetId = ENT3, relationshipType = "admires"),
        list(sourceId = ENT2, targetId = ENT4, relationshipType = "NEAR"))))
    },
    maps = function(r) {
      expect_equal(r, list(
        results = list(
          list(index = 0L, id = REL, source_id = ENT1, target_id = ENT2, relationship_type = "VISITED",
               predicate = "visited", confidence = 0.8, created = TRUE),
          list(index = 1L, id = REL2, source_id = ENT1, target_id = ENT3, relationship_type = "RELATED_TO",
               predicate = "admires", confidence = 0.9, created = FALSE),
          list(index = 2L, source_id = ENT2, target_id = ENT4,
               error = "source or target entity not found in this workspace", created = FALSE)),
        created = 1L, reasserted = 1L, failed = 1L))
    }),
  "long_term$expand_graph" = contract_case(
    function(c) c$long_term$expand_graph(ENT1, loaded_ids = ENT3, depth = 2L, user_id = "alice"),
    sent = function(body) {
      expect_equal(body, list(nodeId = ENT1, loadedIds = list(ENT3), depth = 2L, userId = "alice"))
    },
    maps = function(g) {
      expect_equal(g, list(
        nodes = list(
          list(id = ENT2, labels = list("Entity", "LOCATION"),
               properties = list(id = ENT2, name = "Zermatt", type = "LOCATION", aliases = list("Zermatt VS"),
                                 mention_count = 3L)),
          list(id = MSG1, labels = list("Message"),
               properties = list(id = MSG1, role = "user", content = "Alice is planning a trip to Zermatt."))),
        edges = list(
          list(id = paste0(ENT1, "|VISITED|", ENT2), source_id = ENT1, target_id = ENT2, type = "VISITED",
               legacy_type = "", confidence = 0.8, method = "api", predicate = "visited", source_message_count = 0L),
          list(id = paste0(MSG1, "|MENTIONS|", ENT1), source_id = MSG1, target_id = ENT1, type = "MENTIONS",
               legacy_type = "", confidence = 0.95, method = "llm", predicate = "", source_message_count = 1L)),
        truncated = TRUE, total = 5L, shown = 2L))
    }),

  # Reasoning memory
  "reasoning$start_trace" = contract_case(
    function(c) c$reasoning$start_trace(CONV, "Find a hotel in Zermatt", metadata = SENT_METADATA,
                                        triggered_by_message_id = MSG1),
    sent = function(body) {
      expect_equal(body, list(conversationId = CONV, task = "Find a hotel in Zermatt", metadata = SENT_METADATA,
                              triggeredByMessageId = MSG1))
    },
    maps = function(t) {
      expect_equal(t, list(id = TRACE, session_id = CONV, task = "Find a hotel in Zermatt", steps = list(),
                           outcome = NULL, success = NULL, started_at = T1, completed_at = NULL,
                           user_id = "alice", error_kind = NULL, metrics = NULL, metadata = NULL, score = NULL,
                           updated_at = T1))
    }),
  "reasoning$get_trace_with_steps" = contract_case(
    function(c) c$reasoning$get_trace_with_steps(TRACE),
    maps = function(t) {
      timed_out <- list(id = TOOL, tool_name = "search_hotels", arguments = list(), result = NULL,
                        status = "timeout", duration_ms = 5000L, error = "upstream timed out",
                        input = "{\"city\":\"Zermatt\"}", output = NULL, created_at = "2026-08-26T09:15:31Z")
      answered <- list(id = TOOL2, tool_name = "search_hotels", arguments = list(), result = NULL,
                       status = "success", duration_ms = 120L, error = NULL,
                       input = "{\"city\":\"Zermatt\"}", output = "{\"hotels\":[]}",
                       created_at = "2026-08-26T09:15:37Z")
      step <- list(id = STEP, trace_id = TRACE, step_number = 1L, thought = "Look up hotels",
                   action = "search_hotels", observation = "No hotel has a free room",
                   tool_calls = list(timed_out, answered), session_id = CONV,
                   metadata = list(model = "gpt-4o"), created_at = T1)
      expect_equal(t, list(id = TRACE, session_id = CONV, task = "Find a hotel in Zermatt", steps = list(step),
                           outcome = "No hotel had a free room", success = FALSE,
                           started_at = T1, completed_at = "2026-08-26T09:16:10Z", user_id = "alice",
                           error_kind = "no_results", metrics = list(latencyMs = 820.5, tokens = 1200),
                           metadata = list(channel = "web"), score = NULL, updated_at = "2026-08-26T09:16:10Z"))
    }),
  "reasoning$complete_trace" = contract_case(
    function(c) c$reasoning$complete_trace(TRACE, outcome = "Booked the Hotel Matterhorn", success = TRUE,
                                           error_kind = "none", metrics = SENT_METRICS, related_entity_ids = ENT2),
    sent = function(body) {
      expect_equal(body, list(outcome = "Booked the Hotel Matterhorn", success = TRUE, errorKind = "none",
                              metrics = list(latency_ms = 820.5, tokens = 1200L), relatedEntityIds = list(ENT2)))
    },
    maps = function(t) {
      expect_equal(t, list(id = TRACE, session_id = CONV, task = "Find a hotel in Zermatt", steps = list(),
                           outcome = "Booked the Hotel Matterhorn", success = TRUE, started_at = T1,
                           completed_at = T2, user_id = "alice", error_kind = NULL, metrics = NULL,
                           metadata = NULL, score = NULL, updated_at = T2))
    }),
  "reasoning$list_traces" = contract_case(
    function(c) c$reasoning$list_traces(session_id = CONV, limit = 1L, offset = 2L, user_id = "alice"),
    query = list(conversationId = CONV, limit = "1", offset = "2", userId = "alice"),
    maps = function(page) {
      timed_out <- list(id = TOOL, tool_name = "search_hotels", arguments = list(), result = NULL,
                        status = "timeout", duration_ms = 5000L, error = "upstream timed out",
                        input = "{\"city\":\"Zermatt\"}", output = NULL, created_at = "2026-08-26T09:15:31Z")
      answered <- list(id = TOOL2, tool_name = "search_hotels", arguments = list(), result = NULL,
                       status = "success", duration_ms = 120L, error = NULL,
                       input = "{\"city\":\"Zermatt\"}", output = NULL, created_at = "2026-08-26T09:15:37Z")
      step <- list(id = STEP, trace_id = TRACE, step_number = 1L, thought = "Look up hotels",
                   action = "search_hotels", observation = "No hotel has a free room",
                   tool_calls = list(timed_out, answered), session_id = CONV,
                   metadata = list(model = "gpt-4o"), created_at = T1)
      trace <- list(id = TRACE, session_id = CONV, task = "Find a hotel in Zermatt", steps = list(step),
                    outcome = "No hotel had a free room", success = FALSE,
                    started_at = T1, completed_at = "2026-08-26T09:16:10Z", user_id = "alice",
                    error_kind = "no_results", metrics = list(latencyMs = 820.5, tokens = 1200),
                    metadata = list(channel = "web"), score = NULL, updated_at = "2026-08-26T09:16:10Z")
      expect_equal(page, list(traces = list(trace), has_more = TRUE))
    }),
  "reasoning$record_step" = contract_case(
    function(c) c$reasoning$record_step(CONV, "Look up hotels", "search_hotels", result = "Found 3 hotels",
                                        trace_id = TRACE, metadata = SENT_METADATA),
    sent = function(body) {
      expect_equal(body, list(conversationId = CONV, traceId = TRACE, reasoning = "Look up hotels",
                              actionTaken = "search_hotels", result = "Found 3 hotels", metadata = SENT_METADATA))
    },
    maps = function(s) {
      expect_equal(s, list(id = STEP, conversation_id = CONV, reasoning = "Look up hotels",
                           action_taken = "search_hotels", result = "Found 3 hotels", created_at = NULL,
                           trace_id = TRACE, step_number = 1L))
    }),
  "reasoning$record_tool_call" = contract_case(
    function(c) c$reasoning$record_tool_call(STEP, "search_hotels", list(city = "Zermatt"),
                                             result = '{"count":3}', duration_ms = 120L,
                                             message_id = MSG1, touched_entity_ids = ENT2),
    sent = function(body) {
      expect_equal(body, list(stepId = STEP, toolName = "search_hotels", input = '{"city":"Zermatt"}',
                              output = '{"count":3}', status = "success", durationMs = 120L,
                              messageId = MSG1, touchedEntityIds = list(ENT2)))
    },
    maps = function(t) {
      expect_equal(t[c("id", "tool_name", "status")], list(id = TOOL, tool_name = "search_hotels", status = "success"))
    }),
  "reasoning$get_tool_stats" = contract_case(
    function(c) c$reasoning$get_tool_stats("search_hotels"),
    query = list(toolName = "search_hotels"),
    maps = function(stats) {
      expect_length(stats, 1)
      expect_equal(stats[[1]], list(
        name = "search_hotels", total_calls = 3L, successful_calls = 2L, failed_calls = 1L,
        success_rate = 0.6667, avg_duration_ms = 120.5, last_used_at = T1
      ))
    }),
  "reasoning$get_similar_traces" = contract_case(
    function(c) c$reasoning$get_similar_traces("Find a hotel in Zermatt", limit = 3L, success_only = FALSE,
                                               min_score = 0.5, session_id = CONV, user_id = "alice"),
    sent = function(body) {
      expect_equal(body, list(query = "Find a hotel in Zermatt", limit = 3L, successOnly = FALSE, minScore = 0.5,
                              conversationId = CONV, userId = "alice"))
    },
    maps = function(traces) {
      expect_equal(traces, list(list(
        id = TRACE, session_id = CONV, task = "Find a hotel in Zermatt",
        steps = list(list(
          id = STEP, trace_id = TRACE, step_number = 1L,
          thought = "Look up hotels", action = "search_hotels", observation = "Found 3 hotels",
          tool_calls = list(list(
            id = TOOL, tool_name = "search_hotels", arguments = list(), result = NULL,
            status = "success", duration_ms = 120L, error = NULL,
            input = "{\"city\":\"Zermatt\"}", output = NULL, created_at = T1
          )),
          session_id = CONV, metadata = NULL, created_at = T1
        )),
        outcome = "Booked the Hotel Matterhorn", success = TRUE,
        started_at = T1, completed_at = "2026-08-26T09:20:00Z", user_id = "alice",
        error_kind = NULL, metrics = NULL, metadata = NULL, score = 0.92,
        updated_at = "2026-08-26T09:20:00Z"
      )))
    }),
  "reasoning$search_steps" = contract_case(
    function(c) c$reasoning$search_steps("hotels in Zermatt", limit = 5L, success_only = TRUE, min_score = 0.5,
                                         user_id = "alice"),
    sent = function(body) {
      expect_equal(body, list(query = "hotels in Zermatt", limit = 5L, successOnly = TRUE, minScore = 0.5,
                              userId = "alice"))
    },
    maps = function(matches) {
      expect_equal(matches, list(list(
        step = list(
          id = STEP, trace_id = TRACE, step_number = 1L,
          thought = "Look up hotels", action = "search_hotels", observation = "Found 3 hotels",
          tool_calls = list(list(
            id = TOOL, tool_name = "search_hotels", arguments = list(), result = NULL,
            status = "success", duration_ms = 120L, error = NULL,
            input = "{\"city\":\"Zermatt\"}", output = NULL, created_at = T1
          )),
          session_id = CONV, metadata = list(model = "gpt-4o"), created_at = T1
        ),
        score = 0.88, task = "Find a hotel in Zermatt", outcome = "Booked the Hotel Matterhorn", success = TRUE
      )))
    }),
  "reasoning$link_trace_to_message" = contract_case(
    function(c) c$reasoning$link_trace_to_message(TRACE, MSG1),
    sent = function(body) expect_equal(body, list(messageId = MSG1)),
    maps = function(result) expect_null(result)),
  "reasoning$list_steps" = contract_case(
    function(c) c$reasoning$list_steps(CONV),
    maps = function(steps) {
      expect_equal(steps[[1]][c("id", "reasoning", "action_taken", "trace_id", "step_number")],
                   list(id = STEP, reasoning = "Look up hotels", action_taken = "search_hotels",
                        trace_id = TRACE, step_number = 1L))
    }),
  "reasoning$explain_step" = contract_case(
    function(c) c$reasoning$explain_step(STEP),
    maps = function(s) {
      expect_equal(s[c("id", "conversation_id", "action_taken")],
                   list(id = STEP, conversation_id = CONV, action_taken = "search_hotels"))
      expect_equal(s$tool_calls[[1]][c("id", "tool_name")], list(id = TOOL, tool_name = "search_hotels"))
      expect_equal(s$influenced_entities[[1]][c("id", "name")], list(id = ENT2, name = "Zermatt"))
    }),
  "reasoning$get_trace_by_conversation" = contract_case(
    function(c) c$reasoning$get_trace_by_conversation(CONV),
    maps = function(t) {
      expect_equal(t$conversation_id, CONV)
      expect_equal(t$steps[[1]][c("id", "trace_id", "step_number")], list(id = STEP, trace_id = TRACE, step_number = 1L))
      expect_equal(t$tool_calls[[1]][c("id", "tool_name")], list(id = TOOL, tool_name = "search_hotels"))
    }),
  "reasoning$get_entity_provenance" = contract_case(
    function(c) c$reasoning$get_entity_provenance(ENT2),
    maps = function(p) {
      expect_equal(p$entity_id, ENT2)
      expect_equal(p$steps[[1]][c("id", "conversation_id")], list(id = STEP, conversation_id = CONV))
    }),

  # Query console
  "query$cypher" = contract_case(
    function(c) c$query$cypher("MATCH (e:Entity {userId: $user_id}) RETURN e.name AS entityName ORDER BY entityName",
                               params = list(user_id = "alice"), offset = 1000L),
    maps = function(r) {
      expect_equal(r$columns, list("entityName"))
      expect_equal(r$rows[[1]], list(entityName = "Alice"))
      expect_equal(r[c("offset", "has_more", "next_offset")], list(offset = 1000L, has_more = TRUE, next_offset = 1001L))
    },
    sent = function(body) {
      expect_equal(body$params, list(user_id = "alice"))
      expect_equal(body$offset, 1000L)
    }),

  # Auth
  "auth$list_api_keys" = contract_case(
    function(c) c$auth$list_api_keys(),
    maps = function(keys) {
      expect_equal(keys[[1]][c("id", "label", "workspace_id", "created_at", "expires_at")],
                   list(id = KEY, label = "ci", workspace_id = WS, created_at = T1,
                        expires_at = "2026-11-24T09:15:30Z"))
      expect_equal(keys[[1]]$scopes, list("memory:read", "memory:write"))
    }),
  "auth$create_api_key" = contract_case(
    function(c) c$auth$create_api_key("ci", "workspace", workspace_id = WS, allow_provision = TRUE,
                                      expires_in_minutes = 60),
    maps = function(k) {
      expect_equal(k[c("id", "key", "label", "category", "workspace_id", "expires_at")],
                   list(id = KEY, key = "nams_contract-created", label = "ci", category = "workspace",
                        workspace_id = WS, expires_at = "2026-08-26T10:15:30Z"))
    },
    sent = function(body) {
      expect_equal(body, list(label = "ci", category = "workspace", workspaceId = WS, allowProvision = TRUE,
                              expiresInMinutes = 60L))
    }),
  "auth$revoke_api_key" = contract_case(
    function(c) c$auth$revoke_api_key(KEY)),
  "auth$rotate_api_key" = contract_case(
    function(c) c$auth$rotate_api_key(KEY),
    maps = function(k) {
      expect_equal(k[c("id", "key", "label", "expires_at")],
                   list(id = KEY, key = "nams_contract-rotated", label = "ci", expires_at = "2026-08-26T10:45:30Z"))
    }),
  "auth$reveal_api_key" = contract_case(
    function(c) c$auth$reveal_api_key(KEY),
    maps = function(k) expect_equal(k[c("id", "key")], list(id = KEY, key = "nams_contract-revealed"))),
  "auth$refresh_access_token" = contract_case(
    function(c) c$auth$refresh_access_token("contract-refresh"),
    maps = function(t) {
      expect_equal(t, list(access_token = "contract-access-token", refresh_token = "contract-refresh-token"))
    },
    sent = function(body) expect_equal(body, list(refresh_token = "contract-refresh"))),

  # Skills: each NAMS field under its snake_case name, in NAMS's order.
  "skills$get_capabilities" = contract_case(
    function(c) c$skills$get_capabilities(),
    maps = maps_skill_fixture("GET /v1/skills/capabilities")),
  "skills$generate" = contract_case(
    function(c) c$skills$generate(
      skill_scope("traces", trace_ids = TRACE, user_id = "alice", focus_entity_ids = ENT1),
      name_hint = "book-a-hotel", skill_id = SKILL, procedure_format = "graph"),
    sent = function(body) expect_equal(body, list(
      scope = list(type = "traces", userId = "alice", traceIds = list(TRACE), focusEntityIds = list(ENT1)),
      nameHint = "book-a-hotel", skillId = SKILL, procedureFormat = "graph")),
    maps = maps_skill_fixture("POST /v1/skills/generate")),
  "skills$get_run" = contract_case(
    function(c) c$skills$get_run(RUN),
    maps = maps_skill_fixture("GET /v1/skills/runs/{id}")),
  "skills$list" = contract_case(
    function(c) c$skills$list(),
    maps = function(r) {
      expect_equal(r, skill_fixture("GET /v1/skills")$skills)
      nulls <- c("latest_version", "grounding_score", "review_status", "drift_stale_claims", "drift_checked_at")
      expect_equal(r[[3]][nulls], setNames(vector("list", length(nulls)), nulls))
    }),
  "skills$get" = contract_case(
    function(c) c$skills$get(SKILL),
    maps = maps_skill_fixture("GET /v1/skills/{id}")),
  "skills$review" = contract_case(
    function(c) c$skills$review(SKILL, "approve", feedback = "Clear and grounded."),
    sent = function(body) expect_equal(body, list(decision = "approve", feedback = "Clear and grounded.")),
    maps = maps_skill_fixture("POST /v1/skills/{id}/review")),
  "skills$publish" = contract_case(
    function(c) c$skills$publish(SKILL),
    maps = maps_skill_fixture("POST /v1/skills/{id}/publish")),
  "skills$delete" = contract_case(
    function(c) c$skills$delete(SKILL),
    maps = maps_skill_fixture("DELETE /v1/skills/{id}")),
  "skills$list_published" = contract_case(
    function(c) c$skills$list_published(),
    maps = maps_skill_fixture("GET /v1/skills/published")),
  # The fixture has no body: the zip's bytes are checked in the transport tests.
  "skills$download" = contract_case(
    function(c) c$skills$download(SKILL, version = SKILL_VERSION),
    query = list(version = SKILL_VERSION),
    maps = function(bytes) expect_identical(bytes, raw(0))),
  "skills$verify" = contract_case(
    function(c) c$skills$verify(SKILL, version = SKILL_VERSION),
    query = list(version = SKILL_VERSION),
    maps = maps_skill_fixture("GET /v1/skills/{id}/verify")),
  "skills$explain_provenance" = contract_case(
    function(c) c$skills$explain_provenance(SKILL, version = SKILL_VERSION),
    query = list(version = SKILL_VERSION),
    maps = maps_skill_fixture("GET /v1/skills/{id}/explain-provenance")),
  "skills$get_drift" = contract_case(
    function(c) c$skills$get_drift(SKILL, version = SKILL_VERSION),
    query = list(version = SKILL_VERSION),
    maps = maps_skill_fixture("GET /v1/skills/{id}/drift")),
  "skills$get_governance" = contract_case(
    function(c) c$skills$get_governance(),
    maps = maps_skill_fixture("GET /v1/skills/governance")),

  "skills$preview_edit" = contract_case(
    function(c) c$skills$preview_edit(SKILL, list(
      skill_edit_op("edit_criterion", "step-001", criterion = "At least three hotels are found."),
      skill_edit_op("reorder", "step-002", position = 2L),
      skill_edit_op("retype", "step-002", kind = "description"),
      skill_edit_op("remove", "step-003")), version = SKILL_VERSION),
    sent = function(body) expect_equal(body, list(
      ops = list(
        list(op = "edit_criterion", stepId = "step-001", criterion = "At least three hotels are found."),
        list(op = "reorder", stepId = "step-002", position = 2L),
        list(op = "retype", stepId = "step-002", kind = "description"),
        list(op = "remove", stepId = "step-003")),
      version = SKILL_VERSION)),
    maps = maps_skill_fixture("POST /v1/skills/{id}/edit")),
  "skills$commit_edit" = contract_case(
    function(c) c$skills$commit_edit(SKILL, list(skill_edit_op("remove", "step-003"))),
    sent = function(body) expect_equal(body, list(ops = list(list(op = "remove", stepId = "step-003")))),
    maps = maps_skill_fixture("POST /v1/skills/{id}/edit/commit")),
  "skills$extract_subprocedure" = contract_case(
    function(c) c$skills$extract_subprocedure(SKILL, c("step-001", "step-002"), name = "search-and-book"),
    sent = function(body) expect_equal(body, list(stepIds = list("step-001", "step-002"), name = "search-and-book")),
    maps = maps_skill_fixture("POST /v1/skills/{id}/extract-subprocedure")),

  # Ontologies
  "ontology$list" = contract_case(
    function(c) c$ontology$list(),
    maps = function(items) expect_equal(items, fixture_body("GET /v1/ontologies")$ontologies)),
  "ontology$get_version" = contract_case(
    function(c) c$ontology$get_version(ONT, 2L),
    maps = function(v) {
      wire <- fixture_body("GET /v1/ontologies/{id}/versions/{revision}")
      expected <- version_read(wire$version)
      expected$document <- wire$ontology
      expect_equal(v, expected)
    }),
  "ontology$get" = contract_case(
    function(c) c$ontology$get(ONT),
    maps = function(o) {
      wire <- fixture_body("GET /v1/ontologies/{id}")
      expect_equal(o, list(record = wire$record, versions = list(version_read(wire$versions[[1]]))))
    }),
  "ontology$get_active" = contract_case(
    function(c) c$ontology$get_active(),
    maps = function(a) {
      expect_equal(a, list(document = TRAVEL, version_id = VER, ontology_id = ONT, revision = 2L,
                           schema_hash = "sha256:1f2e", validation_mode = "strict"))
    }),
  "ontology$clone_template" = contract_case(
    function(c) c$ontology$clone_template("travel"),
    maps = function(v) expect_equal(v, version_read(fixture_body("POST /v1/ontologies/{id}/clone")))),
  "ontology$create" = contract_case(
    function(c) c$ontology$create(TRAVEL, validation_mode = "strict", message = "Add Guest"),
    maps = function(v) expect_equal(v, version_read(fixture_body("POST /v1/ontologies"))),
    sent = function(body) {
      expect_equal(body, list(ontology = TRAVEL, validation_mode = "strict", message = "Add Guest"))
    }),
  "ontology$update" = contract_case(
    function(c) c$ontology$update(ONT, TRAVEL, validation_mode = "strict", message = "Add Guest"),
    maps = function(v) expect_equal(v, version_read(fixture_body("PUT /v1/ontologies/{id}"))),
    sent = function(body) {
      expect_equal(body, list(ontology = TRAVEL, validation_mode = "strict", message = "Add Guest"))
    }),
  "ontology$activate" = contract_case(
    function(c) c$ontology$activate(VER),
    maps = function(v) expect_equal(v, version_read(fixture_body("POST /v1/ontologies/active"))),
    sent = function(body) expect_equal(body, list(version_id = VER))),
  "ontology$delete" = contract_case(
    function(c) c$ontology$delete(ONT)),
  "ontology$import_document" = contract_case(
    function(c) c$ontology$import_document(content = '{"nodes":[{"id":"n0","labels":["Hotel"]}]}', format = "arrows"),
    maps = function(r) {
      wire <- fixture_body("POST /v1/ontologies/import")
      expect_equal(r, list(detected_format = "arrows", suggested_name = "travel", document = TRAVEL,
                           warnings = wire$warnings))
    },
    sent = function(body) {
      expect_equal(body, list(content = '{"nodes":[{"id":"n0","labels":["Hotel"]}]}', format = "arrows"))
    }),
  "ontology$diff" = contract_case(
    function(c) c$ontology$diff(ONT, 1L, 2L),
    maps = function(d) expect_equal(d, fixture_body("GET /v1/ontologies/{id}/diff")),
    query = list(from = "1", to = "2")),
  "ontology$migrate" = contract_case(
    function(c) {
      c$ontology$migrate(ONT, VER0, VER,
        list(list(from = "Lodging", to = "Hotel", match_by = "property", to_pole = "Location")),
        dry_run = TRUE, batch_size = 500L, dedup_by_name = TRUE)
    },
    maps = function(j) expect_equal(j, fixture_body("POST /v1/ontologies/{id}/migrate")),
    sent = function(body) {
      expect_equal(body, list(spec = list(
        from_version_id = VER0, to_version_id = VER,
        type_mappings = list(list(from = "Lodging", to = "Hotel", match_by = "property", to_pole = "Location")),
        batch_size = 500L, dry_run = TRUE, dedup_by_name = TRUE)))
    }),
  "ontology$get_migration" = contract_case(
    function(c) c$ontology$get_migration(JOB),
    maps = function(j) expect_equal(j, fixture_body("GET /v1/ontologies/migrations/{job_id}"))),
  "ontology$list_pending_types (GET /v1/ontologies/pending-types)" = contract_case(
    function(c) c$ontology$list_pending_types(),
    maps = function(items) expect_equal(items, fixture_body("GET /v1/ontologies/pending-types")$pending_types)),
  "ontology$list_pending_types (GET /v1/ontologies/{id}/pending-types)" = contract_case(
    function(c) c$ontology$list_pending_types(ontology_id = ONT),
    maps = function(items) expect_equal(items, fixture_body("GET /v1/ontologies/{id}/pending-types")$pending_types),
    path = paste0("/v1/ontologies/", ONT, "/pending-types")),
  "ontology$map_pending_type" = contract_case(
    function(c) c$ontology$map_pending_type(ONT, LODGE, "Hotel"),
    maps = function(v) {
      expect_equal(v, version_read(fixture_body("POST /v1/ontologies/{id}/pending-types/{ptId}/map")))
    },
    sent = function(body) expect_equal(body, list(target = "Hotel")),
    path = paste0("/v1/ontologies/", ONT, "/pending-types/", LODGE, "/map")),

  # Workspace
  "workspace$create" = contract_case(
    function(c) c$workspace$create("travel-agents", delete_after_minutes = 60),
    maps = function(w) {
      expect_equal(w[c("id", "name", "status", "delete_at")],
                   list(id = WS2, name = "travel-agents", status = "pending", delete_at = "2026-08-26T10:15:30Z"))
    },
    sent = function(body) expect_equal(body, list(name = "travel-agents", deleteAfterMinutes = 60L))),
  "workspace$list" = contract_case(
    function(c) c$workspace$list(),
    maps = function(list) {
      fields <- c("id", "name", "status", "role", "db_mode")
      expect_equal(list[[1]][fields], list(id = WS, name = "default", status = "active", role = "owner", db_mode = "managed"))
      expect_equal(list[[2]][fields],
                   list(id = WS2, name = "travel-agents", status = NULL, role = NULL, db_mode = "external"))
    }),
  "workspace$get" = contract_case(
    function(c) c$workspace$get(),
    maps = function(w) {
      expect_equal(w[c("id", "name", "status", "status_message", "db_mode", "created_at", "plan", "delete_at",
                       "managed_db_inactivity_days")],
                   list(id = WS, name = "default", status = "error", status_message = "The database did not answer.",
                        db_mode = "managed", created_at = T1, plan = NULL, delete_at = "2026-08-26T10:15:30Z",
                        managed_db_inactivity_days = 30L))
    }),
  "workspace$rename" = contract_case(
    function(c) c$workspace$rename("travel"),
    maps = function(r) expect_null(r),
    sent = function(body) expect_equal(body, list(name = "travel"))),
  "workspace$delete" = contract_case(
    function(c) c$workspace$delete(),
    maps = function(r) expect_null(r)),
  "workspace$provision" = contract_case(
    function(c) c$workspace$provision(restore_from_archive = "Jm9xk2Lr0a8Q"),
    maps = function(r) expect_equal(r[c("status", "adopted")], list(status = "restoring", adopted = FALSE)),
    sent = function(body) expect_equal(body, list(restoreFromArchive = "Jm9xk2Lr0a8Q"))),
  "workspace$reprovision" = contract_case(
    function(c) c$workspace$reprovision(restore_from_archive = "Jm9xk2Lr0a8Q"),
    sent = function(body) expect_equal(body, list(restoreFromArchive = "Jm9xk2Lr0a8Q")),
    maps = function(r) {
      expect_equal(r[c("status", "retry", "message")],
                   list(status = "provisioning", retry = TRUE, message = "The database is still starting. Call again to continue."))
    }),
  "workspace$list_archives" = contract_case(
    function(c) c$workspace$list_archives(),
    maps = function(list) {
      expect_equal(list[[1]][c("id", "created_at", "expires_at", "nodes", "relationships")],
                   list(id = "Jm9xk2Lr0a8Q", created_at = "2026-10-01T03:00:00Z", expires_at = "2026-10-31T03:00:00Z",
                        nodes = 1520L, relationships = 3410L))
    }),
  "workspace$list_members" = contract_case(
    function(c) c$workspace$list_members(),
    maps = function(list) {
      fields <- c("id", "email", "name", "role", "joined_at")
      expect_equal(list[[1]][fields], list(id = ALICE, email = "alice@example.com", name = "Alice", role = "owner", joined_at = T1))
      expect_equal(list[[2]][fields], list(id = IVY, email = NULL, name = NULL, role = "developer", joined_at = T2))
      expect_equal(list[[3]][fields], list(id = "auth0|65f1c2d4e5f6a7b8c9d0e1f3", email = "grace@example.com",
                                           name = "Grace", role = NULL, joined_at = NULL))
    }),
  "workspace$invite_member" = contract_case(
    function(c) c$workspace$invite_member("developer", email = "ivy@example.com"),
    maps = function(r) {
      expect_equal(r[c("status", "invite_token", "invite_url")],
                   list(status = "invited", invite_token = "inv_3f9a6c0d2b7e4f18a5c1",
                        invite_url = "https://memory.neo4jlabs.com/invite/inv_3f9a6c0d2b7e4f18a5c1"))
      expect_equal(r$invitation[c("id", "workspace_id", "workspace_name", "email", "role", "status", "invited_by",
                                  "invited_by_name", "created_at", "expires_at")],
                   list(id = INV, workspace_id = WS, workspace_name = "default", email = "ivy@example.com",
                        role = "developer", status = "pending", invited_by = ALICE, invited_by_name = "Alice",
                        created_at = "2026-10-16T12:00:00Z", expires_at = "2026-10-23T12:00:00Z"))
      expect_null(r$invitation$invitee_user_id)
    },
    sent = function(body) expect_equal(body[c("email", "role")], list(email = "ivy@example.com", role = "developer"))),
  "workspace$remove_member" = contract_case(
    function(c) c$workspace$remove_member(IVY),
    maps = function(r) expect_null(r)),
  "workspace$list_invitations" = contract_case(
    function(c) c$workspace$list_invitations(),
    maps = function(list) {
      expect_equal(vapply(list, `[[`, "", "id"), c(INV, INV2))
      expect_equal(list[[2]][c("invitee_user_id", "role", "status")],
                   list(invitee_user_id = IVY, role = "viewer", status = "expired"))
      expect_null(list[[2]]$email)
    }),
  "workspace$revoke_invitation" = contract_case(
    function(c) c$workspace$revoke_invitation(INV),
    maps = function(r) expect_null(r)),
  "workspace$list_my_invitations" = contract_case(
    function(c) c$workspace$list_my_invitations(),
    maps = function(list) {
      expect_equal(list[[1]][c("id", "workspace_id", "workspace_name", "status")],
                   list(id = INV, workspace_id = WS2, workspace_name = "travel-agents", status = "pending"))
    }),
  "workspace$accept_invitation" = contract_case(
    function(c) c$workspace$accept_invitation(INV),
    maps = function(i) {
      expect_equal(i[c("id", "workspace_id", "status", "role")],
                   list(id = INV, workspace_id = WS2, status = "accepted", role = "developer"))
    }),
  "workspace$decline_invitation" = contract_case(
    function(c) c$workspace$decline_invitation(INV),
    maps = function(r) expect_null(r)),
  "workspace$leave" = contract_case(
    function(c) c$workspace$leave(WS2),
    maps = function(r) expect_null(r)),
  "workspace$get_database" = contract_case(
    function(c) c$workspace$get_database(),
    maps = function(d) {
      expect_equal(d$mode, "managed")
      expect_null(d[["connection"]])
      expect_equal(names(d$connections), "rw")
      expect_equal(d$connections$rw,
                   list(uri = "neo4j+s://abc123.databases.neo4j.io", database = "neo4j", username = "ws_rw"))
    }),
  "workspace$switch_database" = contract_case(
    function(c) c$workspace$switch_database("external", connection = EXTERNAL),
    maps = function(r) expect_equal(r[c("mode", "status", "reused")], list(mode = "managed", status = "active", reused = TRUE)),
    sent = function(body) {
      expect_equal(body$mode, "external")
      expect_equal(body$connection[c("uri", "username", "password", "database")],
                   list(uri = "neo4j+s://db.example.com", username = "nams", password = "external-password",
                        database = "memory"))
    }),
  "workspace$test_database_connection" = contract_case(
    function(c) c$workspace$test_database_connection(
      database_connection("neo4j+s://db.example.com", "nams", "external-password")),
    maps = function(r) expect_equal(r[c("success", "error")], list(success = FALSE, error = "connection failed")),
    sent = function(body) {
      expect_equal(body[order(names(body))],
                   list(password = "external-password", uri = "neo4j+s://db.example.com", username = "nams"))
    }),
  "workspace$reveal_database_credentials" = contract_case(
    function(c) c$workspace$reveal_database_credentials(),
    maps = function(d) {
      expect_equal(d$mode, "external")
      expect_null(d$connections)
      expect_equal(d$connection[c("uri", "database", "username", "password")],
                   list(uri = "neo4j+s://db.example.com", database = "memory", username = "nams",
                        password = "fixture-password"))
    }),
  "workspace$get_resolution_config" = contract_case(
    function(c) c$workspace$get_resolution_config(),
    maps = maps_resolution(0.78, TRUE, 4L)),
  "workspace$set_resolution_config" = contract_case(
    function(c) c$workspace$set_resolution_config(
      list(review_threshold = 0.8, top_k = 25L, coref_merge = FALSE, vector_overfetch = 6L)),
    maps = maps_resolution(0.8, FALSE, 6L),
    sent = function(body) {
      expect_equal(body[order(names(body))],
                   list(coref_merge = FALSE, review_threshold = 0.8, top_k = 25L, vector_overfetch = 6L))
    }),
  "workspace$get_relations_config" = contract_case(
    function(c) c$workspace$get_relations_config(),
    maps = function(r) {
      expect_equal(r[c("enabled", "fallback_type", "min_confidence")],
                   list(enabled = TRUE, fallback_type = "RELATED_TO", min_confidence = 0.5))
      expect_equal(r$allowed_types, list("WORKS_AT", "LOCATED_IN"))
      expect_equal(r$custom_descriptions, RELATION_DESCRIPTIONS)
      expect_equal(r$ontology_types, list("STAYS_AT"))
      expect_equal(r$effective_allowed_types, list("WORKS_AT", "LOCATED_IN", "STAYS_AT"))
    }),
  "workspace$set_relations_config" = contract_case(
    function(c) c$workspace$set_relations_config(list(
      allowed_types = "WORKS_AT", custom_descriptions = RELATION_DESCRIPTIONS,
      ontology_types = list("STAYS_AT"), effective_allowed_types = list("WORKS_AT", "STAYS_AT"))),
    maps = function(r) {
      expect_equal(r$allowed_types, list("WORKS_AT"))
      expect_equal(r$effective_allowed_types, list("WORKS_AT", "STAYS_AT"))
    },
    sent = function(body) {
      expect_equal(body[order(names(body))],
                   list(allowed_types = list("WORKS_AT"), custom_descriptions = RELATION_DESCRIPTIONS))
    }),
  "reviews$list" = contract_case(
    function(c) c$reviews$list(status = "pending", band = "similarity", limit = 2L, offset = 4L),
    maps = function(page) {
      expect_length(page$pairs, 2)
      expect_equal(page$pairs[[1]], list(
        pair_id = PAIR, source_id = ENT4, source_name = "Alice Smith", source_type = "PERSON",
        target_id = ENT1, target_name = "Alice", target_type = "PERSON", confidence = 0.86, method = "fuzzy",
        evidence = "Same first name, same trip", created_at = T1, status = "pending", related_pairs = 1L,
        merge_rel_count = 2L))
      expect_true(page$truncated)
    },
    query = list(status = "pending", band = "similarity", limit = "2", offset = "4")),
  "reviews$get_stats" = contract_case(
    function(c) c$reviews$get_stats(),
    maps = function(stats) {
      expect_equal(stats$counts, list(pending = 2L, confirmed = 3L, rejected = 1L, skipped = 1L,
                                      pending_type_conflict = 1L, pending_similarity = 1L))
      expect_equal(stats$top_type_conflicts,
                   list(list(target_type = "ORGANIZATION", source_type = "PERSON", count = 1L)))
      expect_length(stats$confidence_distribution, 7)
      expect_equal(stats$confidence_distribution[[1]], list(threshold = 0.99, at_or_above = 1L))
    }),
  "reviews$decide" = contract_case(
    function(c) c$reviews$decide(ENT4, ENT1, "confirm", resolved_type = "PERSON"),
    sent = function(body) {
      expect_equal(body, list(sourceId = ENT4, targetId = ENT1, action = "confirm", resolvedType = "PERSON"))
    },
    path = paste0("/v1/reviews/", PAIR, "/decision"),
    maps = function(r) {
      expect_equal(r, list(status = "confirmed", source_id = ENT4, target_id = ENT1, merged_into = ENT1,
                           resolved_type = "PERSON", reviewed_by = ALICE))
    }),
  "reviews$reopen" = contract_case(
    function(c) c$reviews$reopen(ENT4, ENT1),
    sent = function(body) expect_equal(body, list(sourceId = ENT4, targetId = ENT1)),
    path = paste0("/v1/reviews/", PAIR, "/reopen"),
    maps = function(r) {
      expect_equal(r, list(status = "pending", source_id = ENT4, target_id = ENT1, reversed_merge = TRUE))
    })
)

mapped <- contract_coverage("r")

test_that("each method that coverage.json maps for R has a contract test", {
  expect_equal(sort(names(cases)), sort(names(mapped)))
})

test_that("no ontology method is one that coverage.json does not map for R", {
  methods <- setdiff(names(OntologyClient$public_methods), c("initialize", "clone"))
  expect_true("get" %in% methods)
  # A method that sends two operations has a case for each, named after its operation.
  expect_equal(setdiff(paste0("ontology$", methods), sub(" \\(.*\\)$", "", names(mapped))), character())
})

stub <- contract_stub()
withr::defer(stub$stop(), testthat::teardown_env())

check_contract <- function(method, case) {
  operation <- mapped[[method]]
  expect_false(is.null(operation), info = paste("coverage.json maps no operation to", method))
  contract_reset(stub)
  client <- MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_contract-test", transport_mode = "rest")
  result <- case$call(client)

  requests <- contract_captured(stub)
  expect_gt(length(requests), 0)
  first <- requests[[1]]
  expect_equal(contract_operation_of(first$method, first$path), operation)
  for (req in requests) {
    expect_equal(contract_validate_request(req), character(0), info = paste(req$method, req$path))
  }
  if (!is.null(case$sent)) case$sent(jsonlite::fromJSON(first$body, simplifyVector = FALSE))
  if (!is.null(case$query)) expect_equal(first$query, case$query)
  if (!is.null(case$path)) expect_equal(first$path, case$path)

  fixture <- contract_fixture(operation)
  expect_equal(contract_validate_response(operation, fixture$status, fixture$body), character(0))
  if (!is.null(case$maps)) case$maps(result)
}

for (method in sort(names(cases))) {
  local({
    method <- method
    case <- cases[[method]]
    if (is.null(case$gap)) {
      test_that(method, check_contract(method, case))
    } else {
      test_that(sprintf("%s (expected to fail until %s)", method, case$gap), {
        expect_gap(case$gap, check_contract(method, case))
      })
    }
  })
}

rest_client <- function() {
  contract_reset(stub)
  MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_contract-test", transport_mode = "rest")
}

test_that("get_conversation without a limit is not truncated below NAMS's default of 50", {
  conv <- rest_client()$short_term$get_conversation(CONV)
  expect_equal(contract_captured(stub)[[1]]$query, list())
  expect_false(conv$truncated)
})

test_that("get_entity_graph reads the truncated that NAMS sends, below its default of 250", {
  graph <- rest_client()$long_term$get_entity_graph()
  expect_equal(contract_captured(stub)[[1]]$query, list())
  expect_length(graph$nodes, 2)
  expect_true(graph$truncated)
})

test_that("list_entities sends a time bound with whole seconds without a fraction", {
  rest_client()$long_term$list_entities(from = as.POSIXct("2026-08-01 09:00:00.25", tz = "UTC"),
                                        to = as.POSIXct("2026-08-02", tz = "UTC"))
  expect_equal(contract_captured(stub)[[1]]$query,
               list(from = "2026-08-01T09:00:00.25Z", to = "2026-08-02T00:00:00Z"))
})

test_that("reviews$list without a limit is not truncated below NAMS's default of 50", {
  page <- rest_client()$reviews$list()
  expect_equal(contract_captured(stub)[[1]]$query, list())
  expect_length(page$pairs, 2)
  expect_false(page$truncated)
})

test_that("reviews$decide sends each action with its own field", {
  for (case in list(list("merge_into", list(merge_into = ENT3), list(mergeInto = ENT3)),
                    list("skip", list(skip_reason = "Could be either"), list(skipReason = "Could be either")))) {
    client <- rest_client()
    do.call(client$reviews$decide, c(list(ENT4, ENT1, case[[1]]), case[[2]]))
    req <- contract_captured(stub)[[1]]
    expect_equal(req$path, paste0("/v1/reviews/", PAIR, "/decision"))
    expect_equal(jsonlite::fromJSON(req$body, simplifyVector = FALSE),
                 c(list(sourceId = ENT4, targetId = ENT1, action = case[[1]]), case[[3]]))
    expect_equal(contract_validate_request(req), character(0))
  }
})

test_that("list_traces without a limit sends none", {
  page <- rest_client()$reasoning$list_traces()
  requests <- contract_captured(stub)
  expect_length(requests, 1)
  expect_equal(requests[[1]]$query, list())
  expect_length(page$traces, 1)
})

test_that("list_conversations without a limit reads one page", {
  page <- rest_client()$short_term$list_conversations()
  requests <- contract_captured(stub)
  expect_length(requests, 1)
  expect_equal(requests[[1]]$query, list())
  expect_length(page$conversations, 1)
})

# The session's route takes no user; POST /v1/messages/search takes both.
test_that("search_messages with a session and a user searches through POST /v1/messages/search", {
  messages <- rest_client()$short_term$search_messages("hotels", session_id = CONV, limit = 5L, user_id = "alice")
  requests <- contract_captured(stub)
  expect_length(requests, 1)
  expect_equal(contract_operation_of(requests[[1]]$method, requests[[1]]$path), "POST /v1/messages/search")
  expect_equal(contract_validate_request(requests[[1]]), character(0))
  expect_equal(jsonlite::fromJSON(requests[[1]]$body, simplifyVector = FALSE),
               list(query = "hotels", limit = 5L, conversationId = CONV, userId = "alice"))
  expect_equal(messages[[1]]$id, MSG1)
})

MERGE <- "POST /v1/entities/{id}/merge"

test_that("merge_duplicate_entities merges and returns the entity that remains", {
  entity <- rest_client()$long_term$merge_duplicate_entities(ENT2, ENT1)
  requests <- contract_captured(stub)
  expect_equal(vapply(requests, function(r) contract_operation_of(r$method, r$path), character(1)), MERGE)
  expect_equal(requests[[1]]$path, paste0("/v1/entities/", ENT2, "/merge"))
  expect_equal(jsonlite::fromJSON(requests[[1]]$body, simplifyVector = FALSE), list(targetId = ENT1))
  expect_equal(contract_validate_request(requests[[1]]), character(0))
  expect_equal(entity[c("id", "name", "type")], list(id = ENT1, name = "Alice", type = "PERSON"))
})

test_that("merge_duplicate_entities names the entity that remains with a PUT", {
  target <- ENT3
  entity <- rest_client()$long_term$merge_duplicate_entities(ENT2, target, canonical_name = "Alice Smith")
  requests <- contract_captured(stub)
  expect_equal(vapply(requests, function(r) contract_operation_of(r$method, r$path), character(1)),
               c(MERGE, "PUT /v1/entities/{id}"))
  expect_equal(jsonlite::fromJSON(requests[[1]]$body, simplifyVector = FALSE), list(targetId = target))
  # NAMS may resolve the target to its canonical entity: the PUT names that one.
  expect_equal(requests[[2]]$path, paste0("/v1/entities/", ENT1))
  expect_equal(jsonlite::fromJSON(requests[[2]]$body, simplifyVector = FALSE), list(name = "Alice Smith"))
  for (req in requests) expect_equal(contract_validate_request(req), character(0))
  expect_equal(entity[c("id", "name")], list(id = ENT1, name = "Alice Smith"))
})

# The coverage manifest maps POST /v1/reasoning/steps to reasoning$record_step.
test_that("add_step sends the step under its trace and reads the step", {
  step <- rest_client()$reasoning$add_step(TRACE, thought = "Look up hotels", action = "search_hotels",
                                           observation = "Found 3 hotels")
  requests <- contract_captured(stub)
  expect_equal(vapply(requests, function(r) contract_operation_of(r$method, r$path), character(1)),
               "POST /v1/reasoning/steps")
  expect_equal(contract_validate_request(requests[[1]]), character(0))
  expect_equal(jsonlite::fromJSON(requests[[1]]$body, simplifyVector = FALSE),
               list(traceId = TRACE, reasoning = "Look up hotels", actionTaken = "search_hotels",
                    result = "Found 3 hotels"))
  expect_equal(step, list(id = STEP, trace_id = TRACE, step_number = 1L, thought = "Look up hotels",
                          action = "search_hotels", observation = "Found 3 hotels", tool_calls = list(),
                          session_id = CONV, metadata = NULL, created_at = NULL))
})

test_that("add_step refuses a step with no thought or action, which NAMS requires, before any request", {
  steps <- list(
    thought = list(action = "search_hotels"),
    thought = list(thought = "", action = "search_hotels"),
    action = list(thought = "Look up hotels"),
    action = list(thought = "Look up hotels", action = "")
  )
  for (i in seq_along(steps)) {
    client <- rest_client()
    expect_error(do.call(client$reasoning$add_step, c(list(TRACE), steps[[i]])),
                 names(steps)[[i]], class = "nams_validation_error")
    expect_length(contract_captured(stub), 0)
  }
})

test_that("invite_member refuses other than one of an email or a user id before any request", {
  calls <- list(
    function(c) c$workspace$invite_member("developer"),
    function(c) c$workspace$invite_member("developer", email = ""),
    function(c) c$workspace$invite_member("developer", email = "ivy@example.com", user_id = IVY)
  )
  for (call in calls) {
    expect_error(call(rest_client()), "user_id", class = "nams_validation_error")
    expect_length(contract_captured(stub), 0)
  }
})

test_that("minutes that NAMS does not serve are refused before any request", {
  for (minutes in list(-5, 0, 4L, 1441, 60.5, NA, NaN, Inf, "60", TRUE, c(5, 60))) {
    expect_error(rest_client()$auth$create_api_key("ci", "admin", expires_in_minutes = minutes),
                 "'expires_in_minutes' from 5 to 1440", class = "nams_validation_error", info = deparse(minutes))
    expect_error(rest_client()$workspace$create("travel", delete_after_minutes = minutes),
                 "'delete_after_minutes' from 5 to 1440", class = "nams_validation_error", info = deparse(minutes))
    expect_length(contract_captured(stub), 0)
  }
})

test_that("minutes are sent only when they are set", {
  sent <- function(call) {
    call(rest_client())
    request <- contract_captured(stub)[[1]]
    expect_equal(contract_validate_request(request), character(0))
    request$body
  }
  expect_equal(sent(function(c) c$auth$create_api_key("ci", "admin", expires_in_minutes = 5L)),
               '{"label":"ci","category":"admin","expiresInMinutes":5}')
  expect_equal(sent(function(c) c$auth$create_api_key("ci", "admin", expires_in_minutes = 1440)),
               '{"label":"ci","category":"admin","expiresInMinutes":1440}')
  expect_equal(sent(function(c) c$auth$create_api_key("ci", "lifecycle")), '{"label":"ci","category":"lifecycle"}')
  expect_equal(sent(function(c) c$workspace$create("travel", delete_after_minutes = 5L)),
               '{"name":"travel","deleteAfterMinutes":5}')
  expect_equal(sent(function(c) c$workspace$create("travel", delete_after_minutes = 1440)),
               '{"name":"travel","deleteAfterMinutes":1440}')
  expect_equal(sent(function(c) c$workspace$create("travel")), '{"name":"travel"}')
})

test_that("get_related_entities refuses a depth that NAMS does not walk before any request", {
  for (depth in c(0L, 4L)) {
    expect_error(rest_client()$long_term$get_related_entities(ENT1, depth = depth),
                 "'depth' from 1 to 3", class = "nams_validation_error")
    expect_length(contract_captured(stub), 0)
  }
})

test_that("expand_graph refuses a depth that NAMS does not walk before any request", {
  for (depth in c(0L, 4L)) {
    expect_error(rest_client()$long_term$expand_graph(ENT1, depth = depth),
                 "'depth' from 1 to 3", class = "nams_validation_error")
    expect_length(contract_captured(stub), 0)
  }
})

test_that("expand_graph sends no depth when none is given", {
  rest_client()$long_term$expand_graph(ENT1)
  requests <- contract_captured(stub)
  expect_equal(jsonlite::fromJSON(requests[[1]]$body, simplifyVector = FALSE), list(nodeId = ENT1, loadedIds = list()))
  expect_equal(contract_validate_request(requests[[1]]), character(0))
})

test_that("get_related_entities sends depth 1 when none is given", {
  rest_client()$long_term$get_related_entities(ENT1)
  requests <- contract_captured(stub)
  expect_equal(requests[[1]]$query, list(depth = "1"))
  expect_equal(contract_validate_request(requests[[1]]), character(0))
})

test_that("add_relationship refuses a confidence outside the range of NAMS before any request", {
  for (confidence in c(0, -0.5, 1.5)) {
    expect_error(rest_client()$long_term$add_relationship(ENT1, ENT2, "VISITED", confidence = confidence),
                 "^add_relationship: confidence must be above 0 and at most 1$", class = "nams_validation_error",
                 info = confidence)
    expect_length(contract_captured(stub), 0)
  }
})

test_that("bulk_add_relationships refuses an item with a confidence outside the range of NAMS before any request", {
  for (confidence in c(0, -0.5, 1.5)) {
    items <- list(bulk_relationship(ENT1, ENT2, "VISITED", confidence = 0.8),
                  bulk_relationship(ENT1, ENT3, "admires", confidence = confidence))
    expect_error(rest_client()$long_term$bulk_add_relationships(items),
                 "^bulk_add_relationships: confidence must be above 0 and at most 1$",
                 class = "nams_validation_error", info = confidence)
    expect_length(contract_captured(stub), 0)
  }
})

test_that("a confidence of 1 and one just above 0 are sent", {
  client <- rest_client()
  client$long_term$add_relationship(ENT1, ENT2, "VISITED", confidence = 1)
  client$long_term$bulk_add_relationships(list(bulk_relationship(ENT1, ENT2, "VISITED", confidence = 1),
                                               bulk_relationship(ENT1, ENT3, "admires", confidence = 0.001)))
  requests <- contract_captured(stub)
  expect_length(requests, 2)
  for (req in requests) expect_equal(contract_validate_request(req), character(0))
  expect_equal(jsonlite::fromJSON(requests[[1]]$body, simplifyVector = FALSE),
               list(sourceId = ENT1, targetId = ENT2, relationshipType = "VISITED", confidence = 1L))
  expect_equal(jsonlite::fromJSON(requests[[2]]$body, simplifyVector = FALSE),
               list(relationships = list(
                 list(sourceId = ENT1, targetId = ENT2, relationshipType = "VISITED", confidence = 1L),
                 list(sourceId = ENT1, targetId = ENT3, relationshipType = "admires", confidence = 0.001))))
})

test_that("switch_database refuses external without its connection before any request", {
  expect_error(rest_client()$workspace$switch_database("external"), "connection", class = "nams_validation_error")
  expect_length(contract_captured(stub), 0)
})

test_that("a workspace call sends only what it is given", {
  calls <- list(
    list(call = function(c) c$workspace$invite_member("viewer", user_id = IVY), body = list(role = "viewer", user_id = IVY)),
    list(call = function(c) c$workspace$switch_database("managed"), body = list(mode = "managed")),
    list(call = function(c) c$workspace$provision(), body = structure(list(), names = character(0)))
  )
  for (case in calls) {
    case$call(rest_client())
    requests <- contract_captured(stub)
    expect_length(requests, 1)
    expect_equal(contract_validate_request(requests[[1]]), character(0))
    body <- jsonlite::fromJSON(requests[[1]]$body, simplifyVector = FALSE)
    expect_equal(body[order(names(body))], case$body)
  }
})
