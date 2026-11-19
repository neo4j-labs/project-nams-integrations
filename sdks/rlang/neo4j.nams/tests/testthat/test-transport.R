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

test_that("a purge stops on the bridge transport before any request", {
  client <- MemoryClient$new(endpoint = "http://localhost:59999", transport_mode = "bridge")
  expect_error(client$short_term$delete_conversation("c1", purge = "extracted"),
    class = "nams_rest_only_error")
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
    get_governance = function() skills$get_governance()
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

