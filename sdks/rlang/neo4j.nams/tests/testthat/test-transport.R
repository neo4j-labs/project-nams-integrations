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
test_that("each REST-only method stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  calls <- list(
    list_api_keys = function() client$auth$list_api_keys(),
    create_api_key = function() client$auth$create_api_key("ci", "admin"),
    revoke_api_key = function() client$auth$revoke_api_key("k1"),
    rotate_api_key = function() client$auth$rotate_api_key("k1"),
    reveal_api_key = function() client$auth$reveal_api_key("k1"),
    refresh_access_token = function() client$auth$refresh_access_token("r1"),
    list_ontologies = function() client$ontology$list(),
    get_ontology = function() client$ontology$get("ont_1"),
    get_ontology_version = function() client$ontology$get_version("ont_1", 1L),
    get_active_ontology = function() client$ontology$get_active(),
    clone_ontology = function() client$ontology$clone_template("legal"),
    create_ontology = function() client$ontology$create(list()),
    update_ontology = function() client$ontology$update("ont_1", list()),
    activate_ontology = function() client$ontology$activate("ov_1"),
    delete_ontology = function() client$ontology$delete("ont_1"),
    import_ontology = function() client$ontology$import_document(content = "{}"),
    diff_ontology = function() client$ontology$diff("ont_1", 1L, 2L),
    migrate_ontology = function() client$ontology$migrate("ont_1", "ov_1", "ov_2", list()),
    get_ontology_migration = function() client$ontology$get_migration("mig_1"),
    list_pending_types = function() client$ontology$list_pending_types(),
    list_ontology_pending_types = function() client$ontology$list_pending_types(ontology_id = "ont_1"),
    map_pending_type = function() client$ontology$map_pending_type("ont_1", "pt_1", "Case"),
    expand_graph = function() client$long_term$expand_graph("n1"),
    bulk_add_entities = function() client$long_term$bulk_add_entities(list(bulk_entity("Alice", "PERSON"))),
    bulk_add_relationships = function() client$long_term$bulk_add_relationships(list(bulk_relationship("e1", "e2", "KNOWS"))),
    count_entities = function() client$long_term$count_entities()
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
  "long_term$get_related_entities" = function() client$long_term$get_related_entities(entity_id, user_id = user_id),
  "long_term$add_relationship" = function() client$long_term$add_relationship(entity_id, entity_id, "KNOWS",
                                                                              user_id = user_id),
  "reasoning$get_similar_traces" = function() client$reasoning$get_similar_traces("Find a hotel", user_id = user_id),
  "reasoning$list_traces" = function() client$reasoning$list_traces(user_id = user_id),
  "reasoning$search_steps" = function() client$reasoning$search_steps("hotels", user_id = user_id),
  "delete_user_memory" = function() client$delete_user_memory(user_id),
  "long_term$bulk_add_entities" = function() client$long_term$bulk_add_entities(list(
    bulk_entity("Alice", "PERSON", user_id = user_id))),
  "long_term$bulk_add_relationships" = function() client$long_term$bulk_add_relationships(list(
    bulk_relationship(entity_id, entity_id, "KNOWS", user_id = user_id))),
  "long_term$expand_graph" = function() client$long_term$expand_graph(entity_id, user_id = user_id),
  "long_term$count_entities" = function() client$long_term$count_entities(user_id = user_id)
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

test_that("a purge stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  expect_error(client$short_term$delete_conversation("c1", purge = "extracted"),
    class = "nams_rest_only_error")
})

test_that("a paging or filter option that the bridge protocol lacks stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  epoch <- as.POSIXct(0, tz = "UTC")
  calls <- list(
    list("list_conversations", "cursor", function() client$short_term$list_conversations(cursor = "cur-1")),
    list("add_entity", "properties",
         function() client$long_term$add_entity("Alice", "PERSON", properties = list(home_town = "Bern"))),
    list("search_entities", "type", function() client$long_term$search_entities("Alice", type = "PERSON")),
    list("get_entity_by_name", "type", function() client$long_term$get_entity_by_name("Alice", type = "PERSON")),
    list("get_entity_graph", "limit", function() client$long_term$get_entity_graph(limit = 10L)),
    list("get_entity_graph", "type", function() client$long_term$get_entity_graph(type = "PERSON")),
    list("get_entity_graph", "from", function() client$long_term$get_entity_graph(from = epoch)),
    list("get_entity_graph", "to", function() client$long_term$get_entity_graph(to = epoch)),
    list("list_entities", "sort", function() client$long_term$list_entities(sort = "name")),
    list("list_entities", "order", function() client$long_term$list_entities(order = "asc")),
    list("list_entities", "cursor", function() client$long_term$list_entities(cursor = "cur-1")),
    list("list_entities", "from", function() client$long_term$list_entities(from = epoch)),
    list("list_entities", "to", function() client$long_term$list_entities(to = epoch)),
    list("add_relationship", "confidence",
         function() client$long_term$add_relationship("e1", "e2", "KNOWS", confidence = 0.8)),
    list("get_related_entities", "limit", function() client$long_term$get_related_entities("e1", limit = 10L)),
    list("list_traces", "offset", function() client$reasoning$list_traces(offset = 0L)),
    list("cypher_query", "offset", function() client$query$cypher("RETURN 1", offset = 1000L))
  )
  for (call in calls) {
    expect_error(call[[3]](),
                 sprintf("^Method '%s' takes no '%s' on BridgeTransport: it is REST-only$", call[[1]], call[[2]]),
                 class = "nams_rest_only_error", info = paste(call[[1]], call[[2]]))
  }
})

test_that("a bridge call whose parameters are all NULL sends an empty JSON object", {
  app <- webfakes::new_app()
  app$locals$sent <- character(0)
  app$get("/__sent", function(req, res) {
    res$set_type("application/json")$send(as.character(jsonlite::toJSON(req$app$locals$sent)))
  })
  app$post("/get_tool_stats", function(req, res) {
    req$app$locals$sent <- c(req$app$locals$sent, rawToChar(req$.body %||% raw(0)))
    res$set_status(200L)$set_type("application/json")$send("[]")
  })
  stub <- webfakes::new_app_process(app)
  client <- MemoryClient$new(endpoint = stub$url(), transport_mode = "bridge")

  expect_equal(client$reasoning$get_tool_stats(), list())
  sent <- httr2::resp_body_json(httr2::req_perform(httr2::request(stub$url("/__sent"))))
  expect_equal(unlist(sent), "{}")
})

test_that("a property that is not a string stops with a nams_validation_error before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999/v1", api_key = "k", max_retries = 0L)
  properties <- list(home_town = "Bern", visits = 3L)
  calls <- list(
    add_entity = function() client$long_term$add_entity("Alice", "PERSON", properties = properties),
    bulk_add_entities = function() client$long_term$bulk_add_entities(list(
      bulk_entity("Alice", "PERSON", properties = properties)))
  )
  for (method in names(calls)) {
    expect_error(calls[[method]](), sprintf('^%s: property "visits" must be a string$', method),
                 class = "nams_validation_error", info = method)
  }
})

test_that("get_extraction_status stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  expect_error(client$short_term$get_extraction_status("c1"), class = "nams_rest_only_error")
})

# Nothing listens on the endpoint, so a request would fail with an httr2 error instead.
test_that("each skills method stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  skills <- client$skills
  calls <- list(
    get_capabilities = function() skills$get_capabilities(),
    generate = function() skills$generate(skill_scope("workspace")),
    get_run = function() skills$get_run("run-1"),
    list = function() skills$list(),
    get = function() skills$get("sk-1"),
    review = function() skills$review("sk-1", "approve"),
    publish = function() skills$publish("sk-1"),
    delete = function() skills$delete("sk-1"),
    list_published = function() skills$list_published(),
    download = function() skills$download("sk-1"),
    verify = function() skills$verify("sk-1"),
    explain_provenance = function() skills$explain_provenance("sk-1"),
    get_drift = function() skills$get_drift("sk-1"),
    get_governance = function() skills$get_governance(),
    preview_edit = function() skills$preview_edit("sk-1", list(skill_edit_op("remove", "step-1"))),
    commit_edit = function() skills$commit_edit("sk-1", list(skill_edit_op("remove", "step-1"))),
    extract_subprocedure = function() skills$extract_subprocedure("sk-1", "step-1")
  )
  for (method in names(calls)) {
    expect_error(calls[[method]](), class = "nams_rest_only_error", info = method)
  }
})

test_that("each reviews method stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  reviews <- client$reviews
  calls <- list(
    list = function() reviews$list(),
    get_stats = function() reviews$get_stats(),
    decide = function() reviews$decide("e-2", "e-1", "reject"),
    reopen = function() reviews$reopen("e-2", "e-1")
  )
  for (method in names(calls)) {
    expect_error(calls[[method]](), class = "nams_rest_only_error", info = method)
  }
})

test_that("each workspace method stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  workspace <- client$workspace
  connection <- database_connection("neo4j+s://db.example.com", "nams", "secret")
  calls <- list(
    create = function() workspace$create("travel"),
    list = function() workspace$list(),
    get = function() workspace$get(),
    rename = function() workspace$rename("travel"),
    delete = function() workspace$delete(),
    provision = function() workspace$provision(),
    reprovision = function() workspace$reprovision(),
    list_archives = function() workspace$list_archives(),
    list_members = function() workspace$list_members(),
    invite_member = function() workspace$invite_member("viewer", email = "ivy@example.com"),
    remove_member = function() workspace$remove_member("u-1"),
    list_invitations = function() workspace$list_invitations(),
    revoke_invitation = function() workspace$revoke_invitation("i-1"),
    list_my_invitations = function() workspace$list_my_invitations(),
    accept_invitation = function() workspace$accept_invitation("i-1"),
    decline_invitation = function() workspace$decline_invitation("i-1"),
    leave = function() workspace$leave("ws-1"),
    get_database = function() workspace$get_database(),
    switch_database = function() workspace$switch_database("external", connection),
    test_database_connection = function() workspace$test_database_connection(connection),
    reveal_database_credentials = function() workspace$reveal_database_credentials(),
    get_resolution_config = function() workspace$get_resolution_config(),
    set_resolution_config = function() workspace$set_resolution_config(list(top_k = 10L)),
    get_relations_config = function() workspace$get_relations_config(),
    set_relations_config = function() workspace$set_relations_config(list(allowed_types = "WORKS_AT"))
  )
  for (method in names(calls)) {
    expect_error(calls[[method]](), class = "nams_rest_only_error", info = method)
  }
})

test_that("skills download returns the package's bytes as the service sent them", {
  zip <- as.raw(c(0x50, 0x4b, 0x05, 0x06, rep(0x00, 18), 0xff))
  app <- webfakes::new_app()
  app$locals$queries <- character(0)
  app$get("/__queries", function(req, res) {
    res$set_type("application/json")$send(as.character(jsonlite::toJSON(req$app$locals$queries)))
  })
  app$get("/v1/skills/sk-1/download", function(req, res) {
    req$app$locals$queries <- c(req$app$locals$queries, req$query_string)
    res$set_status(200L)$set_type("application/zip")$send(zip)
  })
  stub <- webfakes::new_app_process(app)
  client <- MemoryClient$new(endpoint = stub$url("/v1"), api_key = "nams_test_key")

  expect_identical(client$skills$download("sk-1"), zip)
  expect_identical(client$skills$download("sk-1", version = "sv-1"), zip)
  queries <- httr2::resp_body_json(httr2::req_perform(httr2::request(stub$url("/__queries"))))
  expect_equal(unlist(queries), c("", "version=sv-1"))
})

