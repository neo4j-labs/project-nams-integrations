# The pending types of an ontology against NAMS dev. The test activates an
# ontology of its own, which would change what the other e2e tests write, so it
# runs only where RUN_ISOLATED_ONTOLOGY_TESTS is 1: in the rlang-ontology job,
# whose workspace no other test shares.

test_that("e2e: a pending type is listed and mapped to a declared type", {
  settings <- e2e_settings_or_skip()
  skip_if(Sys.getenv("RUN_ISOLATED_ONTOLOGY_TESTS") != "1", "RUN_ISOLATED_ONTOLOGY_TESTS is not 1")
  client <- MemoryClient$new(endpoint = settings$endpoint, api_key = settings$api_key)
  client$connect()

  before <- client$ontology$get_active()
  expect_true(is.character(before$version_id) && nzchar(before$version_id))
  name <- paste0("e2e-pending-", paste(sample(c(letters, 0:9), 8, replace = TRUE), collapse = ""))
  v1 <- client$ontology$create(
    list(domain = list(id = name, name = name),
         entity_types = list(list(label = "Hotel", pole_type = "LOCATION", properties = list())),
         relationships = list()),
    validation_mode = "permissive", message = "e2e: pending types")
  on.exit(tryCatch(client$ontology$delete(v1$ontology_id), error = function(e) NULL), add = TRUE)
  client$ontology$activate(v1$id)
  on.exit(tryCatch(client$ontology$activate(before$version_id), error = function(e) NULL), add = TRUE, after = FALSE)

  # A permissive ontology takes an entity of a type it does not declare, and
  # queues the type.
  entity <- client$long_term$add_entity(paste("Alpine Lodge", name), "Lodge")
  on.exit(tryCatch(client$long_term$delete_entity(entity$id), error = function(e) NULL), add = TRUE, after = FALSE)

  lodges <- Filter(function(p) identical(p$label, "Lodge"), client$ontology$list_pending_types())
  expect_length(lodges, 1)
  lodge <- lodges[[1]]
  expect_equal(lodge[c("status", "count", "version_id", "first_seen_entity_id")],
               list(status = "pending", count = 1L, version_id = v1$id, first_seen_entity_id = entity$id))
  expect_equal(client$ontology$list_pending_types(ontology_id = v1$ontology_id), list(lodge))

  v2 <- client$ontology$map_pending_type(v1$ontology_id, lodge$id, "Hotel")
  expect_equal(list(v2$ontology_id, v2$revision, v2$validation_mode), list(v1$ontology_id, 2L, "permissive"))
  expect_equal(v2$document$extraction_aliases, list(Lodge = "Hotel"))
  mapped <- lodge
  mapped$status <- "mapped"
  expect_equal(client$ontology$list_pending_types(ontology_id = v1$ontology_id), list(mapped))
  expect_equal(client$ontology$get_active()$version_id, v1$id)
})
