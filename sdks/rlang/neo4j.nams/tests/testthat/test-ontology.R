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
