test_that("get_active returns no document when NAMS sends none", {
  stub <- reply_stub(
    list(status = 200L, body = "{}"),
    list(status = 200L, body = '{"version":{"id":"ov_1","ontology_id":"ont_1","revision":1}}')
  )
  client <- stub_client(stub)

  expect_null(client$ontology$get_active()$document)
  active <- client$ontology$get_active()
  expect_null(active$document)
  expect_equal(active$version_id, "ov_1")
})

test_that("list_pending_types stops on a blank ontology_id before any request, on both transports", {
  for (endpoint in c("http://localhost:59999", "http://localhost:59999/v1")) {
    client <- MemoryClient$new(endpoint = endpoint, api_key = "k", max_retries = 0L)
    for (blank in c("", " \t")) {
      expect_error(
        client$ontology$list_pending_types(ontology_id = blank),
        "^list_pending_types: ontology_id must not be blank$",
        class = "nams_validation_error",
        info = paste(endpoint, blank)
      )
    }
  }
})
