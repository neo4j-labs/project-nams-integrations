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
    get_ontology_migration = function() client$ontology$get_migration("mig_1")
  )
  for (method in names(calls)) {
    expect_error(calls[[method]](), class = "nams_rest_only_error", info = method)
  }
})
